package com.studywebsite.zitouna;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ForumAttachmentType;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.model.User;
import com.studywebsite.repository.ForumAttachmentRepository;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import com.studywebsite.support.MediaFixtures;
import com.studywebsite.support.TestScannerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Adding and removing files while editing a post. On an approved post the change waits for review: new files are
 * unpublished until approval, removed ones stay public; rejection drops the new files from disk.
 * Not transactional, so file deletions that wait for the commit really happen.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostAttachmentEditIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ForumAttachmentRepository attachments;
    @Autowired ZitounaTagRepository tags;
    @MockitoBean JwtDecoder decoder;
    @TempDir static Path storage;

    private User owner;
    private String suffix;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("app.upload.forum-directory", storage::toString);
    }

    @BeforeEach
    void seed() {
        suffix = UUID.randomUUID().toString().substring(0, 8);
        owner = account("owner", "CONTRIBUTOR");
        account("other", "CONTRIBUTOR");
        account("admin", "ADMIN");
    }

    @Test
    void fileAddedToApprovedPostStaysUnpublishedUntilApproval() throws Exception {
        ForumPost post = newPost(ModerationStatus.APPROVED);

        upload(post, "owner", mp3("talk.mp3")).andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationStatus").value("PENDING"))
                .andExpect(jsonPath("$.attachments[0].revisionState").value("PENDING_ADD"));
        ForumAttachment added = only(post);
        assertThat(added.getRevisionState()).isEqualTo(ForumAttachment.PENDING_ADD);
        assertThat(stored(added)).exists();

        // Readers neither see it nor get a link; the uploader gets an inline link only.
        mvc.perform(get("/api/forum/posts/{id}", post.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments", hasSize(0)));
        mvc.perform(get(access(added)).with(as("other"))).andExpect(status().isNotFound());
        mvc.perform(get(access(added)).with(as("owner"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.url").exists()).andExpect(jsonPath("$.downloadUrl").doesNotExist());

        mvc.perform(get("/api/admin/moderation").with(as("admin"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + post.getId() + ")].details.reviewFiles[0].change").value("added"));

        decide(post, "approve");
        assertThat(attachments.findById(added.getId()).orElseThrow().getRevisionState()).isNull();
        mvc.perform(get("/api/forum/posts/{id}", post.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments", hasSize(1)));
        mvc.perform(get(access(added)).with(as("other"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.downloadUrl").exists());
    }

    @Test
    void removedFileStaysPublicUntilApprovalThenIsDeleted() throws Exception {
        ForumPost post = newPost(ModerationStatus.APPROVED);
        ForumAttachment published = attachment(post);

        mvc.perform(delete("/api/forum/posts/{id}/attachments/{aid}", post.getId(), published.getId()).with(as("owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments[0].revisionState").value("PENDING_REMOVE"));
        mvc.perform(get("/api/forum/posts/{id}", post.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments", hasSize(1)))
                .andExpect(jsonPath("$.attachments[0].revisionState").doesNotExist());
        mvc.perform(get(access(published)).with(as("other"))).andExpect(status().isOk());

        decide(post, "approve");
        assertThat(attachments.findById(published.getId())).isEmpty();
        assertThat(stored(published)).doesNotExist();
    }

    @Test
    void rejectingTheEditDeletesNewFilesAndKeepsRemovedOnes() throws Exception {
        ForumPost post = newPost(ModerationStatus.APPROVED);
        ForumAttachment published = attachment(post);
        upload(post, "owner", mp3("new.mp3")).andExpect(status().isOk());
        mvc.perform(delete("/api/forum/posts/{id}/attachments/{aid}", post.getId(), published.getId()).with(as("owner")))
                .andExpect(status().isOk());
        ForumAttachment added = attachments.findByPost_IdOrderByCreatedAtAsc(post.getId()).stream()
                .filter(ForumAttachment::isPendingAdd).findFirst().orElseThrow();

        decide(post, "reject");

        assertThat(attachments.findById(added.getId())).isEmpty();
        assertThat(stored(added)).doesNotExist();
        ForumAttachment kept = attachments.findById(published.getId()).orElseThrow();
        assertThat(kept.getRevisionState()).isNull();
        assertThat(stored(kept)).exists();
    }

    @Test
    void withdrawnRemovalCanBeTakenBackBeforeReview() throws Exception {
        ForumPost post = newPost(ModerationStatus.APPROVED);
        ForumAttachment published = attachment(post);
        mvc.perform(delete("/api/forum/posts/{id}/attachments/{aid}", post.getId(), published.getId()).with(as("owner")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/forum/posts/{id}/attachments/{aid}/keep", post.getId(), published.getId()).with(as("owner")))
                .andExpect(status().isOk());
        assertThat(attachments.findById(published.getId()).orElseThrow().getRevisionState()).isNull();
    }

    @Test
    void notYetApprovedPostChangesItsFilesDirectly() throws Exception {
        ForumPost post = newPost(ModerationStatus.NEEDS_FIXING);
        ForumAttachment existing = attachment(post);

        upload(post, "owner", mp3("direct.mp3")).andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationStatus").value("PENDING"));
        mvc.perform(delete("/api/forum/posts/{id}/attachments/{aid}", post.getId(), existing.getId()).with(as("owner")))
                .andExpect(status().isOk());

        assertThat(attachments.findById(existing.getId())).isEmpty();
        assertThat(stored(existing)).doesNotExist();
        assertThat(only(post).getRevisionState()).isNull();
        assertThat(posts.findById(post.getId()).orElseThrow().getRevisionStatus()).isNull();
    }

    @Test
    void infectedFileIsRefusedAndNothingIsKept() throws Exception {
        ForumPost post = newPost(ModerationStatus.APPROVED);
        byte[] infected = MediaFixtures.mp3();
        byte[] eicar = TestScannerConfig.EICAR.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(eicar, 0, infected, 30, eicar.length);

        Set<Path> before = storedFiles();

        upload(post, "owner", new MockMultipartFile("files", "virus.mp3", "audio/mpeg", infected))
                .andExpect(status().is4xxClientError());

        assertThat(attachments.findByPost_IdOrderByCreatedAtAsc(post.getId())).isEmpty();
        assertThat(posts.findById(post.getId()).orElseThrow().getRevisionStatus()).isNull();
        assertThat(storedFiles()).isEqualTo(before);
    }

    @Test
    void sixthFileIsRefusedCountingKeptAndPendingFiles() throws Exception {
        ForumPost post = newPost(ModerationStatus.APPROVED);
        for (int i = 0; i < 4; i++) attachment(post);
        upload(post, "owner", mp3("fifth.mp3")).andExpect(status().isOk());

        upload(post, "owner", mp3("sixth.mp3")).andExpect(status().isBadRequest());
        assertThat(attachments.findByPost_IdOrderByCreatedAtAsc(post.getId())).hasSize(5);
    }

    @Test
    void onlyTheAuthorOrAnAdminChangesFilesAndRejectedPostsAreLocked() throws Exception {
        ForumPost post = newPost(ModerationStatus.APPROVED);
        ForumAttachment published = attachment(post);

        upload(post, "other", mp3("intruder.mp3")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/forum/posts/{id}/attachments/{aid}", post.getId(), published.getId()).with(as("other")))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/forum/posts/{id}/attachments", post.getId()).file(mp3("anon.mp3")))
                .andExpect(status().isUnauthorized());

        ForumPost rejected = newPost(ModerationStatus.REJECTED);
        upload(rejected, "owner", mp3("late.mp3")).andExpect(status().isBadRequest());
        assertThat(attachments.findByPost_IdOrderByCreatedAtAsc(post.getId())).hasSize(1);
    }

    private ResultActions upload(ForumPost post, String token, MockMultipartFile file) throws Exception {
        return mvc.perform(multipart("/api/forum/posts/{id}/attachments", post.getId()).file(file).with(as(token)));
    }

    private void decide(ForumPost post, String decision) throws Exception {
        long version = posts.findById(post.getId()).orElseThrow().getVersion();
        mvc.perform(post("/api/admin/moderation/FORUM/{id}/{decision}", post.getId(), decision).with(as("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + ",\"note\":\"\"}"))
                .andExpect(status().is2xxSuccessful());
    }

    private ForumAttachment only(ForumPost post) {
        List<ForumAttachment> files = attachments.findByPost_IdOrderByCreatedAtAsc(post.getId());
        assertThat(files).hasSize(1);
        return files.get(0);
    }

    private static MockMultipartFile mp3(String name) {
        return new MockMultipartFile("files", name, "audio/mpeg", MediaFixtures.mp3());
    }

    private static Set<Path> storedFiles() throws java.io.IOException {
        try (var files = Files.list(storage)) {
            return files.collect(java.util.stream.Collectors.toSet());
        }
    }

    private static Path stored(ForumAttachment attachment) {
        return storage.resolve(attachment.getStoredFilename());
    }

    private static String access(ForumAttachment attachment) {
        return "/api/forum/attachments/" + attachment.getId() + "/file-access";
    }

    private ForumAttachment attachment(ForumPost post) throws Exception {
        String name = UUID.randomUUID() + ".mp3";
        byte[] bytes = MediaFixtures.mp3();
        Files.write(storage.resolve(name), bytes);
        return attachments.saveAndFlush(ForumAttachment.builder().post(post).author(owner)
                .originalFilename("existing.mp3").storedFilename(name).mimeType("audio/mpeg")
                .type(ForumAttachmentType.AUDIO).sizeBytes((long) bytes.length).scanStatus(ScanStatus.CLEAN).build());
    }

    private ForumPost newPost(ModerationStatus status) {
        return posts.saveAndFlush(ForumPost.builder().author(owner).title("Post with files " + suffix)
                .content("Body").moderationStatus(status)
                .tags(new HashSet<>(Set.of(tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow())))
                .build());
    }

    private User account(String name, String role) {
        User user = users.saveAndFlush(User.builder().username("files-" + name + "-" + suffix)
                .email(name + "-" + suffix + "@files.example.test").keycloakId("files-" + name + "-" + suffix)
                .passwordHash("external").build());
        when(decoder.decode(name)).thenReturn(Jwt.withTokenValue(name).header("alg", "RS256")
                .subject(user.getKeycloakId()).claim("email", user.getEmail())
                .claim("preferred_username", user.getUsername())
                .claim("realm_access", Map.of("roles", List.of(role))).build());
        return user;
    }

    private RequestPostProcessor as(String token) {
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
    }
}
