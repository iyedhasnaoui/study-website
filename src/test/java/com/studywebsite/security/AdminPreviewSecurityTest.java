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
        for(String path:List.of("/FORUM/1","/ROADMAP/1","/LEARNING_MATERIAL/1","/forum-files/1","/material-files/1")) {
            mvc.perform(get("/api/admin/previews"+path)).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/admin/previews"+path).header("Authorization",ordinary)).andExpect(status().isForbidden());
        }
        verifyNoInteractions(forumStorage,materialStorage);
    }
    @Test void adminCanReviewPendingForumAndDownloadButPublicRouteStaysHidden() throws Exception {
        User admin=user(true);String authorization=bearer(admin);
        var post=posts.saveAndFlush(ForumPost.builder().author(admin).title("Pending post").content("Private full text").moderationStatus(ModerationStatus.PENDING).build());
        var attachment=attachments.saveAndFlush(ForumAttachment.builder().post(post).author(admin).originalFilename("review.pdf")
                .storedFilename("stored-preview.pdf").mimeType("application/pdf").type(ForumAttachmentType.PDF).sizeBytes(5L).build());
        when(forumStorage.load("stored-preview.pdf")).thenReturn(new ByteArrayResource("bytes".getBytes()));
        mvc.perform(get("/api/admin/previews/FORUM/"+post.getId()).header("Authorization",authorization))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.content").value("Private full text")).andExpect(jsonPath("$.files[0].filename").value("review.pdf"));
        mvc.perform(get("/api/admin/previews/forum-files/"+attachment.getId()).header("Authorization",authorization))
                .andExpect(status().isOk()).andExpect(content().bytes("bytes".getBytes()))
                .andExpect(header().string("Content-Type","application/octet-stream"))
                .andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.startsWith("attachment;")))
                .andExpect(header().string("Cache-Control","no-store"));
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
    @Test void adminCanDownloadPendingMaterialAndMissingPreviewReturns404() throws Exception {
        User admin=user(true);String authorization=bearer(admin);Path file=Files.writeString(directory.resolve("review.pdf"),"material");
        var material=materials.saveAndFlush(com.studywebsite.model.Resource.builder().author(admin).title("Pending material").description("Full material details")
                .originalFilename("review.pdf").path(file.toString()).type(ResourceType.PDF).moderationStatus(ModerationStatus.PENDING).build());
        when(materialStorage.load(file.toString())).thenReturn(new FileSystemResource(file));
        mvc.perform(get("/api/admin/previews/LEARNING_MATERIAL/"+material.getId()).header("Authorization",authorization)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Full material details"));
        mvc.perform(get("/api/admin/previews/material-files/"+material.getId()).header("Authorization",authorization))
                .andExpect(status().isOk()).andExpect(content().string("material"));
        mvc.perform(get("/api/learning-materials/"+material.getId()+"/content").header("Authorization",authorization)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/previews/FORUM/9999999").header("Authorization",authorization)).andExpect(status().isNotFound());
    }
    @Test void revokedAdministratorCannotReuseAnOldTokenForPreview() throws Exception {
        User admin=user(true);String authorization=bearer(admin);
        roles.deleteById(new UserRoleId(admin.getId(),"ADMIN"));roles.flush();admin.getUserRoles().removeIf(r -> r.getRole().equals("ADMIN"));
        mvc.perform(get("/api/admin/previews/FORUM/1").header("Authorization",authorization)).andExpect(status().isForbidden());
    }
}
