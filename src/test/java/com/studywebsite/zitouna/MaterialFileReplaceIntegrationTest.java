package com.studywebsite.zitouna;

import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.model.User;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import com.studywebsite.support.MediaFixtures;
import com.studywebsite.support.TestScannerConfig;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Replacing the file of a learning material. On an approved material the new file waits beside the published one
 * until review; approval swaps them and deletes the old file, rejection deletes the new one.
 * Not transactional, so file deletions that wait for the commit really happen.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MaterialFileReplaceIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ResourceRepository materials;
    @Autowired ZitounaTagRepository tags;
    @MockitoBean JwtDecoder decoder;
    @TempDir static Path storage;
    @TempDir static Path thumbnails;

    private User owner;
    private String suffix;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("app.upload.material-directory", storage::toString);
        properties.add("app.upload.thumbnail-directory", thumbnails::toString);
    }

    @BeforeEach
    void seed() {
        suffix = UUID.randomUUID().toString().substring(0, 8);
        owner = account("owner", "CONTRIBUTOR");
        account("other", "CONTRIBUTOR");
        account("admin", "ADMIN");
    }

    @Test
    void replacementWaitsBesideThePublishedFileUntilApproval() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        Path published = Path.of(material.getPath());

        replace(material, "owner", "PDF", pdf("new.pdf", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingRevision").value(true))
                .andExpect(jsonPath("$.pendingFile").value(true))
                .andExpect(jsonPath("$.originalFilename").value("new.pdf"))
                .andExpect(jsonPath("$.type").value("PDF"))
                .andExpect(jsonPath("$.thumbnailUrl").value(containsString("/files/thumb-pending/")));
        Resource stored = materials.findById(material.getId()).orElseThrow();
        assertThat(stored.getPath()).isEqualTo(material.getPath());
        assertThat(Path.of(stored.getPendingPath())).exists();
        assertThat(stored.getPendingThumbnailFilename()).isNotNull();

        // Readers keep the published file; only the author's own view points at the new one (inline only).
        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(as("other"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.originalFilename").value("existing.mp3"))
                .andExpect(jsonPath("$.type").value("AUDIO"))
                .andExpect(jsonPath("$.pendingFile").value(false));
        mvc.perform(get(access(material)).with(as("other"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(containsString("/files/material/" + material.getId())))
                .andExpect(jsonPath("$.downloadUrl").exists());
        String pendingUrl = com.jayway.jsonpath.JsonPath.read(mvc.perform(get(access(material)).with(as("owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value(containsString("/files/material-pending/" + material.getId())))
                .andExpect(jsonPath("$.downloadUrl").doesNotExist())
                .andReturn().getResponse().getContentAsString(), "$.url");
        mvc.perform(origin(pendingUrl)).andExpect(status().isOk());
        // The signature covers the kind: a pending link can't be turned into a link to another kind of file.
        mvc.perform(origin(pendingUrl.replace("/material-pending/", "/material/"))).andExpect(status().isForbidden());

        // The review shows "File: old → new" and previews the new file first.
        mvc.perform(get("/api/admin/moderation").param("itemId", material.getId().toString()).with(as("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath(queued(material) + ".details.publishedFilename").value(org.hamcrest.Matchers.contains("existing.mp3")))
                .andExpect(jsonPath(queued(material) + ".details.filename").value(org.hamcrest.Matchers.contains("new.pdf")))
                .andExpect(jsonPath(queued(material) + ".details.reviewFiles[0].change").value(org.hamcrest.Matchers.contains("added")))
                .andExpect(jsonPath(queued(material) + ".details.reviewFiles[0].contentUrl").value(org.hamcrest.Matchers.contains("/api/admin/previews/material-files/" + material.getId() + "/pending")))
                .andExpect(jsonPath(queued(material) + ".details.reviewFiles[1].change").value(org.hamcrest.Matchers.contains("replaced")));
        mvc.perform(get("/api/admin/previews/material-files/{id}/pending", material.getId()).with(as("admin")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/previews/material-files/{id}/pending/pages/1", material.getId()).with(as("admin")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/previews/material-files/{id}/pending", material.getId()).with(as("owner")))
                .andExpect(status().isForbidden());

        decide(material, "approve");
        Resource approved = materials.findById(material.getId()).orElseThrow();
        assertThat(approved.getPath()).isEqualTo(stored.getPendingPath());
        assertThat(approved.getType()).isEqualTo(ResourceType.PDF);
        assertThat(approved.getOriginalFilename()).isEqualTo("new.pdf");
        assertThat(approved.getThumbnailFilename()).isEqualTo(stored.getPendingThumbnailFilename());
        assertThat(approved.hasPendingFile()).isFalse();
        assertThat(published).doesNotExist();
        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(as("other")))
                .andExpect(jsonPath("$.originalFilename").value("new.pdf"));
        mvc.perform(get("/api/admin/previews/material-files/{id}/pending", material.getId()).with(as("admin")))
                .andExpect(status().isNotFound());
        mvc.perform(origin(pendingUrl)).andExpect(status().isNotFound());
    }

    @Test
    void rejectingTheEditDeletesTheNewFileAndKeepsThePublishedOne() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        replace(material, "owner", "PDF", pdf("new.pdf", 1)).andExpect(status().isOk());
        Resource pending = materials.findById(material.getId()).orElseThrow();

        decide(material, "reject");

        Resource kept = materials.findById(material.getId()).orElseThrow();
        assertThat(kept.hasPendingFile()).isFalse();
        assertThat(kept.getPath()).isEqualTo(material.getPath());
        assertThat(Path.of(material.getPath())).exists();
        assertThat(Path.of(pending.getPendingPath())).doesNotExist();
        assertThat(thumbnails.resolve(pending.getPendingThumbnailFilename())).doesNotExist();
    }

    @Test
    void secondReplacementDropsTheFirstOne() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        replace(material, "owner", "PDF", pdf("first.pdf", 1)).andExpect(status().isOk());
        String first = materials.findById(material.getId()).orElseThrow().getPendingPath();

        replace(material, "owner", "AUDIO", new MockMultipartFile("file", "second.mp3", "audio/mpeg", MediaFixtures.mp3()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.originalFilename").value("second.mp3"));

        Resource stored = materials.findById(material.getId()).orElseThrow();
        assertThat(Path.of(first)).doesNotExist();
        assertThat(Path.of(stored.getPendingPath())).exists();
        assertThat(stored.getPendingType()).isEqualTo(ResourceType.AUDIO);
        assertThat(stored.getPendingThumbnailFilename()).isNull();
    }

    @Test
    void editWithoutFileKeepsAPendingReplacement() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        replace(material, "owner", "PDF", pdf("new.pdf", 1)).andExpect(status().isOk());

        mvc.perform(multipart(HttpMethod.PUT, "/api/learning-materials/{id}", material.getId())
                        .file(payload("AUDIO", "Renamed")).with(as("owner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Renamed"))
                .andExpect(jsonPath("$.originalFilename").value("new.pdf"));
        assertThat(materials.findById(material.getId()).orElseThrow().hasPendingFile()).isTrue();
    }

    @Test
    void notYetApprovedMaterialReplacesItsFileDirectly() throws Exception {
        Resource material = newMaterial(ModerationStatus.NEEDS_FIXING);
        Path old = Path.of(material.getPath());

        replace(material, "owner", "PDF", pdf("fixed.pdf", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationStatus").value("PENDING"))
                .andExpect(jsonPath("$.pendingFile").value(false))
                .andExpect(jsonPath("$.originalFilename").value("fixed.pdf"));

        Resource stored = materials.findById(material.getId()).orElseThrow();
        assertThat(stored.hasPendingFile()).isFalse();
        assertThat(stored.getRevisionStatus()).isNull();
        assertThat(stored.getType()).isEqualTo(ResourceType.PDF);
        assertThat(stored.getThumbnailFilename()).isNotNull();
        assertThat(Path.of(stored.getPath())).exists();
        assertThat(old).doesNotExist();
    }

    @Test
    void unsafeOrInvalidFilesAreRefusedAndNothingIsKept() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        Set<Path> before = storedFiles();

        ByteArrayOutputStream infected = new ByteArrayOutputStream();
        infected.writeBytes(MediaFixtures.pdf());
        infected.writeBytes(TestScannerConfig.EICAR.getBytes(StandardCharsets.US_ASCII));
        replace(material, "owner", "PDF", new MockMultipartFile("file", "bad.pdf", "application/pdf", infected.toByteArray()))
                .andExpect(status().is4xxClientError());
        // Over the page cap of the PDF worker.
        replace(material, "owner", "PDF", pdf("long.pdf", 151)).andExpect(status().isBadRequest());
        // The declared type must match the file.
        replace(material, "owner", "AUDIO", pdf("mismatch.pdf", 1)).andExpect(status().isBadRequest());

        Resource stored = materials.findById(material.getId()).orElseThrow();
        assertThat(stored.hasPendingFile()).isFalse();
        assertThat(stored.getRevisionStatus()).isNull();
        assertThat(storedFiles()).isEqualTo(before);
    }

    @Test
    void onlyTheAuthorOrAnAdminReplacesTheFile() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);

        replace(material, "other", "PDF", pdf("intruder.pdf", 1)).andExpect(status().isForbidden());
        mvc.perform(multipart(HttpMethod.PUT, "/api/learning-materials/{id}", material.getId())
                        .file(payload("PDF", "Anonymous")).file(pdf("anon.pdf", 1)))
                .andExpect(status().isUnauthorized());
        assertThat(materials.findById(material.getId()).orElseThrow().hasPendingFile()).isFalse();

        Resource rejected = newMaterial(ModerationStatus.REJECTED);
        replace(rejected, "owner", "PDF", pdf("late.pdf", 1)).andExpect(status().isBadRequest());
    }

    private ResultActions replace(Resource material, String token, String type, MockMultipartFile file) throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, "/api/learning-materials/{id}", material.getId())
                .file(payload(type, "Material " + suffix)).file(file).with(as(token)));
    }

    private MockMultipartFile payload(String type, String title) {
        long tag = tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow().getId();
        return new MockMultipartFile("payload", "", "application/json",
                ("{\"title\":\"%s\",\"type\":\"%s\",\"tags\":{\"institutionIds\":[%d]}}".formatted(title, type, tag))
                        .getBytes(StandardCharsets.UTF_8));
    }

    private void decide(Resource material, String decision) throws Exception {
        mvc.perform(post("/api/admin/moderation/LEARNING_MATERIAL/{id}/{decision}", material.getId(), decision).with(as("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"\"}"))
                .andExpect(status().is2xxSuccessful());
    }

    private static String queued(Resource material) {
        return "$[?(@.area == 'LEARNING_MATERIAL')]";
    }

    private static String access(Resource material) {
        return "/api/learning-materials/" + material.getId() + "/file-access";
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder origin(String url) {
        return get(url.substring(url.indexOf("/files/"))).with(request -> {
            request.setServerName("files.test");
            return request;
        });
    }

    private static MockMultipartFile pdf(String name, int pages) throws IOException {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) document.addPage(new PDPage());
            document.save(out);
            return new MockMultipartFile("file", name, "application/pdf", out.toByteArray());
        }
    }

    private static Set<Path> storedFiles() throws IOException {
        try (var files = Files.list(storage)) {
            return files.collect(Collectors.toSet());
        }
    }

    private Resource newMaterial(ModerationStatus status) throws IOException {
        Path file = storage.resolve(UUID.randomUUID() + ".mp3");
        byte[] bytes = MediaFixtures.mp3();
        Files.write(file, bytes);
        return materials.saveAndFlush(Resource.builder().author(owner).title("Material " + suffix)
                .type(ResourceType.AUDIO).path(file.toString()).originalFilename("existing.mp3")
                .contentType("audio/mpeg").sizeBytes((long) bytes.length).scanStatus(ScanStatus.CLEAN)
                .moderationStatus(status)
                .tags(new HashSet<>(Set.of(tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow())))
                .build());
    }

    private User account(String name, String role) {
        User user = users.saveAndFlush(User.builder().username("replace-" + name + "-" + suffix)
                .email(name + "-" + suffix + "@replace.example.test").keycloakId("replace-" + name + "-" + suffix)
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
