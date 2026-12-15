package com.studywebsite.zitouna;

import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;
import com.studywebsite.model.TagTypeDefinition;
import com.studywebsite.model.User;
import com.studywebsite.model.ZitounaTag;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.TagTypeDefinitionRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Editing approved content keeps the approved version public until an administrator approves the edit.
 * Not @Transactional: every request commits on its own, as in production.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:pendingrevisiondb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class PendingRevisionIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ResourceRepository materials;
    @Autowired ZitounaTagRepository tags;
    @Autowired TagTypeDefinitionRepository types;
    @MockitoBean JwtDecoder decoder;

    @Test
    void forumTagEditWaitsForApproval() throws Exception {
        User owner = user();
        ZitounaTag institution = institution();
        ZitounaTag topic = topic();
        ForumPost post = posts.saveAndFlush(ForumPost.builder().author(owner).title("Published post")
                .content("Published content").moderationStatus(ModerationStatus.APPROVED)
                .tags(new HashSet<>(Set.of(institution))).build());
        RequestPostProcessor author = TestAuth.contributor(owner.getId());

        mvc.perform(put("/api/forum/posts/{id}", post.getId()).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Published post","content":"Published content",
                                 "tagSelection":{"institutionIds":[%d],"topicIds":[%d]}}
                                """.formatted(institution.getId(), topic.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationStatus").value("PENDING"))
                .andExpect(jsonPath("$.tags.length()").value(2));

        mvc.perform(get("/api/forum/posts/{id}", post.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.tags").value(org.hamcrest.Matchers.contains(institution.getName())));

        JsonNode item = queueItem("FORUM", post.getId());
        assertThat(item.get("details").get("tags")).hasSize(2);
        assertThat(item.get("details").get("publishedTags")).hasSize(1);
        approve("FORUM", post.getId(), item.get("details").get("version").asLong());

        mvc.perform(get("/api/forum/posts/{id}", post.getId()))
                .andExpect(jsonPath("$.tags.length()").value(2))
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"));
    }

    @Test
    void materialOwnerEditWaitsForApproval() throws Exception {
        User owner = user();
        ZitounaTag institution = institution();
        Resource material = materials.saveAndFlush(Resource.builder().author(owner).title("Published notes")
                .description("Old description").type(ResourceType.PDF).moderationStatus(ModerationStatus.APPROVED)
                .gradeNote("1.7").methodUsed("Old method")
                .tags(new HashSet<>(Set.of(institution))).build());
        String edit = """
                {"title":"Edited notes","description":"New description","type":"PDF","gradeNote":"1.3",
                 "tags":{"institutionIds":[%d]}}
                """.formatted(institution.getId());

        mvc.perform(put("/api/learning-materials/{id}", material.getId()).with(TestAuth.contributor(user().getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(edit))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/learning-materials/{id}", material.getId()).with(TestAuth.contributor(owner.getId()))
                        .contentType(MediaType.APPLICATION_JSON).content(edit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Edited notes"))
                .andExpect(jsonPath("$.moderationStatus").value("PENDING"))
                .andExpect(jsonPath("$.pendingRevision").value(true));

        mvc.perform(get("/api/learning-materials/{id}", material.getId()))
                .andExpect(jsonPath("$.title").value("Published notes"))
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.pendingRevision").value(false));
        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(TestAuth.contributor(owner.getId())))
                .andExpect(jsonPath("$.title").value("Edited notes"));

        JsonNode item = queueItem("LEARNING_MATERIAL", material.getId());
        assertThat(item.get("title").asText()).isEqualTo("Edited notes");
        assertThat(item.get("details").get("publishedTitle").asText()).isEqualTo("Published notes");
        // Published and pending values side by side, for the review page to compare.
        assertThat(item.get("details").get("publishedGrade").asText()).isEqualTo("1.7");
        assertThat(item.get("details").get("grade").asText()).isEqualTo("1.3");
        assertThat(item.get("details").get("publishedMethod").asText()).isEqualTo("Old method");
        assertThat(item.get("details").get("method").asText()).isEmpty();
        assertThat(item.get("details").get("publishedSolutionApproach").asText()).isEmpty();
        assertThat(item.get("details").get("publishedRoadmap").asText()).isEmpty();
        approve("LEARNING_MATERIAL", material.getId(), 0);

        mvc.perform(get("/api/learning-materials/{id}", material.getId()))
                .andExpect(jsonPath("$.title").value("Edited notes"))
                .andExpect(jsonPath("$.description").value("New description"));
    }

    @Test
    void roadmapEditKeepsTheApprovedRoadmapPublic() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = createRoadmap(author);

        long rootId = graph(roadmapId, author).get("nodes").get(0).get("id").asLong();
        JsonNode first = saveGraph(author, roadmapId, """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Root","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"ref":"a","title":"Step A","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":200},
                  {"ref":"b","title":"Step B","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"b"}]}
                """.formatted(rootId));
        approve("ROADMAP", roadmapId, queueItem("ROADMAP", roadmapId).get("details").get("version").asLong());
        long stepA = nodeId(first, "Step A");
        long stepB = nodeId(first, "Step B");

        // The author renames a step and adds one; then edits the description.
        JsonNode revision = saveGraph(author, roadmapId, """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Root","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"id":%d,"ref":"a","title":"Step A renamed","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":200},
                  {"id":%d,"ref":"b","title":"Step B","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400},
                  {"ref":"c","title":"Step C","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":600}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"b"},{"sourceRef":"b","targetRef":"c"}]}
                """.formatted(rootId, stepA, stepB));
        assertThat(revision.get("pendingRevision").asBoolean()).isTrue();
        assertThat(revision.get("moderationStatus").asText()).isEqualTo("PENDING");
        assertThat(revision.get("nodes")).hasSize(4);
        assertThat(nodeId(revision, "Step C")).isNegative();

        mvc.perform(put("/api/roadmaps/{id}", roadmapId).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"new description\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("new description"));

        // Readers still see the approved roadmap.
        JsonNode published = graph(roadmapId, null);
        assertThat(published.get("moderationStatus").asText()).isEqualTo("APPROVED");
        assertThat(published.get("pendingRevision").asBoolean()).isFalse();
        assertThat(published.get("nodes")).hasSize(3);
        assertThat(published.get("description").asText()).isEqualTo("review me");
        mvc.perform(post("/api/roadmaps/{id}/nodes", roadmapId).with(author)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Sneaky\"}"))
                .andExpect(status().isConflict());

        JsonNode item = queueItem("ROADMAP", roadmapId);
        assertThat(item.get("details").get("reviewKind").asText()).isEqualTo("Edited roadmap awaiting approval");
        assertThat(item.get("details").get("description").asText()).isEqualTo("new description");
        approve("ROADMAP", roadmapId, item.get("details").get("version").asLong());

        JsonNode approved = graph(roadmapId, null);
        assertThat(approved.get("nodes")).hasSize(4);
        assertThat(approved.get("description").asText()).isEqualTo("new description");
        assertThat(nodeId(approved, "Step A renamed")).isEqualTo(stepA);
        assertThat(nodeId(approved, "Step C")).isPositive();
        assertThat(graph(roadmapId, author).get("pendingRevision").asBoolean()).isFalse();
    }

    @Test
    void roadmapRevisionReviewListsTheGraphChanges() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = createRoadmap(author);
        long rootId = graph(roadmapId, author).get("nodes").get(0).get("id").asLong();
        JsonNode first = saveGraph(author, roadmapId, """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Root","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"ref":"a","title":"Step A","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":200},
                  {"ref":"b","title":"Step B","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"b"}]}
                """.formatted(rootId));
        approve("ROADMAP", roadmapId, queueItem("ROADMAP", roadmapId).get("details").get("version").asLong());
        long stepA = nodeId(first, "Step A");
        long stepB = nodeId(first, "Step B");

        // A details-only edit: a revision, but the graph is unchanged.
        mvc.perform(put("/api/roadmaps/{id}", roadmapId).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"only the text\"}"))
                .andExpect(status().isOk());
        JsonNode unchanged = queueItem("ROADMAP", roadmapId).get("details").get("graphDiff");
        for (String list : List.of("addedNodes", "removedNodes", "changedNodes", "addedEdges", "removedEdges")) {
            assertThat(unchanged.get(list)).as(list).isEmpty();
        }

        // Step A is renamed, gets a subtitle and becomes optional; Step B is removed; Step C is added under A.
        JsonNode revision = saveGraph(author, roadmapId, """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Root","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"id":%d,"ref":"a","title":"Step A renamed","description":"why","nodeType":"OPTIONAL","gate":false,"positionX":0,"positionY":200},
                  {"ref":"c","title":"Step C","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"c"}]}
                """.formatted(rootId, stepA));
        long stepC = nodeId(revision, "Step C");

        JsonNode diff = queueItem("ROADMAP", roadmapId).get("details").get("graphDiff");
        assertThat(diff.get("addedNodes")).hasSize(1);
        assertThat(diff.get("addedNodes").get(0).get("id").asLong()).isEqualTo(stepC).isNegative();
        assertThat(diff.get("addedNodes").get(0).get("title").asText()).isEqualTo("Step C");
        assertThat(diff.get("removedNodes")).hasSize(1);
        assertThat(diff.get("removedNodes").get(0).get("id").asLong()).isEqualTo(stepB);
        assertThat(diff.get("removedNodes").get(0).get("title").asText()).isEqualTo("Step B");

        assertThat(diff.get("changedNodes")).hasSize(1);
        JsonNode changedA = diff.get("changedNodes").get(0);
        assertThat(changedA.get("id").asLong()).isEqualTo(stepA);
        List<String> fields = new ArrayList<>();
        changedA.get("changes").forEach(change -> fields.add(change.get("field").asText()));
        assertThat(fields).containsExactly("title", "subtitle", "type");
        assertThat(changedA.get("changes").get(0).get("before").asText()).isEqualTo("Step A");
        assertThat(changedA.get("changes").get(0).get("after").asText()).isEqualTo("Step A renamed");
        assertThat(changedA.get("changes").get(1).get("before").isNull()).isTrue();
        assertThat(changedA.get("changes").get(2).get("after").asText()).isEqualTo("OPTIONAL");

        assertThat(diff.get("addedEdges")).hasSize(1);
        assertThat(diff.get("addedEdges").get(0).get("sourceTitle").asText()).isEqualTo("Step A renamed");
        assertThat(diff.get("addedEdges").get(0).get("targetTitle").asText()).isEqualTo("Step C");
        assertThat(diff.get("removedEdges")).hasSize(1);
        assertThat(diff.get("removedEdges").get(0).get("sourceTitle").asText()).isEqualTo("Step A");
        assertThat(diff.get("removedEdges").get(0).get("targetTitle").asText()).isEqualTo("Step B");

        // Readers still get the published graph, and approval leaves no diff behind.
        assertThat(graph(roadmapId, null).get("nodes")).hasSize(3);
        approve("ROADMAP", roadmapId, queueItem("ROADMAP", roadmapId).get("details").get("version").asLong());
        assertThat(nodeId(graph(roadmapId, null), "Step A renamed")).isEqualTo(stepA);
    }

    @Test
    void rejectedEditsAreDiscarded() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        Resource material = materials.saveAndFlush(Resource.builder().author(owner).title("Kept notes")
                .type(ResourceType.PDF).moderationStatus(ModerationStatus.APPROVED)
                .tags(new HashSet<>(Set.of(institution()))).build());
        mvc.perform(put("/api/learning-materials/{id}", material.getId()).with(author)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Rejected notes\",\"type\":\"PDF\",\"tags\":{\"institutionIds\":["
                                + institution().getId() + "]}}"))
                .andExpect(status().isOk());
        decide("LEARNING_MATERIAL", material.getId(), 0, "reject");
        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(author))
                .andExpect(jsonPath("$.title").value("Kept notes"))
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.pendingRevision").value(false))
                .andExpect(jsonPath("$.editRejectionNote").value("Not this time"))
                .andExpect(jsonPath("$.editRejectedAt").isNotEmpty());
        mvc.perform(get("/api/learning-materials/{id}", material.getId()))
                .andExpect(jsonPath("$.editRejectedAt").value(org.hamcrest.Matchers.nullValue()));

        long roadmapId = createRoadmap(author);
        approve("ROADMAP", roadmapId, queueItem("ROADMAP", roadmapId).get("details").get("version").asLong());
        String publishedDate = graph(roadmapId, null).get("updatedAt").asText();
        mvc.perform(put("/api/roadmaps/{id}", roadmapId).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"rejected description\"}"))
                .andExpect(status().isOk());
        decide("ROADMAP", roadmapId, queueItem("ROADMAP", roadmapId).get("details").get("version").asLong(), "reject");
        JsonNode mine = graph(roadmapId, author);
        assertThat(mine.get("pendingRevision").asBoolean()).isFalse();
        assertThat(mine.get("moderationStatus").asText()).isEqualTo("APPROVED");
        assertThat(mine.get("description").asText()).isEqualTo("review me");
        assertThat(mine.get("editRejectionNote").asText()).isEqualTo("Not this time");
        // Neither the edit nor its rejection moves the date readers see.
        assertThat(graph(roadmapId, null).get("updatedAt").asText()).isEqualTo(publishedDate);
        assertThat(graph(roadmapId, null).get("editRejectedAt").isNull()).isTrue();
    }

    @Test
    void onlyAnIndependentAdminCanDecideAndOnlyTheSubmitterCanWithdraw() throws Exception {
        User owner = user();
        User reviewer = user();
        var post = posts.saveAndFlush(ForumPost.builder().author(owner).title("Review post")
                .content("Pending").moderationStatus(ModerationStatus.PENDING).build());
        var material = materials.saveAndFlush(Resource.builder().author(owner).title("Review notes")
                .type(ResourceType.PDF).moderationStatus(ModerationStatus.PENDING).build());
        long roadmap = createRoadmap(TestAuth.admin(owner.getId()));
        for (var entry : java.util.Map.of("FORUM", post.getId(), "ROADMAP", roadmap,
                "LEARNING_MATERIAL", material.getId()).entrySet()) {
            String area = entry.getKey();
            long id = entry.getValue();
            String url = "/api/admin/moderation/" + area + "/" + id + "/";
            var item = queueItem(area, id);
            String body = "{\"version\":" + item.path("details").path("version").asLong(0L) + "}";
            for (String decision : List.of("approve", "reject", "needs-fixing")) {
                mvc.perform(post(url + decision).with(TestAuth.admin(owner.getId()))
                                .contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isForbidden());
            }
            mvc.perform(post(url + "withdraw").with(TestAuth.admin(reviewer.getId()))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
            mvc.perform(post(url + "withdraw").with(TestAuth.admin(owner.getId()))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isNoContent());
            mvc.perform(get("/api/admin/moderation").param("areas", area).param("itemId", String.valueOf(id))
                            .with(TestAuth.admin(owner.getId())))
                    .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
            mvc.perform(post(url + "approve").with(TestAuth.admin(reviewer.getId()))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict());
        }
        assertThat(materials.findById(material.getId()).orElseThrow().getModerationStatus())
                .isEqualTo(ModerationStatus.WITHDRAWN);
        assertThat(posts.findById(post.getId()).orElseThrow().getModerationStatus())
                .isEqualTo(ModerationStatus.WITHDRAWN);
    }

    @Test
    void withdrawingAnAdminRevisionLeavesPublishedMaterialIntact() throws Exception {
        User owner = user();
        User editor = user();
        var tag = institution();
        var material = materials.saveAndFlush(Resource.builder().author(owner).title("Original")
                .type(ResourceType.PDF).moderationStatus(ModerationStatus.APPROVED)
                .tags(new HashSet<>(Set.of(tag))).build());
        mvc.perform(put("/api/learning-materials/{id}", material.getId()).with(TestAuth.admin(editor.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"title":"Pending edit","type":"PDF","tags":{"institutionIds":[%d]}}
                            """.formatted(tag.getId())))
                .andExpect(status().isOk());
        String url = "/api/admin/moderation/LEARNING_MATERIAL/" + material.getId() + "/";
        assertThat(queueItem("LEARNING_MATERIAL", material.getId()).path("details")
                .path("revisionSubmittedById").asLong()).isEqualTo(editor.getId());
        for (var actor : List.of(owner, editor)) {
            mvc.perform(post(url + "approve").with(TestAuth.admin(actor.getId())))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(url + "withdraw").with(TestAuth.admin(editor.getId())))
                .andExpect(status().isNoContent());
        var stored = materials.findById(material.getId()).orElseThrow();
        assertThat(stored.getTitle()).isEqualTo("Original");
        assertThat(stored.getModerationStatus()).isEqualTo(ModerationStatus.APPROVED);
        assertThat(stored.getRevisionStatus()).isNull();
        assertThat(stored.getRevisionSubmittedById()).isNull();
        assertThat(stored.getPendingTitle()).isNull();
        assertThat(stored.getEditRejectedAt()).isNull();
    }

    private void decide(String area, long id, long version, String decision) throws Exception {
        mvc.perform(post("/api/admin/moderation/{area}/{id}/{decision}", area, id, decision)
                        .with(TestAuth.admin(user().getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + version + ",\"note\":\"Not this time\"}"))
                .andExpect(status().isNoContent());
    }

    private void approve(String area, long id, long version) throws Exception {
        mvc.perform(post("/api/admin/moderation/{area}/{id}/approve", area, id).with(TestAuth.admin(user().getId()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + "}"))
                .andExpect(status().isNoContent());
    }

    private JsonNode queueItem(String area, long id) throws Exception {
        String body = mvc.perform(get("/api/admin/moderation").with(TestAuth.admin(user().getId())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (JsonNode item : json.readTree(body)) {
            if (area.equals(item.get("area").asText()) && item.get("id").asLong() == id) return item;
        }
        throw new AssertionError(area + " " + id + " is not in the moderation queue");
    }

    private JsonNode graph(long roadmapId, RequestPostProcessor viewer) throws Exception {
        var request = get("/api/roadmaps/{id}/graph", roadmapId);
        if (viewer != null) request.with(viewer);
        return json.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private JsonNode saveGraph(RequestPostProcessor author, long roadmapId, String payload) throws Exception {
        return json.readTree(mvc.perform(put("/api/roadmaps/{id}/graph", roadmapId).with(author)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private long nodeId(JsonNode graph, String title) {
        List<Long> ids = new ArrayList<>();
        graph.get("nodes").forEach(node -> {
            if (title.equals(node.get("title").asText())) ids.add(node.get("id").asLong());
        });
        assertThat(ids).hasSize(1);
        return ids.get(0);
    }

    private long createRoadmap(RequestPostProcessor author) throws Exception {
        String body = mvc.perform(post("/api/roadmaps").with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Revised %s","description":"review me","tagSelection":{"institutionIds":[%d]}}
                                """.formatted(UUID.randomUUID(), institution().getId())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private ZitounaTag institution() {
        return tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow();
    }

    private ZitounaTag topic() {
        String name = "revision-topic-" + UUID.randomUUID().toString().substring(0, 8);
        TagTypeDefinition type = types.saveAndFlush(TagTypeDefinition.builder().name(name).field(TagField.TOPIC)
                .active(true).minimumInstitutions(0).minimumPrograms(0).build());
        return tags.saveAndFlush(ZitounaTag.builder().name(name).normalizedName(name)
                .type(type).status(TagStatus.APPROVED).build());
    }

    private User user() {
        String name = "revision." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
