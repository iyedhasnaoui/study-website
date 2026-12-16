package com.studywebsite.zitouna;

import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;
import com.studywebsite.model.TagTypeDefinition;
import com.studywebsite.model.User;
import com.studywebsite.model.ZitounaTag;
import com.studywebsite.repository.ForumPostRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Links on forum posts (Step 16): the same inside/outside links as roadmap steps; on an approved post
 * a change of links waits for review with the edit. Not @Transactional: every request commits on its own.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:forumlinksdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class ForumPostLinkIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ZitounaTagRepository tags;
    @Autowired TagTypeDefinitionRepository types;
    @MockitoBean JwtDecoder decoder;

    @Test
    void aNewPostKeepsItsLinksWithLiveTitles() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        ForumPost target = publishedPost(owner, "Exam experience", institution());

        JsonNode created = createPost(author, """
                [{"targetType":"FORUM","targetId":%d},
                 {"url":"  https://example.com/syllabus  ","label":" Syllabus "},
                 {"targetType":"FORUM","targetId":%d}]
                """.formatted(target.getId(), target.getId()));

        JsonNode links = created.get("links");
        assertThat(links).hasSize(2); // the duplicate is dropped
        assertThat(links.get(0).get("title").asText()).isEqualTo("Exam experience");
        assertThat(links.get(0).get("available").asBoolean()).isTrue();
        assertThat(links.get(1).get("url").asText()).isEqualTo("https://example.com/syllabus");
        assertThat(links.get(1).get("label").asText()).isEqualTo("Syllabus");

        // A target removed later reads as removed, and the post can still be saved with it.
        long id = created.get("id").asLong();
        posts.deleteById(target.getId());
        JsonNode read = read(id, author);
        assertThat(read.get("links").get(0).get("available").asBoolean()).isFalse();
        assertThat(read.get("links").get(0).get("title").isNull()).isTrue();
        mvc.perform(put("/api/forum/posts/{id}", id).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"changed\",\"links\":[{\"targetType\":\"FORUM\",\"targetId\":%d}]}"
                                .formatted(target.getId())))
                .andExpect(status().isOk());
        // Leaving links out of an edit keeps them.
        mvc.perform(put("/api/forum/posts/{id}", id).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"changed again\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.links.length()").value(1));
    }

    @Test
    void malformedSelfAndUnpublishedLinksAreRefused() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        ForumPost pending = posts.saveAndFlush(ForumPost.builder().author(owner).title("Not yet approved")
                .content("x").moderationStatus(ModerationStatus.PENDING).build());
        String title = "Refused " + UUID.randomUUID();

        refusedOnCreate(author, title, "[{\"url\":\"javascript:alert(1)\"}]", "http://");
        refusedOnCreate(author, title, "[{\"url\":\"ftp://example.com\"}]", "http://");
        refusedOnCreate(author, title, "[{\"targetType\":\"MATERIAL\"}]", "what it points at");
        refusedOnCreate(author, title, "[{\"targetType\":\"FORUM\",\"targetId\":%d}]".formatted(pending.getId()),
                "published content");
        StringBuilder eleven = new StringBuilder("[");
        for (int i = 0; i < 11; i++) eleven.append(i == 0 ? "" : ",").append("{\"url\":\"https://example.com/").append(i).append("\"}");
        refusedOnCreate(author, title, eleven.append("]").toString(), "at most 10 links");
        assertThat(posts.findAll()).noneMatch(post -> title.equals(post.getTitle()));

        long id = createPost(author, "[]").get("id").asLong();
        mvc.perform(put("/api/forum/posts/{id}", id).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"links\":[{\"targetType\":\"FORUM\",\"targetId\":%d}]}".formatted(id)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("cannot link to itself")));
    }

    @Test
    void linksOfAnApprovedPostWaitForReview() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        ForumPost target = publishedPost(owner, "Linked thread", institution());
        long id = createPost(author, "[{\"url\":\"https://example.com/old\"}]").get("id").asLong();
        decide(id, "approve");

        JsonNode edited = json.readTree(mvc.perform(put("/api/forum/posts/{id}", id).with(author)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"links\":[{\"targetType\":\"FORUM\",\"targetId\":%d}]}".formatted(target.getId())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(edited.get("pendingRevision").asBoolean()).isTrue();
        assertThat(edited.get("links").get(0).get("title").asText()).isEqualTo("Linked thread");

        // Readers keep the published links; the admin sees what changes.
        assertThat(read(id, null).get("links").get(0).get("url").asText()).isEqualTo("https://example.com/old");
        JsonNode details = queueItem(id).get("details");
        assertThat(details.get("links").get(0).asText()).isEqualTo("Forum post: Linked thread");
        assertThat(details.get("publishedLinks").get(0).asText()).isEqualTo("https://example.com/old");

        // A rejected edit leaves the published links; an approved one replaces them.
        decide(id, "reject");
        assertThat(read(id, author).get("links").get(0).get("url").asText()).isEqualTo("https://example.com/old");
        mvc.perform(put("/api/forum/posts/{id}", id).with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"links\":[{\"targetType\":\"FORUM\",\"targetId\":%d}]}".formatted(target.getId())))
                .andExpect(status().isOk());
        decide(id, "approve");
        JsonNode published = read(id, null).get("links");
        assertThat(published).hasSize(1);
        assertThat(published.get(0).get("title").asText()).isEqualTo("Linked thread");
        assertThat(queueContains(id)).isFalse();
    }

    @Test
    void thePickerOffersPublishedContentSharingThePostsTags() throws Exception {
        User owner = user();
        RequestPostProcessor author = TestAuth.contributor(owner.getId());
        String marker = "picker" + UUID.randomUUID().toString().substring(0, 6);
        ZitounaTag topic = topic();
        ForumPost sameTag = publishedPost(owner, marker + " same tag", topic);
        ForumPost otherTag = publishedPost(owner, marker + " other tag", topic());
        posts.saveAndFlush(ForumPost.builder().author(owner).title(marker + " pending").content("x")
                .moderationStatus(ModerationStatus.PENDING).tags(new HashSet<>(Set.of(topic))).build());

        assertThat(ids(candidates(author, marker, List.of(topic.getId()), false, null)))
                .containsExactly(sameTag.getId());
        assertThat(ids(candidates(author, marker, List.of(), true, null)))
                .containsExactlyInAnyOrder(sameTag.getId(), otherTag.getId());
        // Without tags and with the filter on there is nothing to share a tag with.
        assertThat(candidates(author, marker, List.of(), false, null)).isEmpty();
        // An existing post is not offered to itself.
        assertThat(ids(candidates(author, marker, List.of(), true, sameTag.getId())))
                .containsExactly(otherTag.getId());
        mvc.perform(get("/api/forum/posts/link-candidates").with(TestAuth.viewer(user().getId())))
                .andExpect(status().isForbidden());
    }

    // --- helpers -------------------------------------------------------------

    private JsonNode createPost(RequestPostProcessor author, String links) throws Exception {
        return json.readTree(mvc.perform(post("/api/forum/posts").with(author).contentType(MediaType.APPLICATION_JSON)
                        .content(postBody("Linked post " + UUID.randomUUID(), links)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private void refusedOnCreate(RequestPostProcessor author, String title, String links, String message) throws Exception {
        mvc.perform(post("/api/forum/posts").with(author).contentType(MediaType.APPLICATION_JSON)
                        .content(postBody(title, links)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString(message)));
    }

    private String postBody(String title, String links) {
        return """
                {"title":"%s","content":"Some content","tagSelection":{"institutionIds":[%d]},"links":%s}
                """.formatted(title, institution().getId(), links);
    }

    private JsonNode read(long id, RequestPostProcessor viewer) throws Exception {
        var request = get("/api/forum/posts/{id}", id);
        if (viewer != null) request.with(viewer);
        return json.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private void decide(long id, String decision) throws Exception {
        long version = queueItem(id).get("details").get("version").asLong();
        mvc.perform(post("/api/admin/moderation/{area}/{id}/{decision}", "FORUM", id, decision)
                        .with(TestAuth.admin(user().getId()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + "}"))
                .andExpect(status().isNoContent());
    }

    private JsonNode queueItem(long id) throws Exception {
        for (JsonNode item : queue()) {
            if ("FORUM".equals(item.get("area").asText()) && item.get("id").asLong() == id) return item;
        }
        throw new AssertionError("Post " + id + " is not in the moderation queue");
    }

    private boolean queueContains(long id) throws Exception {
        for (JsonNode item : queue()) {
            if ("FORUM".equals(item.get("area").asText()) && item.get("id").asLong() == id) return true;
        }
        return false;
    }

    private JsonNode queue() throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/moderation").with(TestAuth.admin(user().getId())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode candidates(RequestPostProcessor viewer, String query, List<Long> tagIds, boolean allTags,
                                Long postId) throws Exception {
        var request = get("/api/forum/posts/link-candidates").with(viewer)
                .param("q", query).param("allTags", String.valueOf(allTags));
        if (!tagIds.isEmpty()) request.param("tagIds", tagIds.stream().map(String::valueOf).toArray(String[]::new));
        if (postId != null) request.param("postId", String.valueOf(postId));
        return json.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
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

    private ZitounaTag institution() {
        return tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow();
    }

    private ZitounaTag topic() {
        String name = "forum-links-topic-" + UUID.randomUUID().toString().substring(0, 8);
        TagTypeDefinition type = types.saveAndFlush(TagTypeDefinition.builder().name(name).field(TagField.TOPIC)
                .active(true).minimumInstitutions(0).minimumPrograms(0).build());
        return tags.saveAndFlush(ZitounaTag.builder().name(name).normalizedName(name)
                .type(type).status(TagStatus.APPROVED).build());
    }

    private User user() {
        String name = "flinks." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
