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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * An author deleting a learning material: at once while it was never approved, otherwise as a request that an
 * administrator accepts (material and file are deleted) or rejects (nothing changes).
 */
@SpringBootTest
@AutoConfigureMockMvc
class MaterialAuthorDeleteIntegrationTest {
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
    void neverApprovedMaterialIsDeletedAtOnceWithItsFile() throws Exception {
        for (ModerationStatus state : List.of(ModerationStatus.PENDING, ModerationStatus.NEEDS_FIXING, ModerationStatus.REJECTED)) {
            Resource material = newMaterial(state);
            mvc.perform(delete("/api/learning-materials/{id}", material.getId()).with(as("owner")))
                    .andExpect(status().isNoContent());
            assertThat(materials.findById(material.getId())).isEmpty();
            assertThat(Path.of(material.getPath())).doesNotExist();
        }
    }

    @Test
    void onlyTheAuthorCanDelete() throws Exception {
        Resource material = newMaterial(ModerationStatus.PENDING);
        mvc.perform(delete("/api/learning-materials/{id}", material.getId()).with(as("other")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/learning-materials/{id}", material.getId())).andExpect(status().isUnauthorized());
        assertThat(materials.findById(material.getId())).isPresent();
    }

    @Test
    void approvedMaterialStaysPublicAndWaitsForAnAdministrator() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        mvc.perform(delete("/api/learning-materials/{id}", material.getId()).with(as("owner")))
                .andExpect(status().isAccepted());
        assertThat(materials.findById(material.getId())).isPresent();
        assertThat(Path.of(material.getPath())).exists();

        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(as("other"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.deletionRequested").value(false));
        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(as("owner"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.deletionRequested").value(true));
        mvc.perform(get("/api/admin/moderation").with(as("admin"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.area == 'LEARNING_MATERIAL' && @.id == " + material.getId() + ")].details.deletionRequest")
                        .value(org.hamcrest.Matchers.contains(true)));
        // The author can't edit while the request is open.
        mvc.perform(put("/api/learning-materials/{id}", material.getId()).with(as("owner"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"New title\",\"type\":\"AUDIO\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void acceptingTheRequestDeletesMaterialAndFile() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        mvc.perform(delete("/api/learning-materials/{id}", material.getId()).with(as("owner")))
                .andExpect(status().isAccepted());
        decide(material, "approve");
        assertThat(materials.findById(material.getId())).isEmpty();
        assertThat(Path.of(material.getPath())).doesNotExist();
    }

    @Test
    void rejectingOrWithdrawingKeepsTheMaterial() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        mvc.perform(delete("/api/learning-materials/{id}", material.getId()).with(as("owner")))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/admin/moderation/LEARNING_MATERIAL/{id}/reject", material.getId()).with(as("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Still useful\"}"))
                .andExpect(status().is2xxSuccessful());
        assertThat(materials.findById(material.getId()).orElseThrow().isDeletionRequested()).isFalse();
        assertThat(Path.of(material.getPath())).exists();
        // The author is told why; other readers see nothing.
        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(as("owner"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.deletionRejectionNote").value("Still useful"))
                .andExpect(jsonPath("$.deletionRejectedAt").exists());
        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(as("other"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.deletionRejectionNote").doesNotExist());

        mvc.perform(delete("/api/learning-materials/{id}", material.getId()).with(as("owner")))
                .andExpect(status().isAccepted());
        // A new request replaces the old rejection note.
        assertThat(materials.findById(material.getId()).orElseThrow().getDeletionRejectionNote()).isNull();
        mvc.perform(delete("/api/learning-materials/{id}/deletion-request", material.getId()).with(as("other")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/learning-materials/{id}/deletion-request", material.getId()).with(as("owner")))
                .andExpect(status().isNoContent());
        assertThat(materials.findById(material.getId()).orElseThrow().isDeletionRequested()).isFalse();
    }

    @Test
    void needsFixingIsNotAnOptionForADeletionRequest() throws Exception {
        Resource material = newMaterial(ModerationStatus.APPROVED);
        mvc.perform(delete("/api/learning-materials/{id}", material.getId()).with(as("owner")))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/admin/moderation/LEARNING_MATERIAL/{id}/needs-fixing", material.getId()).with(as("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"x\"}"))
                .andExpect(status().isBadRequest());
        assertThat(materials.findById(material.getId())).isPresent();
    }

    private void decide(Resource material, String decision) throws Exception {
        mvc.perform(post("/api/admin/moderation/LEARNING_MATERIAL/{id}/{decision}", material.getId(), decision).with(as("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"\"}"))
                .andExpect(status().is2xxSuccessful());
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
