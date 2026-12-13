package com.studywebsite.zitouna;

import com.studywebsite.model.*;
import com.studywebsite.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real role conversion/provisioning and method authorization; only JWT signature decoding is mocked. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ForumApprovalIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ForumReplyRepository replies;
    @Autowired ZitounaTagRepository tags;
    @Autowired TagTypeDefinitionRepository tagTypes;
    @Autowired ForumAttachmentRepository attachments;
    @MockitoBean JwtDecoder decoder;
    private User owner;
    private ForumPost approved;

    @BeforeEach void seed() {
        owner = account("contributor", "CONTRIBUTOR");
        account("other", "CONTRIBUTOR");
        account("viewer", "VIEWER");
        account("admin", "ADMIN");
        approved = posts.saveAndFlush(ForumPost.builder().author(owner).title("Published title")
                .content("Published content").moderationStatus(ModerationStatus.APPROVED)
                .tags(new java.util.HashSet<>(Set.of(
                        tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow())))
                .build());
    }

    private User account(String name, String role) {
        User user = users.saveAndFlush(User.builder().username("approval-" + name).email(name + "@approval.example.test")
                .keycloakId("approval-" + name).passwordHash("external").build());
        when(decoder.decode(name)).thenReturn(Jwt.withTokenValue(name).header("alg", "RS256")
                .subject(user.getKeycloakId()).claim("email", user.getEmail())
                .claim("preferred_username", user.getUsername())
                .claim("realm_access", Map.of("roles", List.of(role))).build());
        return user;
    }

    private RequestPostProcessor as(String token) {
        return request -> { request.addHeader("Authorization", "Bearer " + token); return request; };
    }

    private void edit(String token, String content) throws Exception {
        mvc.perform(put("/api/forum/posts/{id}", approved.getId()).with(as(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Edited title\",\"content\":\"" + content + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").value(content))
                .andExpect(jsonPath("$.moderationStatus").value("PENDING"));
        posts.flush();
    }

    private void decision(String token, String decision, long version, int expected) throws Exception {
        mvc.perform(post("/api/admin/moderation/FORUM/{id}/{decision}", approved.getId(), decision)
                .with(as(token)).contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + ",\"note\":\"Local review\"}"))
                .andExpect(status().is(expected));
        posts.flush();
    }

    private void publicContent(String content) throws Exception {
        mvc.perform(get("/api/forum/posts/{id}", approved.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value(content));
        mvc.perform(get("/api/forum/posts")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value(content))
                .andExpect(jsonPath("$[0].pendingContent").doesNotExist());
    }

    @ParameterizedTest
    @EnumSource(value = ModerationStatus.class, names = {"PENDING", "REJECTED", "NEEDS_FIXING"})
    void unpublishedPostHidesRepliesAndRejectsWrites(ModerationStatus status) throws Exception {
        Long id = approved.getId();
        ForumReply reply = replies.saveAndFlush(ForumReply.builder()
                .post(approved).author(owner).content("Existing reply").build());
        approved.setModerationStatus(status);
        posts.saveAndFlush(approved);

        mvc.perform(get("/api/forum/posts/{id}", id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/forum/posts/{id}", id).with(as("contributor")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.moderationStatus").value(status.name()));
        mvc.perform(get("/api/forum/posts/{id}/replies", id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/forum/posts/{id}/replies/{replyId}", id, reply.getId()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/forum/posts/{id}/replies", id).with(as("contributor"))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"content":"Reply after rejection"}
                        """)).andExpect(status().isNotFound());
        mvc.perform(multipart("/api/forum/posts/{id}/replies", id).with(as("other"))
                .file(new org.springframework.mock.web.MockMultipartFile(
                        "payload", "", "application/json", "{\"content\":\"Multipart reply\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8))))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/forum/posts/{id}/replies/{replyId}", id, reply.getId())
                .with(as("contributor")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Changed existing reply\"}"))
                .andExpect(status().isNotFound());
        assertThat(replies.findByPost_Id(id)).extracting(ForumReply::getId).containsExactly(reply.getId());
        assertThat(replies.findById(reply.getId()).orElseThrow().getContent()).isEqualTo("Existing reply");
        mvc.perform(delete("/api/forum/posts/{id}/replies/{replyId}", id, reply.getId()).with(as("admin")))
                .andExpect(status().isNoContent());
        assertThat(replies.existsById(reply.getId())).isFalse();
    }

    @Test void legacyPublishedPostStillAllowsReadingAndWritingReplies() throws Exception {
        approved.setModerationStatus(null);
        posts.saveAndFlush(approved);
        Long id = approved.getId();
        mvc.perform(post("/api/forum/posts/{id}/replies", id).with(as("contributor"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Legacy post reply\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/forum/posts/{id}/replies", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].content").value("Legacy post reply"));
    }

    @Test void anonymousWritesAndModerationAreRejected() throws Exception {
        mvc.perform(post("/api/forum/posts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Local post\",\"content\":\"Local content\"}")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/forum/posts/{id}", approved.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Bypass\"}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/forum/posts/{id}", approved.getId())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/moderation")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/moderation/FORUM/{id}/approve", approved.getId())).andExpect(status().isUnauthorized());
    }

    @Test void viewerCannotCreateEditOthersOrDeleteEvenWithForgedOwnershipHeader() throws Exception {
        mvc.perform(post("/api/forum/posts").with(as("viewer")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Local post\",\"content\":\"Local content\"}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/forum/posts/{id}", approved.getId()).with(as("viewer"))
                .header("X-User-Id", owner.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Bypass\"}")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/forum/posts/{id}", approved.getId()).with(as("viewer"))).andExpect(status().isForbidden());
        publicContent("Published content");
    }

    @Test void viewerCanSubmitAnEditToTheirOwnApprovedPost() throws Exception {
        approved.setAuthor(users.findByKeycloakId("approval-viewer").orElseThrow());
        posts.saveAndFlush(approved);
        edit("viewer", "Viewer proposed content");
        publicContent("Published content");
        mvc.perform(delete("/api/forum/posts/{id}", approved.getId()).with(as("viewer")))
                .andExpect(status().isForbidden());
    }

    @Test void contributorCanCreateButNewContentIsNotPublic() throws Exception {
        long institution = tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow().getId();
        mvc.perform(post("/api/forum/posts").with(as("contributor")).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title":"Local new post","content":"Submitted content","moderationStatus":"APPROVED",
                         "tagSelection":{"institutionIds":[%d]}}
                        """.formatted(institution)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.moderationStatus").value("PENDING"));
        ForumPost pending = posts.findAll().stream().filter(p -> p.getTitle().equals("Local new post")).findFirst().orElseThrow();
        mvc.perform(get("/api/forum/posts/{id}", pending.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/forum/posts")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void contributorCannotChangeOthersPostsOrApproveEdits() throws Exception {
        mvc.perform(put("/api/forum/posts/{id}", approved.getId()).with(as("other"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Other content\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/forum/posts/{id}", approved.getId()).with(as("other"))).andExpect(status().isForbidden());
        decision("contributor", "approve", approved.getVersion(), 403);
        mvc.perform(get("/api/admin/moderation").with(as("contributor"))).andExpect(status().isForbidden());
    }

    @Test void contributorCanDeleteOwnPostAndItsReplies() throws Exception {
        replies.saveAndFlush(ForumReply.builder().post(approved).author(owner).content("Preserved until deletion").build());
        mvc.perform(delete("/api/forum/posts/{id}", approved.getId()).with(as("contributor"))).andExpect(status().isNoContent());
        posts.flush();
        assertThat(posts.existsById(approved.getId())).isFalse();
        assertThat(replies.findByPost_Id(approved.getId())).isEmpty();
    }

    @Test void adminCanEditAndDeleteAnotherUsersPost() throws Exception {
        account("reviewer", "ADMIN");
        edit("admin", "Admin proposed content");
        decision("admin", "approve", approved.getVersion(), 403);
        decision("reviewer", "approve", approved.getVersion(), 204);
        publicContent("Admin proposed content");
        mvc.perform(delete("/api/forum/posts/{id}", approved.getId()).with(as("admin"))).andExpect(status().isNoContent());
    }

    @Test void contributorEditStaysPrivateUntilAdminReviewsAndApprovesIt() throws Exception {
        TagTypeDefinition type = tagTypes.saveAndFlush(TagTypeDefinition.builder().name("Approval topic")
                .field(TagField.TOPIC).active(true).minimumInstitutions(0).minimumPrograms(0).build());
        ZitounaTag tag = tags.saveAndFlush(ZitounaTag.builder().name("Preserved tag").normalizedName("preserved-tag").type(type)
                .status(TagStatus.APPROVED).build());
        approved.setTags(new java.util.HashSet<>(Set.of(tag)));
        posts.saveAndFlush(approved);
        Long replyId = replies.saveAndFlush(ForumReply.builder().post(approved).author(owner).content("Existing reply").build()).getId();
        Long attachmentId = attachments.saveAndFlush(ForumAttachment.builder().post(approved).author(owner)
                .originalFilename("local.pdf").storedFilename("local-test-only.pdf").mimeType("application/pdf")
                .type(ForumAttachmentType.PDF).sizeBytes(10L).build()).getId();
        edit("contributor", "Private proposed content");
        publicContent("Published content");
        mvc.perform(get("/api/forum/posts/{id}", approved.getId()).with(as("other")))
                .andExpect(jsonPath("$.content").value("Published content"))
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"));
        mvc.perform(get("/api/forum/posts").with(as("other")))
                .andExpect(jsonPath("$[0].content").value("Published content"));
        mvc.perform(get("/api/forum/posts/{id}", approved.getId()).with(as("contributor")))
                .andExpect(jsonPath("$.content").value("Private proposed content"))
                .andExpect(jsonPath("$.moderationStatus").value("PENDING"));
        mvc.perform(get("/api/zitouna/feed")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + approved.getId() + ")].excerpt")
                        .value(org.hamcrest.Matchers.contains("Published content")));
        mvc.perform(get("/api/admin/moderation").with(as("admin"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Edited title"))
                .andExpect(jsonPath("$[0].details.content").value("Private proposed content"))
                .andExpect(jsonPath("$[0].details.publishedContent").value("Published content"));
        decision("admin", "approve", approved.getVersion(), 204);
        publicContent("Private proposed content");
        ForumPost saved = posts.findById(approved.getId()).orElseThrow();
        assertThat(saved.getAuthor().getId()).isEqualTo(owner.getId());
        assertThat(saved.getTags()).extracting(ZitounaTag::getId).containsExactly(tag.getId());
        assertThat(replies.findById(replyId)).isPresent();
        assertThat(attachments.findById(attachmentId)).isPresent();
        assertThat(saved.getPendingContent()).isNull();
        assertThat(saved.getRevisionStatus()).isNull();
    }

    @Test void rejectionAndNeedsFixingNeverPublishTheRevisionAndAllowResubmission() throws Exception {
        edit("contributor", "Rejected proposed content");
        decision("admin", "reject", approved.getVersion(), 204);
        publicContent("Published content");
        // The rejected edit is discarded, so its author sees the published post again.
        assertThat(approved.getRevisionStatus()).isNull();
        assertThat(approved.getPendingContent()).isNull();
        // The author is told about the rejection (with the note); the published post keeps its dates.
        mvc.perform(get("/api/forum/posts/{id}", approved.getId()).with(as("contributor")))
                .andExpect(jsonPath("$.content").value("Published content"))
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.editRejectionNote").value("Local review"))
                .andExpect(jsonPath("$.editRejectedAt").isNotEmpty())
                .andExpect(jsonPath("$.editedAt").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get("/api/forum/posts/{id}", approved.getId()))
                .andExpect(jsonPath("$.editRejectionNote").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.editedAt").value(org.hamcrest.Matchers.nullValue()));
        edit("contributor", "Needs fixing content");
        // A new edit replaces the note about the rejected one.
        mvc.perform(get("/api/forum/posts/{id}", approved.getId()).with(as("contributor")))
                .andExpect(jsonPath("$.editRejectedAt").value(org.hamcrest.Matchers.nullValue()));
        decision("admin", "needs-fixing", approved.getVersion(), 204);
        publicContent("Published content");
        assertThat(approved.getRevisionStatus()).isEqualTo(ModerationStatus.NEEDS_FIXING);
        edit("contributor", "Corrected content");
        decision("admin", "approve", approved.getVersion(), 204);
        publicContent("Corrected content");
    }

    @Test void staleOrMissingReviewVersionCannotApproveNewerEdits() throws Exception {
        edit("contributor", "First proposal");
        long reviewedVersion = approved.getVersion();
        edit("contributor", "Unreviewed newer proposal");
        decision("admin", "approve", reviewedVersion, 409);
        mvc.perform(post("/api/admin/moderation/FORUM/{id}/approve", approved.getId()).with(as("admin")))
                .andExpect(status().isConflict());
        publicContent("Published content");
    }

    @Test void partialResubmissionPreservesTheOtherProposedField() throws Exception {
        edit("contributor", "Proposed content");
        mvc.perform(put("/api/forum/posts/{id}", approved.getId()).with(as("contributor"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Revised proposal\"}"))
                .andExpect(status().isOk());
        posts.flush();
        assertThat(approved.getPendingTitle()).isEqualTo("Edited title");
        decision("admin", "approve", approved.getVersion(), 204);
        publicContent("Revised proposal");
    }

    @Test void onlyContentEditsSetEditedAtAndReadersSeeItOnceApproved() throws Exception {
        Long id = approved.getId();
        mvc.perform(put("/api/forum/posts/{id}", id).with(as("contributor")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Published title\",\"content\":\"Published content\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.editedAt").isEmpty());
        posts.flush();
        decision("admin", "approve", approved.getVersion(), 204);
        assertThat(approved.getEditedAt()).isNull();

        edit("contributor", "Proposed content");
        // The edit's date waits with the edit; the published post keeps no "edited" date until approval.
        var editedAt = approved.getPendingEditedAt();
        assertThat(editedAt).isNotNull();
        assertThat(approved.getEditedAt()).isNull();
        mvc.perform(get("/api/forum/posts/{id}", id).with(as("other"))).andExpect(jsonPath("$.editedAt").isEmpty());
        mvc.perform(get("/api/forum/posts/{id}", id).with(as("contributor"))).andExpect(jsonPath("$.editedAt").isNotEmpty());

        mvc.perform(put("/api/admin/moderation/FORUM/{id}", id).with(as("admin")).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title":"Admin queue title","content":"Admin queue content","tagSelection":{"institutionIds":[%d]}}
                        """.formatted(tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow().getId())))
                .andExpect(status().is2xxSuccessful());
        posts.flush();
        decision("admin", "approve", approved.getVersion(), 204);
        assertThat(approved.getEditedAt()).isEqualTo(editedAt);
        mvc.perform(get("/api/forum/posts/{id}", id)).andExpect(jsonPath("$.editedAt").isNotEmpty());
    }

    @Test void replyEditedAtIsSetOnlyWhenTheContentChanges() throws Exception {
        ForumReply reply = replies.saveAndFlush(ForumReply.builder()
                .post(approved).author(owner).content("Existing reply").build());
        for (String content : List.of("Existing reply", "Changed reply")) {
            mvc.perform(put("/api/forum/posts/{id}/replies/{replyId}", approved.getId(), reply.getId())
                    .with(as("contributor")).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"content\":\"" + content + "\"}")).andExpect(status().isOk());
            assertThat(reply.getEditedAt() != null).isEqualTo(content.equals("Changed reply"));
        }
    }

    @Test void editingAnUnpublishedPostStillRequiresApproval() throws Exception {
        approved.setModerationStatus(ModerationStatus.NEEDS_FIXING);
        posts.saveAndFlush(approved);
        mvc.perform(put("/api/forum/posts/{id}", approved.getId()).with(as("contributor"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Corrected first submission\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.moderationStatus").value("PENDING"));
        posts.flush();
        mvc.perform(get("/api/forum/posts/{id}", approved.getId())).andExpect(status().isNotFound());
        decision("admin", "needs-fixing", approved.getVersion(), 204);
        mvc.perform(get("/api/forum/posts/{id}", approved.getId())).andExpect(status().isNotFound());
        decision("admin", "reject", approved.getVersion(), 204);
        mvc.perform(get("/api/forum/posts/{id}", approved.getId())).andExpect(status().isNotFound());
        decision("admin", "approve", approved.getVersion(), 204);
        publicContent("Corrected first submission");
    }
}
