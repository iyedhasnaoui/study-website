package com.studywebsite.roadmap;

import com.studywebsite.model.FaqEntry;
import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;
import com.studywebsite.model.TagTypeDefinition;
import com.studywebsite.model.User;
import com.studywebsite.model.ZitounaTag;
import com.studywebsite.repository.FaqEntryRepository;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.RoadmapRepository;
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
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Links on roadmap steps (Step 14): inside links to site content, outside http(s) links.
 * Not @Transactional: every request commits on its own, as in production.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:roadmaplinksdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class RoadmapNodeLinkIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired FaqEntryRepository faqs;
    @Autowired RoadmapRepository roadmaps;
    @Autowired ZitounaTagRepository tags;
    @Autowired TagTypeDefinitionRepository types;
    @MockitoBean JwtDecoder decoder;

    @Test
    void linksAreSavedAndReadWithTheTargetsCurrentTitle() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = createRoadmap(author);
        long rootId = rootId(roadmapId, author);
        ForumPost post = publishedPost(owner, "Exam experience", institution());
        FaqEntry faq = faqs.saveAndFlush(FaqEntry.builder().question("When is the deadline?").answer("May").build());

        JsonNode saved = saveGraph(author, roadmapId, chain(rootId, """
                [{"targetType":"FORUM","targetId":%d},
                 {"targetType":"FAQ","targetId":%d},
                 {"url":"  https://example.com/syllabus  ","label":" Syllabus "},
                 {"targetType":"FORUM","targetId":%d}]
                """.formatted(post.getId(), faq.getId(), post.getId())));

        JsonNode links = node(saved, "Step A").get("links");
        assertThat(links).hasSize(3); // the duplicate forum link is dropped
        assertThat(links.get(0).get("targetType").asText()).isEqualTo("FORUM");
        assertThat(links.get(0).get("title").asText()).isEqualTo("Exam experience");
        assertThat(links.get(0).get("available").asBoolean()).isTrue();
        assertThat(links.get(1).get("title").asText()).isEqualTo("When is the deadline?");
        assertThat(links.get(2).get("url").asText()).isEqualTo("https://example.com/syllabus");
        assertThat(links.get(2).get("label").asText()).isEqualTo("Syllabus");
        assertThat(node(saved, "Step B").get("links")).isEmpty();

        // Titles are read live, and a deleted target reads as removed without breaking the roadmap.
        post = posts.findById(post.getId()).orElseThrow();
        post.setTitle("Exam experience (updated)");
        post = posts.saveAndFlush(post);
        assertThat(node(graph(roadmapId, author), "Step A").get("links").get(0).get("title").asText())
                .isEqualTo("Exam experience (updated)");
        posts.delete(post);
        JsonNode afterDelete = node(graph(roadmapId, author), "Step A").get("links");
        assertThat(afterDelete).hasSize(3);
        assertThat(afterDelete.get(0).get("available").asBoolean()).isFalse();
        assertThat(afterDelete.get(0).get("title").isNull()).isTrue();

        // The editor can still save the step with its removed link, then take it out.
        long stepA = node(saved, "Step A").get("id").asLong();
        long stepB = node(saved, "Step B").get("id").asLong();
        saveGraph(author, roadmapId, existing(rootId, stepA, stepB, """
                [{"targetType":"FORUM","targetId":%d},{"url":"https://example.com/syllabus"}]
                """.formatted(post.getId())));
        JsonNode trimmed = saveGraph(author, roadmapId, existing(rootId, stepA, stepB, "[]"));
        assertThat(node(trimmed, "Step A").get("links")).isEmpty();

        // But a removed target cannot be linked anew, and deleting steps and roadmaps with links works.
        mvc.perform(put("/api/roadmaps/{id}/graph", roadmapId).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content(existing(rootId, stepA, stepB, "[{\"targetType\":\"FORUM\",\"targetId\":%d}]"
                                .formatted(post.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("published content")));
        saveGraph(author, roadmapId, existing(rootId, stepA, stepB, "[{\"url\":\"https://example.com\"}]"));
        mvc.perform(delete("/api/roadmaps/{id}", roadmapId).with(TestAuth.admin(user().getId())))
                .andExpect(status().is2xxSuccessful());
    }

    @Test
    void malformedAndUnpublishedLinksAreRefused() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = createRoadmap(author);
        long rootId = rootId(roadmapId, author);
        ForumPost pending = posts.saveAndFlush(ForumPost.builder().author(owner).title("Not yet approved")
                .content("x").moderationStatus(ModerationStatus.PENDING).build());

        refused(author, roadmapId, chain(rootId, "[{\"url\":\"javascript:alert(1)\"}]"), "http://");
        refused(author, roadmapId, chain(rootId, "[{\"url\":\"ftp://example.com/file\"}]"), "http://");
        refused(author, roadmapId, chain(rootId, "[{\"url\":\"https://\"}]"), "http://");
        refused(author, roadmapId, chain(rootId, "[{\"url\":\"\"}]"), "no address");
        refused(author, roadmapId, chain(rootId, "[{\"targetType\":\"FORUM\"}]"), "what it points at");
        refused(author, roadmapId, chain(rootId,
                "[{\"targetType\":\"FORUM\",\"targetId\":%d}]".formatted(pending.getId())), "published content");
        refused(author, roadmapId, chain(rootId,
                "[{\"targetType\":\"ROADMAP\",\"targetId\":%d}]".formatted(roadmapId)), "its own roadmap");
        refused(author, roadmapId, chain(rootId,
                "[{\"targetType\":\"MATERIAL\",\"targetId\":999999}]"), "published content");

        List<String> eleven = new ArrayList<>();
        for (int i = 0; i < 11; i++) eleven.add("{\"url\":\"https://example.com/" + i + "\"}");
        mvc.perform(put("/api/roadmaps/{id}/graph", roadmapId).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content(chain(rootId, "[" + String.join(",", eleven) + "]")))
                .andExpect(status().isBadRequest());

        // Nothing was stored by the refused saves.
        graph(roadmapId, author).get("nodes").forEach(node -> assertThat(node.get("links")).isEmpty());
    }

    @Test
    void linksOfAnEditWaitForApprovalAndShowInTheReview() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = createRoadmap(author);
        long rootId = rootId(roadmapId, author);
        JsonNode first = saveGraph(author, roadmapId, chain(rootId, "[{\"url\":\"https://example.com/old\"}]"));
        long stepA = node(first, "Step A").get("id").asLong();
        long stepB = node(first, "Step B").get("id").asLong();
        approve(roadmapId);

        ForumPost post = publishedPost(owner, "Linked thread", institution());
        JsonNode revision = saveGraph(author, roadmapId, existing(rootId, stepA, stepB,
                "[{\"targetType\":\"FORUM\",\"targetId\":%d}]".formatted(post.getId())));
        assertThat(revision.get("pendingRevision").asBoolean()).isTrue();
        assertThat(node(revision, "Step A").get("links").get(0).get("title").asText()).isEqualTo("Linked thread");

        // Readers keep the approved links until the edit is approved.
        JsonNode published = node(graph(roadmapId, null), "Step A").get("links");
        assertThat(published).hasSize(1);
        assertThat(published.get(0).get("url").asText()).isEqualTo("https://example.com/old");

        JsonNode changed = queueItem(roadmapId).get("details").get("graphDiff").get("changedNodes");
        assertThat(changed).hasSize(1);
        JsonNode linkChange = changed.get(0).get("changes").get(0);
        assertThat(linkChange.get("field").asText()).isEqualTo("links");
        assertThat(linkChange.get("before").asText()).isEqualTo("https://example.com/old");
        assertThat(linkChange.get("after").asText()).isEqualTo("Forum post: Linked thread");

        approve(roadmapId);
        JsonNode approved = node(graph(roadmapId, null), "Step A");
        assertThat(approved.get("id").asLong()).isEqualTo(stepA);
        assertThat(approved.get("links")).hasSize(1);
        assertThat(approved.get("links").get(0).get("targetId").asLong()).isEqualTo(post.getId());
    }

    @Test
    void revisionsSavedBeforeStepsHadLinksStillRead() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = createRoadmap(author);
        long rootId = rootId(roadmapId, author);
        JsonNode first = saveGraph(author, roadmapId, chain(rootId, "[]"));
        long stepA = node(first, "Step A").get("id").asLong();
        long stepB = node(first, "Step B").get("id").asLong();
        approve(roadmapId);

        // A pending graph in the format stored before this change: nodes without "links".
        Roadmap roadmap = roadmaps.findByIdWithTags(roadmapId).orElseThrow();
        roadmap.setRevisionStatus(ModerationStatus.PENDING);
        roadmap.getPendingTags().addAll(roadmap.getTags());
        roadmap.getPendingInstitutionOrder().addAll(roadmap.getInstitutionOrder());
        roadmap.setPendingTitle(roadmap.getTitle());
        roadmap.setPendingDescription(roadmap.getDescription());
        roadmap.setPendingGraph("""
                {"nodes":[
                  {"id":%d,"title":"Main","nodeType":"ROOT","positionX":0,"positionY":0,"gate":false},
                  {"id":%d,"title":"Step A old format","nodeType":"PRIMARY","positionX":0,"positionY":200,"gate":false},
                  {"id":%d,"title":"Step B","nodeType":"PRIMARY","positionX":0,"positionY":400,"gate":false}],
                 "edges":[{"sourceId":%d,"targetId":%d},{"sourceId":%d,"targetId":%d}]}
                """.formatted(rootId, stepA, stepB, rootId, stepA, stepA, stepB));
        roadmaps.saveAndFlush(roadmap);

        JsonNode pending = graph(roadmapId, author);
        assertThat(node(pending, "Step A old format").get("links")).isEmpty();
        approve(roadmapId);
        assertThat(node(graph(roadmapId, null), "Step A old format").get("links")).isEmpty();
    }

    @Test
    void thePickerOffersPublishedContentSharingATag() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = createRoadmap(author);
        String marker = "picker" + UUID.randomUUID().toString().substring(0, 6);
        ForumPost sameTag = publishedPost(owner, marker + " same tag", institution());
        ForumPost otherTag = publishedPost(owner, marker + " other tag", topic());
        posts.saveAndFlush(ForumPost.builder().author(owner).title(marker + " pending").content("x")
                .moderationStatus(ModerationStatus.PENDING).tags(new HashSet<>(Set.of(institution()))).build());

        JsonNode matching = candidates(author, roadmapId, marker, false);
        assertThat(ids(matching)).containsExactly(sameTag.getId());
        assertThat(matching.get(0).get("targetType").asText()).isEqualTo("FORUM");
        assertThat(matching.get(0).get("title").asText()).isEqualTo(marker + " same tag");

        assertThat(ids(candidates(author, roadmapId, marker, true)))
                .containsExactlyInAnyOrder(sameTag.getId(), otherTag.getId());

        // The roadmap never offers itself, and only its editors may search.
        String title = roadmaps.findById(roadmapId).orElseThrow().getTitle();
        approve(roadmapId);
        assertThat(ids(candidates(author, roadmapId, title, true))).doesNotContain(roadmapId);
        mvc.perform(get("/api/roadmaps/{id}/link-candidates", roadmapId).with(TestAuth.contributor(user().getId())))
                .andExpect(status().is4xxClientError());
    }

    // --- helpers -------------------------------------------------------------

    /** Main → Step A → Step B, new nodes; Step A carries {@code links}. */
    private String chain(long rootId, String links) {
        return """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Main","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"ref":"a","title":"Step A","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":200,"links":%s},
                  {"ref":"b","title":"Step B","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"b"}]}
                """.formatted(rootId, links);
    }

    /** The same chain with saved steps. */
    private String existing(long rootId, long stepA, long stepB, String links) {
        return """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Main","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"id":%d,"ref":"a","title":"Step A","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":200,"links":%s},
                  {"id":%d,"ref":"b","title":"Step B","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"b"}]}
                """.formatted(rootId, stepA, links, stepB);
    }

    private void refused(RequestPostProcessor author, long roadmapId, String payload, String message) throws Exception {
        mvc.perform(put("/api/roadmaps/{id}/graph", roadmapId).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString(message)));
    }

    private JsonNode candidates(RequestPostProcessor viewer, long roadmapId, String query, boolean allTags) throws Exception {
        return json.readTree(mvc.perform(get("/api/roadmaps/{id}/link-candidates", roadmapId).with(viewer)
                        .param("q", query).param("allTags", String.valueOf(allTags)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private List<Long> ids(JsonNode candidates) {
        List<Long> ids = new ArrayList<>();
        candidates.forEach(item -> ids.add(item.get("targetId").asLong()));
        return ids;
    }

    private ForumPost publishedPost(User author, String title, ZitounaTag tag) {
        return posts.saveAndFlush(ForumPost.builder().author(author).title(title).content("content")
                .moderationStatus(ModerationStatus.APPROVED).tags(new HashSet<>(Set.of(tag))).build());
    }

    /** Approves the roadmap, or its open edit, as an administrator would. */
    private void approve(long roadmapId) throws Exception {
        long version = queueItem(roadmapId).get("details").get("version").asLong();
        mvc.perform(post("/api/admin/moderation/{area}/{id}/approve", "ROADMAP", roadmapId)
                        .with(TestAuth.admin(user().getId()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + "}"))
                .andExpect(status().isNoContent());
    }

    private JsonNode queueItem(long id) throws Exception {
        String body = mvc.perform(get("/api/admin/moderation").with(TestAuth.admin(user().getId())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (JsonNode item : json.readTree(body)) {
            if ("ROADMAP".equals(item.get("area").asText()) && item.get("id").asLong() == id) return item;
        }
        throw new AssertionError("Roadmap " + id + " is not in the moderation queue");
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

    private long rootId(long roadmapId, RequestPostProcessor author) throws Exception {
        return graph(roadmapId, author).get("nodes").get(0).get("id").asLong();
    }

    private JsonNode node(JsonNode graph, String title) {
        for (JsonNode node : graph.get("nodes")) {
            if (title.equals(node.get("title").asText())) return node;
        }
        throw new AssertionError("No node titled " + title);
    }

    private long createRoadmap(RequestPostProcessor author) throws Exception {
        String body = mvc.perform(post("/api/roadmaps").with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Linked %s","description":"links","tagSelection":{"institutionIds":[%d]}}
                                """.formatted(UUID.randomUUID(), institution().getId())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private ZitounaTag institution() {
        return tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow();
    }

    private ZitounaTag topic() {
        String name = "links-topic-" + UUID.randomUUID().toString().substring(0, 8);
        TagTypeDefinition type = types.saveAndFlush(TagTypeDefinition.builder().name(name).field(TagField.TOPIC)
                .active(true).minimumInstitutions(0).minimumPrograms(0).build());
        return tags.saveAndFlush(ZitounaTag.builder().name(name).normalizedName(name)
                .type(type).status(TagStatus.APPROVED).build());
    }

    private User user() {
        String name = "links." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
