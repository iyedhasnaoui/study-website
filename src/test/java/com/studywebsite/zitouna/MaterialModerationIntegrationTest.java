package com.studywebsite.zitouna;

import com.studywebsite.support.MediaFixtures;
import com.studywebsite.model.User;
import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;
import com.studywebsite.model.TagTypeDefinition;
import com.studywebsite.model.ZitounaTag;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.TagTypeDefinitionRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MaterialModerationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired TagTypeDefinitionRepository types;
    @Autowired ZitounaTagRepository tags;
    @MockitoBean JwtDecoder decoder;
    @TempDir static Path storage;

    @DynamicPropertySource
    static void configureStorage(DynamicPropertyRegistry properties) {
        properties.add("app.upload.material-directory", storage::toString);
    }

    @Test
    void submittedDescriptionAndMetadataReachTheAdminQueueOnly() throws Exception {
        User author = users.saveAndFlush(User.builder().username("material-review")
                .email("material-review@example.test").passwordHash("external").build());
        var type = types.saveAndFlush(TagTypeDefinition.builder().name("Material institution").field(TagField.INSTITUTION)
                .active(true).minimumInstitutions(0).minimumPrograms(0).build());
        var tag = tags.saveAndFlush(ZitounaTag.builder().name("Review campus").normalizedName("review-campus")
                .type(type).status(TagStatus.APPROVED).build());
        var payload = new MockMultipartFile("payload", "", "application/json", """
                {"title":"Local notes","description":"A useful material description.","type":"PDF",
                 "tags":{"institutionIds":[%d]}}
                """.formatted(tag.getId()).getBytes(StandardCharsets.UTF_8));
        var file = new MockMultipartFile("file", "notes.pdf", "application/pdf",
                MediaFixtures.pdf());
        mvc.perform(multipart("/api/learning-materials").file(payload).file(file)
                        .with(TestAuth.viewer(author.getId())))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/learning-materials").file(payload).file(file)
                        .with(TestAuth.contributor(author.getId())))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/admin/moderation")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/moderation").with(TestAuth.viewer(author.getId())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/moderation").with(TestAuth.admin(author.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.title == 'Local notes')].details.description")
                        .value(org.hamcrest.Matchers.contains("A useful material description.")))
                .andExpect(jsonPath("$[?(@.title == 'Local notes')].details.type")
                        .value(org.hamcrest.Matchers.contains("PDF")))
                .andExpect(jsonPath("$[?(@.title == 'Local notes')].authorUsername")
                        .value(org.hamcrest.Matchers.contains("material-review")))
                .andExpect(jsonPath("$[?(@.title == 'Local notes')].details.filename")
                        .value(org.hamcrest.Matchers.contains("notes.pdf")))
                .andExpect(jsonPath("$[?(@.title == 'Local notes')].details.tags[0]")
                        .value(org.hamcrest.Matchers.contains("Review campus")))
                .andExpect(jsonPath("$[0].submittedAt").exists());
        mvc.perform(get("/api/learning-materials")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void singleMaterialIsVisibleToItsAuthorAndAdminsWhileUnpublished() throws Exception {
        User author = users.saveAndFlush(User.builder().username("single-author")
                .email("single-author@example.test").passwordHash("external").build());
        User other = users.saveAndFlush(User.builder().username("single-other")
                .email("single-other@example.test").passwordHash("external").build());
        var type = types.saveAndFlush(TagTypeDefinition.builder().name("Single institution").field(TagField.INSTITUTION)
                .active(true).minimumInstitutions(0).minimumPrograms(0).build());
        var tag = tags.saveAndFlush(ZitounaTag.builder().name("Single campus").normalizedName("single-campus")
                .type(type).status(TagStatus.APPROVED).build());
        var payload = new MockMultipartFile("payload", "", "application/json",
                ("{\"title\":\"Single\",\"type\":\"PDF\",\"tags\":{\"institutionIds\":[%d]}}"
                        .formatted(tag.getId())).getBytes(StandardCharsets.UTF_8));
        var file = new MockMultipartFile("file", "single.pdf", "application/pdf", MediaFixtures.pdf());
        String body = mvc.perform(multipart("/api/learning-materials").file(payload).file(file)
                        .with(TestAuth.contributor(author.getId())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = body.replaceAll("(?s).*?\"id\":(\\d+).*", "$1");

        mvc.perform(get("/api/learning-materials/" + id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/learning-materials/" + id).with(TestAuth.contributor(other.getId())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/learning-materials/" + id).with(TestAuth.contributor(author.getId())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Single"));
        mvc.perform(get("/api/learning-materials/" + id).with(TestAuth.admin(other.getId())))
                .andExpect(status().isOk());

        // File links follow the same rule and need an account: only the author (or an admin) before approval.
        // Uploads are scanned clean, so the author gets a viewing link but no download link while unapproved.
        mvc.perform(get("/api/learning-materials/" + id + "/file-access")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/learning-materials/" + id + "/file-access").with(TestAuth.contributor(other.getId())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/learning-materials/" + id + "/file-access").with(TestAuth.contributor(author.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.startsWith("http://files.test/files/material/" + id + "?d=inline")))
                .andExpect(jsonPath("$.downloadUrl").doesNotExist());
        // A PDF upload gets its first-page thumbnail at upload time, linked for signed-in callers only.
        mvc.perform(get("/api/learning-materials/" + id).with(TestAuth.contributor(author.getId())))
                .andExpect(jsonPath("$.thumbnailUrl").value(org.hamcrest.Matchers.startsWith("http://files.test/files/thumb/" + id)));
        mvc.perform(get("/api/learning-materials/" + id).with(TestAuth.admin(other.getId())))
                .andExpect(jsonPath("$.thumbnailUrl").value(org.hamcrest.Matchers.startsWith("http://files.test/files/thumb/" + id)));
    }

    @Test
    void infectedUploadIsRejectedAndNothingIsStored() throws Exception {
        User author = users.saveAndFlush(User.builder().username("infected-author")
                .email("infected-author@example.test").passwordHash("external").build());
        var type = types.saveAndFlush(TagTypeDefinition.builder().name("Infected institution").field(TagField.INSTITUTION)
                .active(true).minimumInstitutions(0).minimumPrograms(0).build());
        var tag = tags.saveAndFlush(ZitounaTag.builder().name("Infected campus").normalizedName("infected-campus")
                .type(type).status(TagStatus.APPROVED).build());
        var payload = new MockMultipartFile("payload", "", "application/json",
                ("{\"title\":\"Bad\",\"type\":\"PDF\",\"tags\":{\"institutionIds\":[%d]}}"
                        .formatted(tag.getId())).getBytes(StandardCharsets.UTF_8));
        var out = new java.io.ByteArrayOutputStream();
        out.writeBytes(MediaFixtures.pdf());
        out.writeBytes(com.studywebsite.support.TestScannerConfig.EICAR.getBytes(StandardCharsets.US_ASCII));
        var file = new MockMultipartFile("file", "bad.pdf", "application/pdf", out.toByteArray());

        mvc.perform(multipart("/api/learning-materials").file(payload).file(file)
                        .with(TestAuth.contributor(author.getId())))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/admin/moderation").with(TestAuth.admin(author.getId())))
                .andExpect(jsonPath("$[?(@.title == 'Bad')]").isEmpty());
    }
}
