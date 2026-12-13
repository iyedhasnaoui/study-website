package com.studywebsite.security;

import com.studywebsite.model.*;
import com.studywebsite.repository.*;
import com.studywebsite.service.*;
import com.studywebsite.service.auth.AuthTokenService;
import com.studywebsite.service.media.UploadQuotaService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:remainingsecurity;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "app.upload.user-quota-bytes=10000", "app.upload.global-quota-bytes=20000"})
@AutoConfigureMockMvc
@Transactional
class RemainingSecurityIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ForumReplyRepository replies;
    @Autowired RoadmapRepository roadmaps;
    @Autowired RoadmapNodeRepository nodes;
    @Autowired ResourceRepository materials;
    @Autowired AuthSessionRepository sessions;
    @Autowired AuthTokenService tokens;
    @Autowired RoadmapNodeService nodeService;
    @Autowired UploadQuotaService quotas;
    @Autowired EntityManager entityManager;

    @ParameterizedTest @EnumSource(value = ModerationStatus.class, names = {"PENDING", "REJECTED", "NEEDS_FIXING"})
    void hiddenPostRepliesCannotBeReadCreatedOrChanged(ModerationStatus moderation) throws Exception {
        User author = user();
        ForumPost post = posts.saveAndFlush(ForumPost.builder().author(author).title("Hidden").moderationStatus(moderation).build());
        ForumReply reply = replies.saveAndFlush(ForumReply.builder().author(author).post(post).content("Private comment").build());
        String url = "/api/forum/posts/" + post.getId() + "/replies";
        String bearer = bearer(author);
        mvc.perform(get(url)).andExpect(status().isNotFound());
        mvc.perform(get(url + "/" + reply.getId())).andExpect(status().isNotFound());
        mvc.perform(post(url).header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"A new comment\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(put(url + "/" + reply.getId()).header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Changed comment\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete(url + "/" + reply.getId()).header("Authorization", bearer)).andExpect(status().isNotFound());
        assertThat(replies.count()).isEqualTo(1);
    }

    @Test void approvedPostStillAllowsImmediateReplies() throws Exception {
        User author = user();
        ForumPost post = posts.saveAndFlush(ForumPost.builder().author(author).title("Published").moderationStatus(ModerationStatus.APPROVED).build());
        mvc.perform(post("/api/forum/posts/" + post.getId() + "/replies").header("Authorization", bearer(author))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"A useful comment\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/forum/posts/" + post.getId() + "/replies"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test void everyNodeMutationReturnsRoadmapToReview() throws Exception {
        User author = user();
        String auth = bearer(author);
        Roadmap roadmap = roadmaps.saveAndFlush(Roadmap.builder().author(author).title("Plan").moderationStatus(ModerationStatus.APPROVED).build());
        String url = "/api/roadmaps/" + roadmap.getId() + "/nodes";
        mvc.perform(post(url).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"First step\"}"))
                .andExpect(status().isCreated());
        assertThat(roadmap.getModerationStatus()).isEqualTo(ModerationStatus.PENDING);
        RoadmapNode node = nodes.findByRoadmap_Id(roadmap.getId()).get(0);
        roadmap.setModerationStatus(ModerationStatus.APPROVED);
        roadmap.setModerationNote("Old review");
        roadmaps.saveAndFlush(roadmap);
        mvc.perform(put(url + "/" + node.getId()).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Updated\"}"))
                .andExpect(status().isOk());
        assertThat(roadmap.getModerationStatus()).isEqualTo(ModerationStatus.PENDING);
        assertThat(roadmap.getModerationNote()).isNull();
        roadmap.setModerationStatus(ModerationStatus.APPROVED);
        roadmaps.saveAndFlush(roadmap);
        mvc.perform(delete(url + "/" + node.getId()).header("Authorization", auth)).andExpect(status().isNoContent());
        assertThat(roadmap.getModerationStatus()).isEqualTo(ModerationStatus.PENDING);
        mvc.perform(get(url)).andExpect(status().isNotFound());
    }

    @Test void cyclesAreRejected() {
        User author = user();
        Roadmap roadmap = roadmaps.saveAndFlush(Roadmap.builder().author(author).title("Plan").build());
        RoadmapNode root = new RoadmapNode(); root.setRoadmap(roadmap); root.setTitle("Root");
        root = nodeService.create(root);
        root.setParentStep(root);
        RoadmapNode cyclic = root;
        assertThatThrownBy(() -> nodeService.create(cyclic)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void excessiveDepthIsRejected() {
        User author = user();
        Roadmap roadmap = roadmaps.saveAndFlush(Roadmap.builder().author(author).title("Plan").build());
        RoadmapNode parent = null;
        for (int i = 0; i < 32; i++) {
            RoadmapNode n = new RoadmapNode(); n.setRoadmap(roadmap); n.setTitle("Step " + i); n.setParentStep(parent);
            parent = nodes.save(n);
        }
        nodes.flush();
        RoadmapNode tooDeep = new RoadmapNode(); tooDeep.setRoadmap(roadmap); tooDeep.setParentStep(parent); tooDeep.setTitle("Too deep");
        assertThatThrownBy(() -> nodeService.create(tooDeep)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void pageBoundsAndSearchAreAppliedInDatabase() throws Exception {
        User author = user();
        for (int i = 0; i < 7; i++) posts.save(ForumPost.builder().author(author).title("Searchable " + i).content("Description").moderationStatus(ModerationStatus.APPROVED).build());
        posts.saveAndFlush(ForumPost.builder().author(author).title("Secret").moderationStatus(ModerationStatus.PENDING).build());
        mvc.perform(get("/api/forum/posts").param("size", "2")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/forum/posts").param("page", "3").param("size", "2")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/forum/posts").param("size", "50000")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/zitouna/feed").param("q", "Searchable").param("size", "2")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test void expiredSessionsArePurgedAndActiveSessionsAreCapped() {
        User author = user();
        sessions.saveAndFlush(AuthSession.builder().user(author).tokenHash("expired").expiresAt(Instant.now().minusSeconds(1)).build());
        tokens.removeExpiredSessions();
        assertThat(sessions.findByTokenHash("expired")).isEmpty();
        for (int i = 0; i < 12; i++) tokens.issueAuthentication(author);
        assertThat(sessions.findByUser_IdOrderByExpiresAtAscIdAsc(author.getId())).hasSize(10);
    }

    @Test void quotasIncludeExistingFilesAndReservations() {
        User author = user();
        materials.saveAndFlush(Resource.builder().author(author).sizeBytes(8000L).title("Existing").build());
        assertThatThrownBy(() -> quotas.reserve(author.getId(), 2001L)).isInstanceOf(RuntimeException.class).hasMessageContaining("quota");
    }

    @Test void pendingReservationsCountAgainstQuota() {
        User author = user();
        quotas.reserve(author.getId(), 6000);
        assertThatThrownBy(() -> quotas.reserve(author.getId(), 4001)).isInstanceOf(RuntimeException.class).hasMessageContaining("quota");
    }

    @Test void globalQuotaIncludesOtherAccounts() {
        User first = user(); User second = user(); User third = user();
        materials.save(Resource.builder().author(first).sizeBytes(7000L).title("First").build());
        materials.saveAndFlush(Resource.builder().author(second).sizeBytes(9000L).title("Second").build());
        assertThatThrownBy(() -> quotas.reserve(third.getId(), 5000)).isInstanceOf(RuntimeException.class).hasMessageContaining("quota");
    }

    @Autowired ZitounaService zitouna;

    @Test void materialFileIsRemovedOnTransactionRollback() throws Exception {
        User author = user();
        byte[] pdf;
        try (var document = new org.apache.pdfbox.pdmodel.PDDocument(); var bytes = new java.io.ByteArrayOutputStream()) {
            document.addPage(new org.apache.pdfbox.pdmodel.PDPage(new org.apache.pdfbox.pdmodel.common.PDRectangle(72, 72)));
            document.save(bytes);
            pdf = bytes.toByteArray();
        }
        var request = new com.studywebsite.dto.zitouna.ZitounaDtos.LearningMaterialRequest("Document", null, ResourceType.PDF, null, null, null, null, null);
        var result = zitouna.submitMaterial(request, new org.springframework.mock.web.MockMultipartFile("file", "lesson.pdf", "application/pdf", pdf), author.getId());
        java.nio.file.Path file = java.nio.file.Path.of(materials.findById(result.id()).orElseThrow().getPath());
        assertThat(java.nio.file.Files.exists(file)).isTrue();
        org.springframework.test.context.transaction.TestTransaction.flagForRollback();
        org.springframework.test.context.transaction.TestTransaction.end();
        assertThat(java.nio.file.Files.exists(file)).isFalse();
    }

    @Test void publicTagFiltersDoNotRevealProposalsOrDecisionReasons() throws Exception {
        mvc.perform(get("/api/tags").param("status", "PROPOSED")).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/tags").param("status", "REJECTED")).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/tags")).andExpect(status().isOk()).andExpect(jsonPath("$[0].decisionReason").doesNotExist());
    }

    private User user() {
        User user = new User();
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        user.setUsername(name); user.setEmail(name + "@example.com"); user.setPasswordHash("unused");
        return users.saveAndFlush(user);
    }
    private String bearer(User user) { return "Bearer " + tokens.issueAuthentication(user).value(); }
}
