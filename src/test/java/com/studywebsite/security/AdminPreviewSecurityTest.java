package com.studywebsite.security;
import com.studywebsite.model.*;
import com.studywebsite.repository.*;
import com.studywebsite.service.auth.AuthTokenService;
import com.studywebsite.service.media.ForumAttachmentStorageService;
import com.studywebsite.service.LearningMaterialStorageService;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:adminpreviews;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc @Transactional
class AdminPreviewSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired UserRoleRepository roles;
    @Autowired ForumPostRepository posts;
    @Autowired ForumReplyRepository replies;
    @Autowired ForumAttachmentRepository attachments;
    @Autowired RoadmapRepository roadmaps;
    @Autowired RoadmapNodeRepository nodes;
    @Autowired ResourceRepository materials;
    @Autowired AuthTokenService tokens;
    @MockitoBean ForumAttachmentStorageService forumStorage;
    @MockitoBean LearningMaterialStorageService materialStorage;
    @TempDir Path directory;
    private User user(boolean admin) {
        String id=UUID.randomUUID().toString();var u=new User();u.setUsername(id.substring(0,20));u.setEmail(id+"@example.test");u.setPasswordHash("unused");users.saveAndFlush(u);
        for(String role:admin ? List.of("USER","ADMIN") : List.of("USER")) {
            var r=roles.save(UserRole.builder().id(new UserRoleId(u.getId(),role)).user(u).role(role).build());u.getUserRoles().add(r);
        }
        return u;
    }
    private String bearer(User user) {return "Bearer "+tokens.issueAuthentication(user).value();}
    @Test void everyPreviewRouteRejectsAnonymousAndOrdinaryUsersBeforeLookingUpContent() throws Exception {
        String ordinary=bearer(user(false));
        for(String path:List.of("/FORUM/1","/ROADMAP/1","/LEARNING_MATERIAL/1","/forum-files/1","/material-files/1","/forum-files/1/pages/1","/material-files/1/pages/1","/REPLY_ATTACHMENT/1")) {
            mvc.perform(get("/api/admin/previews"+path)).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/admin/previews"+path).header("Authorization",ordinary)).andExpect(status().isForbidden());
        }
        verifyNoInteractions(forumStorage,materialStorage);
    }
    @Test void adminCanViewPendingForumPdfPagesButCannotDownloadTheOriginal() throws Exception {
        User admin=user(true);String authorization=bearer(admin);
        var post=posts.saveAndFlush(ForumPost.builder().author(admin).title("Pending post").content("Private full text").moderationStatus(ModerationStatus.PENDING).build());
        var attachment=attachments.saveAndFlush(ForumAttachment.builder().post(post).author(admin).originalFilename("review.pdf")
                .storedFilename("stored-preview.rendered.pdf").mimeType("application/pdf").type(ForumAttachmentType.PDF).sizeBytes(5L).build());
        Path pdf = Files.writeString(directory.resolve("document.pdf"), "rebuilt PDF");
        byte[] image = writePageImage();
        when(forumStorage.load("stored-preview.rendered.pdf")).thenReturn(new FileSystemResource(pdf));
        mvc.perform(get("/api/admin/previews/FORUM/"+post.getId()).header("Authorization",authorization))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.content").value("Private full text"))
                .andExpect(jsonPath("$.files[0].filename").value("review.pdf"))
                .andExpect(jsonPath("$.files[0].pageCount").value(1));
        String fileUrl = "/api/admin/previews/forum-files/" + attachment.getId();
        mvc.perform(get(fileUrl).header("Authorization", authorization)).andExpect(status().isNotFound());
        mvc.perform(get(fileUrl + "/pages/1").header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andExpect(content().bytes(image)).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(fileUrl + "/pages/2").header("Authorization", authorization)).andExpect(status().isNotFound());
        mvc.perform(get("/api/forum/attachments/"+attachment.getId()+"/content").header("Authorization",authorization)).andExpect(status().isNotFound());
    }
    @Test void adminCanReadAllPendingRoadmapStepsWithoutPublishingThem() throws Exception {
        User admin=user(true);String authorization=bearer(admin);
        var roadmap=roadmaps.saveAndFlush(Roadmap.builder().author(admin).title("Pending roadmap").moderationStatus(ModerationStatus.PENDING).build());
        var root=nodes.saveAndFlush(RoadmapNode.builder().roadmap(roadmap).title("First step").content("Full step text").orderIndex(0).build());
        nodes.saveAndFlush(RoadmapNode.builder().roadmap(roadmap).parentStep(root).title("Child step").content("Nested content").orderIndex(1).build());
        mvc.perform(get("/api/admin/previews/ROADMAP/"+roadmap.getId()).header("Authorization",authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.steps.length()").value(2)).andExpect(jsonPath("$.steps[0].content").value("Full step text"));
        mvc.perform(get("/api/roadmaps/"+roadmap.getId()+"/nodes").header("Authorization",authorization)).andExpect(status().isNotFound());
        assertThat(roadmaps.findById(roadmap.getId()).orElseThrow().getModerationStatus()).isEqualTo(ModerationStatus.PENDING);
    }
    @Test void legacyMaterialPdfCannotBeDownloadedOrApproved() throws Exception {
        User admin=user(true);String authorization=bearer(admin);Path file=Files.writeString(directory.resolve("review.pdf"),"material");
        var material=materials.saveAndFlush(com.studywebsite.model.Resource.builder().author(admin).title("Pending material").description("Full material details")
                .originalFilename("review.pdf").path(file.toString()).type(ResourceType.PDF).moderationStatus(ModerationStatus.PENDING).build());
        when(materialStorage.load(file.toString())).thenReturn(new FileSystemResource(file));
        mvc.perform(get("/api/admin/previews/LEARNING_MATERIAL/"+material.getId()).header("Authorization",authorization)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Full material details"));
        mvc.perform(get("/api/admin/previews/material-files/"+material.getId()).header("Authorization",authorization))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/moderation/LEARNING_MATERIAL/" + material.getId() + "/approve")
                        .header("Authorization", authorization)).andExpect(status().isBadRequest());
        material.setModerationStatus(ModerationStatus.APPROVED);
        materials.saveAndFlush(material);
        mvc.perform(get("/api/learning-materials/"+material.getId()+"/content").header("Authorization",authorization)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/previews/FORUM/9999999").header("Authorization",authorization)).andExpect(status().isNotFound());
    }
    @Test void replyAttachmentAppearsInQueueAndPublishesOnItsOwnApproval() throws Exception {
        User admin = user(true);
        String authorization = bearer(admin);
        var post = posts.saveAndFlush(ForumPost.builder().author(admin).title("Published post")
                .content("Post").moderationStatus(ModerationStatus.APPROVED).build());
        var reply = new ForumReply();
        reply.setAuthor(admin);
        reply.setPost(post);
        reply.setContent("Reply text");
        replies.saveAndFlush(reply);

        Path pdf = Files.writeString(directory.resolve("document.pdf"), "rebuilt PDF");
        writePageImage();
        var file = attachments.saveAndFlush(ForumAttachment.builder().reply(reply).author(admin)
                .originalFilename("reply.pdf").storedFilename("reply.rendered.pdf").mimeType("application/pdf")
                .type(ForumAttachmentType.PDF).sizeBytes(100L).moderationStatus(ModerationStatus.PENDING).build());
        when(forumStorage.load("reply.rendered.pdf")).thenReturn(new FileSystemResource(pdf));

        mvc.perform(get("/api/admin/moderation").header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].area").value("REPLY_ATTACHMENT"));
        mvc.perform(get("/api/admin/previews/REPLY_ATTACHMENT/" + file.getId()).header("Authorization", authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.files[0].pageCount").value(1));
        String publicUrl = "/api/forum/attachments/" + file.getId() + "/content";
        mvc.perform(get(publicUrl)).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/moderation/REPLY_ATTACHMENT/" + file.getId() + "/approve")
                        .header("Authorization", authorization)).andExpect(status().isNoContent());
        mvc.perform(get(publicUrl)).andExpect(status().isOk()).andExpect(content().string("rebuilt PDF"));
    }

    private byte[] writePageImage() throws Exception {
        Path image = directory.resolve("1.jpg");
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB),
                "jpg", image.toFile());
        return Files.readAllBytes(image);
    }

    @Test void revokedAdministratorCannotReuseAnOldTokenForPreview() throws Exception {
        User admin=user(true);String authorization=bearer(admin);
        roles.deleteById(new UserRoleId(admin.getId(),"ADMIN"));roles.flush();admin.getUserRoles().removeIf(r -> r.getRole().equals("ADMIN"));
        mvc.perform(get("/api/admin/previews/FORUM/1").header("Authorization",authorization)).andExpect(status().isForbidden());
    }
}
