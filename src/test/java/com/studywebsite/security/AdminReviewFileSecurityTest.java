package com.studywebsite.security;

import com.studywebsite.model.ForumAttachment;
import com.studywebsite.model.ForumAttachmentType;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.User;
import com.studywebsite.repository.ForumAttachmentRepository;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.UserRepository;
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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pending files are reviewable by administrators only, and only as sandboxed downloads. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:adminreviewfiles;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class AdminReviewFileSecurityTest {
    private static final byte[] BYTES = "%PDF-1.4 pending review bytes".getBytes(StandardCharsets.US_ASCII);

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ForumAttachmentRepository attachments;
    @Autowired ResourceRepository materials;
    @MockitoBean JwtDecoder decoder;
    @TempDir static Path forumStorage;
    @TempDir static Path materialStorage;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("app.upload.forum-directory", forumStorage::toString);
        properties.add("app.upload.material-directory", materialStorage::toString);
    }

    @Test
    void everyReviewRouteRejectsAnonymousAndNonAdminCallers() throws Exception {
        User author = user();
        ForumAttachment attachment = pendingForumAttachment(author);
        Resource material = pendingMaterial(author);
        for (String url : new String[]{
                "/api/admin/previews/forum-files/" + attachment.getId(),
                "/api/admin/previews/forum-files/" + attachment.getId() + "/pages/1",
                "/api/admin/previews/material-files/" + material.getId() + "/pages/1",
                "/api/admin/previews/material-files/" + material.getId()}) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(get(url).with(TestAuth.viewer(author.getId()))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(TestAuth.contributor(author.getId()))).andExpect(status().isForbidden());
        }
    }

    @Test
    void adminDownloadsPendingFilesAsSandboxedAttachmentsWhilePublicRoutesStayHidden() throws Exception {
        User author = user();
        User admin = user();
        ForumAttachment attachment = pendingForumAttachment(author);
        Resource material = pendingMaterial(author);

        for (String url : new String[]{
                "/api/admin/previews/forum-files/" + attachment.getId(),
                "/api/admin/previews/material-files/" + material.getId()}) {
            mvc.perform(get(url).with(TestAuth.admin(admin.getId())))
                    .andExpect(status().isOk())
                    .andExpect(content().bytes(BYTES))
                    .andExpect(header().string("Content-Type", "application/octet-stream"))
                    .andExpect(header().string("Content-Disposition", containsString("attachment")))
                    .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                    .andExpect(header().string("Cache-Control", containsString("no-store")));
        }

        // Admin access does not open the public routes for unpublished content.
        mvc.perform(get("/api/forum/attachments/" + attachment.getId() + "/file-access")
                        .with(TestAuth.contributor(author.getId())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/learning-materials/" + material.getId() + "/file-access"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/learning-materials/" + material.getId() + "/file-access")
                        .with(TestAuth.contributor(admin.getId() + 1_000L)))
                .andExpect(status().isNotFound());
    }

    @Test
    void moderationQueueLinksPendingFilesToTheAdminRoutes() throws Exception {
        User author = user();
        User admin = user();
        ForumAttachment attachment = pendingForumAttachment(author);
        Resource material = pendingMaterial(author);

        mvc.perform(get("/api/admin/moderation").with(TestAuth.admin(admin.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].details.reviewFiles[*].contentUrl",
                        hasItem("/api/admin/previews/forum-files/" + attachment.getId())))
                .andExpect(jsonPath("$[*].details.reviewFiles[*].contentUrl",
                        hasItem("/api/admin/previews/material-files/" + material.getId())));
    }

    @Test
    void renderedPagesAreBoundToTheCleanReviewFile() throws Exception {
        var admin = TestAuth.admin(user().getId());
        var material = pendingMaterial(user());
        String url = "/api/admin/previews/material-files/" + material.getId() + "/pages/";
        mvc.perform(get(url + 1).with(admin)).andExpect(status().isNotFound());

        var directory = materialStorage.resolve(UUID.randomUUID() + ".rendered.pdf");
        Files.createDirectory(directory);
        Files.write(directory.resolve("document.pdf"), BYTES);
        Files.write(directory.resolve("1.jpg"), new byte[]{1, 2, 3});
        material.setPath(directory.toString());
        material.setScanStatus(com.studywebsite.model.ScanStatus.CLEAN);
        materials.saveAndFlush(material);
        mvc.perform(get(url + 1).with(admin)).andExpect(status().isOk())
                .andExpect(header().string("X-Page-Count", "1"))
                .andExpect(content().contentType("image/jpeg"))
                .andExpect(content().bytes(new byte[]{1, 2, 3}));
        mvc.perform(get(url + 2).with(admin)).andExpect(status().isNotFound());
    }

    @Test
    void missingReviewFileIsNotFound() throws Exception {
        mvc.perform(get("/api/admin/previews/forum-files/999999").with(TestAuth.admin(user().getId())))
                .andExpect(status().isNotFound());
    }

    private ForumAttachment pendingForumAttachment(User author) throws Exception {
        ForumPost post = posts.saveAndFlush(ForumPost.builder().author(author).title("Pending " + suffix())
                .content("Awaiting review").moderationStatus(ModerationStatus.PENDING).build());
        String stored = UUID.randomUUID() + ".pdf";
        Files.write(forumStorage.resolve(stored), BYTES);
        return attachments.saveAndFlush(ForumAttachment.builder().post(post).author(author)
                .originalFilename("pending.pdf").storedFilename(stored).mimeType("application/pdf")
                .type(ForumAttachmentType.PDF).sizeBytes((long) BYTES.length).build());
    }

    private Resource pendingMaterial(User author) throws Exception {
        Path file = materialStorage.resolve(UUID.randomUUID() + ".pdf");
        Files.write(file, BYTES);
        return materials.saveAndFlush(Resource.builder().author(author).title("Pending material " + suffix())
                .type(ResourceType.PDF).path(file.toString()).originalFilename("material.pdf")
                .contentType("application/pdf").sizeBytes((long) BYTES.length)
                .moderationStatus(ModerationStatus.PENDING).build());
    }

    private User user() {
        String name = "review." + suffix();
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
