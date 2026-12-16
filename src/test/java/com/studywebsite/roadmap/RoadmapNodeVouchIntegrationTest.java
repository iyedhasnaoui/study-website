package com.studywebsite.roadmap;

import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.model.User;
import com.studywebsite.model.ZitounaTag;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.RoadmapNodeVouchRepository;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.HashSet;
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
 * "Vouched by" on roadmap steps (Step 15): members confirm a step; each vouch is its own queue entry.
 * Not @Transactional: every request commits on its own, as in production.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:roadmapvouchesdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class RoadmapNodeVouchIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ResourceRepository materials;
    @Autowired ZitounaTagRepository tags;
    @Autowired RoadmapNodeVouchRepository vouches;
    @MockitoBean JwtDecoder decoder;

    @Test
    void aPendingVouchIsHiddenFromReadersUntilAnAdminAcceptsIt() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = publishedRoadmap(author);
        long stepA = node(graph(roadmapId, null), "Step A").get("id").asLong();

        User amine = user();
        RequestPostProcessor member = TestAuth.contributor(amine.getId());
        ForumPost thread = publishedPost(amine, "How I passed Analysis");
        // The member's own submissions are offered for linking.
        JsonNode offered = json.readTree(mvc.perform(get("/api/roadmaps/{id}/vouch-submissions", roadmapId).with(member))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(offered).hasSize(1);
        assertThat(offered.get(0).get("title").asText()).isEqualTo("How I passed Analysis");
        assertThat(offered.get(0).get("targetType").asText()).isEqualTo("FORUM");

        JsonNode added = vouch(member, roadmapId, stepA, "{\"note\":\" wrote the forum thread (2025) \",\"targetType\":\"FORUM\",\"targetId\":%d}"
                .formatted(thread.getId())).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString().transform(this::read);
        assertThat(added.get("status").asText()).isEqualTo("PENDING");
        assertThat(added.get("note").asText()).isEqualTo("wrote the forum thread (2025)");
        assertThat(added.get("voucherUsername").asText()).isEqualTo(amine.getUsername());

        // Readers and other members see nothing yet; the member and the roadmap's author see it as pending.
        assertThat(node(graph(roadmapId, null), "Step A").get("vouches")).isEmpty();
        assertThat(node(graph(roadmapId, TestAuth.contributor(user().getId())), "Step A").get("vouches")).isEmpty();
        JsonNode own = node(graph(roadmapId, member), "Step A").get("vouches");
        assertThat(own).hasSize(1);
        assertThat(own.get(0).get("canRemove").asBoolean()).isTrue();
        assertThat(node(graph(roadmapId, author), "Step A").get("vouches").get(0).get("status").asText())
                .isEqualTo("PENDING");

        // It is its own queue entry, and the roadmap is untouched by it.
        JsonNode item = queueItem(added.get("id").asLong());
        assertThat(item.get("title").asText()).contains(amine.getUsername()).contains("Step A");
        assertThat(item.get("details").get("roadmapId").asLong()).isEqualTo(roadmapId);
        assertThat(item.get("details").get("nodeTitle").asText()).isEqualTo("Step A");
        assertThat(item.get("details").get("targetTitle").asText()).isEqualTo("How I passed Analysis");
        assertThat(item.get("details").get("addedBySelf").asBoolean()).isTrue();

        decide(TestAuth.admin(user().getId()), item, "approve", "Thanks").andExpect(status().isNoContent());

        JsonNode shown = node(graph(roadmapId, null), "Step A").get("vouches");
        assertThat(shown).hasSize(1);
        assertThat(shown.get(0).get("status").asText()).isEqualTo("APPROVED");
        assertThat(shown.get(0).get("targetType").asText()).isEqualTo("FORUM");
        assertThat(shown.get(0).get("targetId").asLong()).isEqualTo(thread.getId());
        assertThat(shown.get(0).get("targetTitle").asText()).isEqualTo("How I passed Analysis");
        assertThat(shown.get(0).get("canRemove").asBoolean()).isFalse();
        assertThat(node(graph(roadmapId, null), "Step B").get("vouches")).isEmpty();

        // A forum post that is no longer public is left out, the vouch stays.
        ForumPost hidden = posts.findById(thread.getId()).orElseThrow();
        hidden.setModerationStatus(ModerationStatus.PENDING);
        posts.saveAndFlush(hidden);
        JsonNode withoutPost = node(graph(roadmapId, null), "Step A").get("vouches").get(0);
        assertThat(withoutPost.get("targetType").isNull()).isTrue();
        assertThat(withoutPost.get("targetId").isNull()).isTrue();
        assertThat(withoutPost.get("targetTitle").isNull()).isTrue();
    }

    @Test
    void thePeopleInvolvedCannotDecideOnAVouch() throws Exception {
        User owner = user();
        RequestPostProcessor authorAdmin = TestAuth.admin(owner.getId());
        long roadmapId = publishedRoadmap(TestAuth.contributor(owner.getId()));
        long stepA = node(graph(roadmapId, null), "Step A").get("id").asLong();

        // A member who is (also) an administrator when reviewing: vouches as a contributor, reviews as admin.
        User voucherAdmin = user();
        RequestPostProcessor self = TestAuth.admin(voucherAdmin.getId());
        RequestPostProcessor selfAsMember = TestAuth.contributor(voucherAdmin.getId());
        long id = read(vouch(selfAsMember, roadmapId, stepA, "{}").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        JsonNode item = queueItem(id);

        decide(self, item, "approve", "").andExpect(status().isForbidden());
        // The roadmap's author gains from the vouch, so they can't accept it either.
        decide(authorAdmin, item, "approve", "").andExpect(status().isForbidden());
        RequestPostProcessor other = TestAuth.admin(user().getId());
        decide(other, item, "needs-fixing", "x").andExpect(status().isBadRequest());
        decide(other, item, "withdraw", "").andExpect(status().isForbidden());
        // A stale version is refused.
        mvc.perform(post("/api/admin/moderation/VOUCH/{id}/reject", id).with(other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":99}"))
                .andExpect(status().isConflict());

        decide(other, item, "reject", "Not this step").andExpect(status().isNoContent());
        assertThat(node(graph(roadmapId, null), "Step A").get("vouches")).isEmpty();
        // The member sees it was not accepted, with the note; the author does not see rejected ones.
        JsonNode rejected = node(graph(roadmapId, selfAsMember), "Step A").get("vouches").get(0);
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("decisionNote").asText()).isEqualTo("Not this step");
        assertThat(node(graph(roadmapId, TestAuth.contributor(owner.getId())), "Step A").get("vouches")).isEmpty();
        decide(other, item, "approve", "").andExpect(status().isConflict());

        // Sending it again replaces the rejected one; the submitter can withdraw it from the queue.
        long again = read(vouch(selfAsMember, roadmapId, stepA, "{}").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        decide(self, queueItem(again), "withdraw", "").andExpect(status().isNoContent());
        assertThat(vouches.findById(again)).isEmpty();
    }

    @Test
    void onlyTheAuthorAddsOtherPeopleAndEveryoneElseOnlyThemselves() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = publishedRoadmap(author);
        long stepA = node(graph(roadmapId, null), "Step A").get("id").asLong();
        User amine = user();
        ForumPost thread = publishedPost(amine, "Thread");
        User stranger = user();
        RequestPostProcessor strangerAuth = TestAuth.contributor(stranger.getId());

        // The author adds a member by username, with one of that member's posts.
        JsonNode byAuthor = read(vouch(author, roadmapId, stepA, "{\"username\":\"%s\",\"targetType\":\"FORUM\",\"targetId\":%d}"
                .formatted(amine.getUsername().toUpperCase(), thread.getId()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(byAuthor.get("voucherId").asLong()).isEqualTo(amine.getId());
        assertThat(queueItem(byAuthor.get("id").asLong()).get("details").get("addedBy").asText())
                .isEqualTo(owner.getUsername());
        vouch(author, roadmapId, stepA, "{\"username\":\"%s\"}".formatted(amine.getUsername()))
                .andExpect(status().isConflict());
        vouch(author, roadmapId, stepA, "{\"username\":\"nobody-here\"}").andExpect(status().isNotFound());
        mvc.perform(get("/api/roadmaps/{id}/vouch-submissions", roadmapId).with(author).param("username", amine.getUsername()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].title").value("Thread"));

        // Anyone else may only vouch for themselves, and can't look up other members.
        vouch(strangerAuth, roadmapId, stepA, "{\"username\":\"%s\"}".formatted(amine.getUsername()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(containsString("author")));
        vouch(strangerAuth, roadmapId, stepA, "{\"username\":\"nobody-here\"}").andExpect(status().isForbidden());
        mvc.perform(get("/api/roadmaps/{id}/vouch-submissions", roadmapId).with(strangerAuth).param("username", amine.getUsername()))
                .andExpect(status().isForbidden());
        // A post must be the voucher's own and published.
        vouch(strangerAuth, roadmapId, stepA, "{\"targetType\":\"FORUM\",\"targetId\":%d}".formatted(thread.getId()))
                .andExpect(status().isBadRequest());
        // Viewers, signed-out visitors, a step of another roadmap and long notes are refused.
        vouch(TestAuth.viewer(user().getId()), roadmapId, stepA, "{}").andExpect(status().isForbidden());
        mvc.perform(post("/api/roadmaps/{id}/nodes/{node}/vouches", roadmapId, stepA)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        long otherRoadmap = publishedRoadmap(author);
        vouch(strangerAuth, otherRoadmap, stepA, "{}").andExpect(status().isNotFound());
        vouch(strangerAuth, roadmapId, stepA, "{\"note\":\"%s\"}".formatted("x".repeat(201)))
                .andExpect(status().isBadRequest());

        // Administrators don't edit vouches outside the queue: no adding, no looking up, no removing.
        RequestPostProcessor admin = TestAuth.admin(user().getId());
        vouch(admin, roadmapId, stepA, "{}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(containsString("admin queue")));
        vouch(admin, roadmapId, stepA, "{\"username\":\"%s\"}".formatted(amine.getUsername()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/roadmaps/{id}/vouch-submissions", roadmapId).with(admin)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/roadmaps/{id}/vouches/{v}", roadmapId, byAuthor.get("id").asLong()).with(admin))
                .andExpect(status().isForbidden());
        // ... unless it is their own roadmap.
        vouch(TestAuth.admin(owner.getId()), roadmapId, stepA, "{}").andExpect(status().isCreated());

        long own = read(vouch(strangerAuth, roadmapId, stepA, "{}").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        // Only the people involved remove a vouch.
        mvc.perform(delete("/api/roadmaps/{id}/vouches/{v}", roadmapId, byAuthor.get("id").asLong()).with(strangerAuth))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/roadmaps/{id}/vouches/{v}", roadmapId, own).with(strangerAuth))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/roadmaps/{id}/vouches/{v}", roadmapId, byAuthor.get("id").asLong()).with(author))
                .andExpect(status().isNoContent());
        assertThat(vouches.findById(own)).isEmpty();

        // A roadmap waiting for its first approval is only visible to its author and admins.
        long pending = createRoadmap(author);
        long pendingRoot = graph(pending, author).get("nodes").get(0).get("id").asLong();
        long pendingStep = node(saveGraph(author, pending, chain(pendingRoot)), "Step A").get("id").asLong();
        vouch(strangerAuth, pending, pendingStep, "{}").andExpect(status().isNotFound());
        vouch(author, pending, pendingStep, "{}").andExpect(status().isCreated());
    }

    @Test
    void deletingAStepDeletesItsVouchesOnceTheEditIsApproved() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = publishedRoadmap(author);
        JsonNode published = graph(roadmapId, null);
        long rootId = node(published, "Main").get("id").asLong();
        long stepA = node(published, "Step A").get("id").asLong();
        long stepB = node(published, "Step B").get("id").asLong();
        RequestPostProcessor member = TestAuth.contributor(user().getId());
        long vouchId = read(vouch(member, roadmapId, stepB, "{}").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        decide(TestAuth.admin(user().getId()), queueItem(vouchId), "approve", "").andExpect(status().isNoContent());

        // The edit drops Step B: until it is approved, readers still see the step and its vouch.
        saveGraph(author, roadmapId, """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Main","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"id":%d,"ref":"a","title":"Step A","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":200},
                  {"ref":"c","title":"Step C","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"c"}]}
                """.formatted(rootId, stepA));
        assertThat(node(graph(roadmapId, null), "Step B").get("vouches")).hasSize(1);
        assertThat(vouches.findById(vouchId)).isPresent();

        approveRoadmap(roadmapId);
        assertThat(vouches.findById(vouchId)).isEmpty();

        // Deleting a whole roadmap takes its vouches along.
        long stepAVouch = read(vouch(member, roadmapId, stepA, "{}").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(delete("/api/roadmaps/{id}", roadmapId).with(TestAuth.admin(user().getId())))
                .andExpect(status().isNoContent());
        assertThat(vouches.findById(stepAVouch)).isEmpty();
    }

    @Test
    void aVouchCanPointAtTheMembersMaterialsAndRoadmapsToo() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        long roadmapId = publishedRoadmap(author);
        long stepA = node(graph(roadmapId, null), "Step A").get("id").asLong();

        User amine = user();
        RequestPostProcessor member = TestAuth.contributor(amine.getId());
        publishedPost(amine, "My thread");
        Resource notes = materials.saveAndFlush(Resource.builder().author(amine).title("My exam notes")
                .type(ResourceType.PDF).path("notes.pdf").scanStatus(ScanStatus.CLEAN)
                .moderationStatus(ModerationStatus.APPROVED).build());
        materials.saveAndFlush(Resource.builder().author(amine).title("Draft notes").type(ResourceType.PDF)
                .path("draft.pdf").scanStatus(ScanStatus.CLEAN).moderationStatus(ModerationStatus.PENDING).build());
        long ownRoadmap = publishedRoadmap(member);

        // Every published kind is offered; unpublished ones are not.
        JsonNode offered = read(mvc.perform(get("/api/roadmaps/{id}/vouch-submissions", roadmapId).with(member))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        Set<String> kinds = new HashSet<>();
        Set<String> titles = new HashSet<>();
        offered.forEach(option -> {
            kinds.add(option.get("targetType").asText());
            titles.add(option.get("title").asText());
        });
        assertThat(kinds).containsExactlyInAnyOrder("FORUM", "MATERIAL", "ROADMAP");
        assertThat(titles).contains("My thread", "My exam notes").doesNotContain("Draft notes");

        long viaMaterial = read(vouch(member, roadmapId, stepA, "{\"targetType\":\"MATERIAL\",\"targetId\":%d}"
                .formatted(notes.getId())).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString()).get("id").asLong();
        JsonNode item = queueItem(viaMaterial);
        assertThat(item.get("details").get("targetType").asText()).isEqualTo("MATERIAL");
        assertThat(item.get("details").get("targetTitle").asText()).isEqualTo("My exam notes");
        decide(TestAuth.admin(user().getId()), item, "approve", "").andExpect(status().isNoContent());
        JsonNode shown = node(graph(roadmapId, null), "Step A").get("vouches").get(0);
        assertThat(shown.get("targetType").asText()).isEqualTo("MATERIAL");
        assertThat(shown.get("targetTitle").asText()).isEqualTo("My exam notes");

        // The member's own roadmap works; this roadmap itself, FAQ entries and half a target don't.
        long stepB = node(graph(roadmapId, null), "Step B").get("id").asLong();
        RequestPostProcessor ownerSelf = author;
        vouch(ownerSelf, roadmapId, stepB, "{\"targetType\":\"ROADMAP\",\"targetId\":%d}".formatted(roadmapId))
                .andExpect(status().isBadRequest());
        vouch(member, roadmapId, stepB, "{\"targetType\":\"FAQ\",\"targetId\":1}").andExpect(status().isBadRequest());
        vouch(member, roadmapId, stepB, "{\"targetType\":\"FORUM\"}").andExpect(status().isBadRequest());
        vouch(member, roadmapId, stepB, "{\"targetType\":\"ROADMAP\",\"targetId\":%d}".formatted(ownRoadmap))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.targetType").value("ROADMAP"))
                .andExpect(jsonPath("$.targetId").value(ownRoadmap));
        // The roadmap a step is on is never offered for it.
        JsonNode ownersOptions = read(mvc.perform(get("/api/roadmaps/{id}/vouch-submissions", roadmapId).with(author))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        ownersOptions.forEach(option -> assertThat(option.get("targetType").asText() + option.get("targetId").asLong())
                .isNotEqualTo("ROADMAP" + roadmapId));
    }

    // --- helpers ---------------------------------------------------------------------------------------

    private JsonNode read(String body) {
        return json.readTree(body);
    }

    private ResultActions vouch(RequestPostProcessor who, long roadmapId, long nodeId, String body) throws Exception {
        return mvc.perform(post("/api/roadmaps/{id}/nodes/{node}/vouches", roadmapId, nodeId).with(who)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions decide(RequestPostProcessor admin, JsonNode item, String decision, String note) throws Exception {
        return mvc.perform(post("/api/admin/moderation/VOUCH/{id}/{decision}", item.get("id").asLong(), decision)
                .with(admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of(
                        "note", note, "version", item.get("details").get("version").asLong()))));
    }

    /** Main → Step A → Step B, approved. */
    private long publishedRoadmap(RequestPostProcessor author) throws Exception {
        long roadmapId = createRoadmap(author);
        long rootId = graph(roadmapId, author).get("nodes").get(0).get("id").asLong();
        saveGraph(author, roadmapId, chain(rootId));
        approveRoadmap(roadmapId);
        return roadmapId;
    }

    private String chain(long rootId) {
        return """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Main","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"ref":"a","title":"Step A","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":200},
                  {"ref":"b","title":"Step B","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"b"}]}
                """.formatted(rootId);
    }

    private void approveRoadmap(long roadmapId) throws Exception {
        JsonNode item = queueItem("ROADMAP", roadmapId);
        mvc.perform(post("/api/admin/moderation/ROADMAP/{id}/approve", roadmapId).with(TestAuth.admin(user().getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + item.get("details").get("version").asLong() + "}"))
                .andExpect(status().isNoContent());
    }

    private JsonNode queueItem(long vouchId) throws Exception {
        return queueItem("VOUCH", vouchId);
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
        return read(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode saveGraph(RequestPostProcessor author, long roadmapId, String payload) throws Exception {
        return read(mvc.perform(put("/api/roadmaps/{id}/graph", roadmapId).with(author)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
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
                                {"title":"Vouched %s","description":"vouches","tagSelection":{"institutionIds":[%d]}}
                                """.formatted(UUID.randomUUID(), institution().getId())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return read(body).get("id").asLong();
    }

    private ForumPost publishedPost(User author, String title) {
        return posts.saveAndFlush(ForumPost.builder().author(author).title(title).content("content")
                .moderationStatus(ModerationStatus.APPROVED).tags(new HashSet<>(Set.of(institution()))).build());
    }

    private ZitounaTag institution() {
        return tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow();
    }

    private User user() {
        String name = "vouch." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
