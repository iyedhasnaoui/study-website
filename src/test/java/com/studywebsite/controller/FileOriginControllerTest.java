package com.studywebsite.controller;

import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.model.User;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.service.files.FileUrlSigner;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The file origin: separate host, signed links, clean scans only, hardened response headers. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:fileorigin;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class FileOriginControllerTest {
    private static final byte[] BYTES = "%PDF-1.4 signed bytes".getBytes(StandardCharsets.US_ASCII);

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ResourceRepository materials;
    @Autowired FileUrlSigner signer;
    @MockitoBean JwtDecoder decoder;
    @TempDir static Path materialStorage;
    @TempDir static Path thumbnailStorage;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("app.upload.material-directory", materialStorage::toString);
        properties.add("app.upload.thumbnail-directory", thumbnailStorage::toString);
    }

    private Resource material(ScanStatus scan, ModerationStatus moderation) throws Exception {
        User author = users.saveAndFlush(User.builder().username("origin-" + UUID.randomUUID())
                .email(UUID.randomUUID() + "@example.test").passwordHash("external").build());
        Path file = materialStorage.resolve(UUID.randomUUID() + ".pdf");
        Files.write(file, BYTES);
        return materials.saveAndFlush(Resource.builder().author(author).title("Signed").type(ResourceType.PDF)
                .path(file.toString()).originalFilename("signed.pdf").contentType("application/pdf")
                .sizeBytes((long) BYTES.length).moderationStatus(moderation).scanStatus(scan).build());
    }

    /** Turns a signed URL into a request on the given host. */
    private MockHttpServletRequestBuilder request(String url, String host) {
        String relative = url.substring(url.indexOf("/files/"));
        return get(relative).with(r -> { r.setServerName(host); return r; });
    }

    @Test
    void validSignedLinkServesTheFileWithHardenedHeaders() throws Exception {
        Resource material = material(ScanStatus.CLEAN, ModerationStatus.APPROVED);
        String url = signer.url("material", material.getId(), "inline", Instant.now().plusSeconds(60));

        mvc.perform(request(url, "files.test"))
                .andExpect(status().isOk())
                .andExpect(content().bytes(BYTES))
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", containsString("inline")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; object-src 'none'; sandbox"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));
    }

    @Test
    void attachmentLinksForceADownload() throws Exception {
        Resource material = material(ScanStatus.CLEAN, ModerationStatus.APPROVED);
        String url = signer.url("material", material.getId(), "attachment", Instant.now().plusSeconds(60));

        mvc.perform(request(url, "files.test")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")));
    }

    @Test
    void rangeRequestsAreSupportedForPdfJs() throws Exception {
        Resource material = material(ScanStatus.CLEAN, ModerationStatus.APPROVED);
        String url = signer.url("material", material.getId(), "inline", Instant.now().plusSeconds(60));

        mvc.perform(request(url, "files.test").header("Range", "bytes=0-4"))
                .andExpect(status().isPartialContent())
                .andExpect(content().bytes("%PDF-".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void tamperedExpiredAndWrongHostLinksAreRefused() throws Exception {
        Resource material = material(ScanStatus.CLEAN, ModerationStatus.APPROVED);
        String url = signer.url("material", material.getId(), "inline", Instant.now().plusSeconds(60));
        Resource other = material(ScanStatus.CLEAN, ModerationStatus.APPROVED);

        mvc.perform(request(url.replace("/material/" + material.getId(), "/material/" + other.getId()), "files.test"))
                .andExpect(status().isForbidden());
        mvc.perform(request(url.replace("d=inline", "d=attachment"), "files.test")).andExpect(status().isForbidden());
        mvc.perform(request(signer.url("material", material.getId(), "inline", Instant.now().minusSeconds(5)), "files.test"))
                .andExpect(status().isForbidden());
        // The application host never serves files, even with a valid signature.
        mvc.perform(request(url, "localhost")).andExpect(status().isNotFound());
    }

    @Test
    void filesThatAreNotCleanAreNeverServed() throws Exception {
        for (ScanStatus scan : new ScanStatus[]{null, ScanStatus.INFECTED, ScanStatus.FAILED}) {
            Resource material = material(scan, ModerationStatus.APPROVED);
            String url = signer.url("material", material.getId(), "inline", Instant.now().plusSeconds(60));
            mvc.perform(request(url, "files.test")).andExpect(status().isNotFound());
        }
    }

    @Test
    void fileHostDoesNotExposeTheApi() throws Exception {
        mvc.perform(get("/api/learning-materials").with(r -> { r.setServerName("files.test"); return r; }))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/learning-materials")).andExpect(status().isOk());
    }

    @Test
    void fileAccessRoutesNeedAnAccountAndOfferDownloadsOnlyWhenApproved() throws Exception {
        Resource approved = material(ScanStatus.CLEAN, ModerationStatus.APPROVED);
        Resource unscanned = material(null, ModerationStatus.APPROVED);

        mvc.perform(get("/api/learning-materials/" + approved.getId() + "/file-access")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/learning-materials/" + approved.getId() + "/file-access").with(TestAuth.viewer(1L)))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.downloadUrl")
                        .value(containsString("d=attachment")));
        mvc.perform(get("/api/learning-materials/" + unscanned.getId() + "/file-access").with(TestAuth.viewer(1L)))
                .andExpect(status().isNotFound());
    }

    @Test
    void thumbnailsAreServedAsJpegAndOnlyLinkedForSignedInUsers() throws Exception {
        Resource material = material(ScanStatus.CLEAN, ModerationStatus.APPROVED);
        Files.write(thumbnailStorage.resolve("thumb.jpg"), new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2});
        material.setThumbnailFilename("thumb.jpg");
        materials.saveAndFlush(material);

        mvc.perform(get("/api/learning-materials")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$[?(@.id == " + material.getId() + ")].thumbnailUrl").value(org.hamcrest.Matchers.contains((Object) null)));
        String body = mvc.perform(get("/api/learning-materials").with(TestAuth.viewer(1L))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        java.util.regex.Matcher link = java.util.regex.Pattern.compile("\"thumbnailUrl\":\"(http://files.test/files/thumb/" + material.getId() + "[^\"]+)\"").matcher(body);
        org.junit.jupiter.api.Assertions.assertTrue(link.find(), body);

        mvc.perform(request(link.group(1), "files.test"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        // Unsigned or tampered thumbnail links are refused like any other file link.
        mvc.perform(request(link.group(1).replace("/thumb/" + material.getId(), "/thumb/" + (material.getId() + 1)), "files.test"))
                .andExpect(status().isForbidden());
    }
}
