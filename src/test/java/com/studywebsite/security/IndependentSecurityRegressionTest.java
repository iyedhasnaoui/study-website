package com.studywebsite.security;

import com.studywebsite.model.*;
import com.studywebsite.repository.*;
import com.studywebsite.service.auth.AuthTokenService;
import com.studywebsite.service.media.MediaFileInspector;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.IntStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Regression coverage for the independently reproduced security findings. */
@Tag("security-regression")
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:independentaudit;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@Transactional
class IndependentSecurityRegressionTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired UserRoleRepository roles;
    @Autowired ForumPostRepository posts;
    @Autowired ForumReplyRepository replies;
    @Autowired ZitounaTagRepository tags;
    @Autowired TagTypeDefinitionRepository types;
    @Autowired AuthTokenService tokens;
    @Autowired PasswordEncoder encoder;
    @MockitoBean JavaMailSender mail; // Never send real mail.

    @Test void encodedRegistrationPathSharesExhaustedSourceLimit() throws Exception {
        for (int i = 0; i < 20; i++) {
            mvc.perform(post("/api/auth/register").with(request -> { request.setRemoteAddr("198.51.100.50"); return request; })
                            .contentType(MediaType.APPLICATION_JSON).content(signupBody()))
                    .andExpect(status().isAccepted());
        }
        mvc.perform(post("/api/auth/register").with(request -> { request.setRemoteAddr("198.51.100.50"); return request; })
                        .contentType(MediaType.APPLICATION_JSON).content(signupBody()))
                .andExpect(status().isTooManyRequests());
        // Same source and handler, but requestURI uses an encoded unreserved letter.
        mvc.perform(post(URI.create("/api/auth/%72egister"))
                        .with(request -> { request.setRemoteAddr("198.51.100.50"); return request; })
                        .contentType(MediaType.APPLICATION_JSON).content(signupBody()))
                .andExpect(status().isTooManyRequests());
    }

    @Test void anonymousFailuresDoNotLockOutCorrectPasswordFromAnotherSource() throws Exception {
        User victim = user();
        for (int i = 0; i < 10; i++) {
            mvc.perform(post("/api/auth/login").with(request -> { request.setRemoteAddr("198.51.100.60"); return request; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("email", victim.getEmail(), "password", "incorrect-password"))))
                    .andExpect(status().isUnauthorized());
        }
        assertThat(encoder.matches("legitimate-password", victim.getPasswordHash())).isTrue();
        mvc.perform(post("/api/auth/login").with(request -> { request.setRemoteAddr("198.51.100.61"); return request; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", victim.getEmail(), "password", "legitimate-password"))))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @EnumSource(value = TagStatus.class, names = {"PROPOSED", "REJECTED"})
    void anotherUsersPrivateParentCannotBeUsedForProposal(TagStatus hiddenStatus) throws Exception {
        User owner = user(); User actor = user();
        String secret = "Private audit topic " + suffix();
        ZitounaTag hidden = tags.saveAndFlush(ZitounaTag.builder().name(secret).normalizedName(secret.toLowerCase(Locale.ROOT))
                .type(types.findByFieldAndActiveTrueOrderByNameAsc(TagField.TOPIC).get(0))
                .status(hiddenStatus).proposedBy(owner).build());
        mvc.perform(get("/api/tags")).andExpect(status().isOk())
                .andExpect(content().string(not(containsString(secret))));
        mvc.perform(post("/api/tags/proposals").header("Authorization", bearer(actor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Child " + suffix(), "field", "SUBTOPIC", "parentId", hidden.getId()))))
                .andExpect(status().isNotFound())
                .andExpect(content().string(not(containsString(secret))));
    }

    @Test void publicReplyListPaginatesInStableOrder() throws Exception {
        User author = user();
        ForumPost post = posts.saveAndFlush(ForumPost.builder().author(author).title("Published audit fixture")
                .moderationStatus(ModerationStatus.APPROVED).build());
        for (int i = 0; i < 101; i++) replies.save(ForumReply.builder().author(author).post(post).content("Reply " + i).build());
        replies.flush();
        mvc.perform(get("/api/forum/posts/" + post.getId() + "/replies").param("page", "0").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].content").value("Reply 0"));
        mvc.perform(get("/api/forum/posts/" + post.getId() + "/replies").param("page", "2").param("size", "50"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].content").value("Reply 100"));
        mvc.perform(get("/api/forum/posts/" + post.getId() + "/replies").param("size", "51"))
                .andExpect(status().isBadRequest());
    }

    @Test void oversizedTagProposalBatchIsRejectedAtomically() throws Exception {
        User actor = user(); String id = suffix();
        long before = tags.count();
        List<Map<String, String>> proposals = IntStream.range(0, 120)
                .mapToObj(i -> Map.of("name", "Audit " + id + " " + i, "field", "INSTITUTION")).toList();
        mvc.perform(post("/api/forum/posts").header("Authorization", bearer(actor)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("title", "Audit proposal batch", "content", "Text-only fixture",
                                "tagSelection", Map.of("proposals", proposals)))))
                .andExpect(status().isBadRequest());
        assertThat(tags.count()).isEqualTo(before);
    }

    @Test void malformedWavIsRejectedByUploadInspector() throws Exception {
        byte[] bytes = new byte[96];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, bytes, 0, 4);
        bytes[4] = 88;
        System.arraycopy("WAVEfmt ".getBytes(StandardCharsets.US_ASCII), 0, bytes, 8, 8);
        bytes[16] = 16; // fmt size; format and channel count deliberately invalid (zero).
        System.arraycopy("data".getBytes(StandardCharsets.US_ASCII), 0, bytes, 36, 4);
        bytes[40] = 52;
        System.arraycopy("arbitrary non-audio payload".getBytes(StandardCharsets.US_ASCII), 0, bytes, 44, 26);
        assertThatThrownBy(() -> AudioSystem.getAudioFileFormat(new ByteArrayInputStream(bytes)))
                .isInstanceOfAny(UnsupportedAudioFileException.class, java.io.IOException.class);
        assertThatThrownBy(() -> MediaFileInspector.inspect(new MockMultipartFile("file", "fake.wav", "audio/wav", bytes), "audio"))
                .isInstanceOf(com.studywebsite.service.media.InvalidForumAttachmentException.class);
    }

    @Test void normalTagProposalBatchStillCreatesPost() throws Exception {
        User actor = user();
        mvc.perform(post("/api/forum/posts").header("Authorization", bearer(actor)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("title", "Normal contribution", "content", "Normal text",
                                "tagSelection", Map.of("proposals", List.of(
                                        Map.of("name", "Institution " + suffix(), "field", "INSTITUTION")))))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.tags", hasSize(1)));
    }

    @Test void approvedParentStillSupportsSubtopicProposal() throws Exception {
        User actor = user();
        ZitounaTag parent = tags.saveAndFlush(ZitounaTag.builder().name("Public " + suffix()).normalizedName(suffix())
                .type(types.findByFieldAndActiveTrueOrderByNameAsc(TagField.TOPIC).get(0))
                .status(TagStatus.APPROVED).build());
        mvc.perform(post("/api/tags/proposals").header("Authorization", bearer(actor)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Child " + suffix(), "field", "SUBTOPIC", "parentId", parent.getId()))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.parentName").value(parent.getName()));
    }

    private String signupBody() throws Exception {
        String id = suffix();
        return json.writeValueAsString(Map.of("username", "audit." + id, "email", "audit." + id + "@example.test", "password", "registration-password"));
    }
    private User user() {
        String id = suffix(); User user = new User();
        user.setUsername("audit." + id); user.setEmail("audit." + id + "@example.test");
        user.setPasswordHash(encoder.encode("legitimate-password"));
        users.saveAndFlush(user);
        UserRole role = roles.save(UserRole.builder().id(new UserRoleId(user.getId(), "USER")).user(user).role("USER").build());
        user.getUserRoles().add(role);
        return user;
    }
    private String bearer(User user) { return "Bearer " + tokens.issueAuthentication(user).value(); }
    private String suffix() { return UUID.randomUUID().toString().replace("-", "").substring(0, 12); }
}
