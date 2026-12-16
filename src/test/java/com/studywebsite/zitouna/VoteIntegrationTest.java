package com.studywebsite.zitouna;

import com.studywebsite.model.ForumPost;
import com.studywebsite.model.ForumReply;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Resource;
import com.studywebsite.model.ResourceType;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.ScanStatus;
import com.studywebsite.model.User;
import com.studywebsite.model.VoteTarget;
import com.studywebsite.repository.ContentVoteRepository;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.ForumReplyRepository;
import com.studywebsite.repository.ResourceRepository;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Upvotes (Step 17): one per member and item, undo, no self-votes, approved content only, counts in the
 * feed and detail responses, kept across an approved edit, removed with the item. Not @Transactional: every
 * request commits on its own.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:votesdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false",
        "app.rate-limit.votes-per-hour=20"
})
@AutoConfigureMockMvc
class VoteIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ForumPostRepository posts;
    @Autowired ForumReplyRepository replies;
    @Autowired ResourceRepository materials;
    @Autowired RoadmapRepository roadmaps;
    @Autowired ContentVoteRepository votes;
    @Autowired ZitounaTagRepository tags;
    @MockitoBean JwtDecoder decoder;

    @Test
    void aMemberUpvotesOnceAndCanTakeItBack() throws Exception {
        User author = user();
        ForumPost post = post(author, ModerationStatus.APPROVED);
        RequestPostProcessor viewer = TestAuth.viewer(user().getId()); // any role may vote
        RequestPostProcessor other = TestAuth.contributor(user().getId());

        mvc.perform(put("/api/votes/forum-post/{id}", post.getId()).with(viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upvotes").value(1))
                .andExpect(jsonPath("$.upvoted").value(true));
        // A second vote changes nothing.
        mvc.perform(put("/api/votes/forum-post/{id}", post.getId()).with(viewer))
                .andExpect(jsonPath("$.upvotes").value(1));
        mvc.perform(put("/api/votes/forum-post/{id}", post.getId()).with(other))
                .andExpect(jsonPath("$.upvotes").value(2));

        // The detail and the feed show the count, and whether the viewer voted.
        mvc.perform(get("/api/forum/posts/{id}", post.getId()).with(viewer))
                .andExpect(jsonPath("$.upvotes").value(2))
                .andExpect(jsonPath("$.upvoted").value(true));
        mvc.perform(get("/api/forum/posts/{id}", post.getId()))
                .andExpect(jsonPath("$.upvotes").value(2))
                .andExpect(jsonPath("$.upvoted").value(false));
        mvc.perform(get("/api/forum/posts"))
                .andExpect(jsonPath("$[?(@.id == %d)].upvotes".formatted(post.getId())).value(2));

        mvc.perform(delete("/api/votes/forum-post/{id}", post.getId()).with(viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upvotes").value(1))
                .andExpect(jsonPath("$.upvoted").value(false));
        // Taking back a vote one doesn't have changes nothing.
        mvc.perform(delete("/api/votes/forum-post/{id}", post.getId()).with(viewer))
                .andExpect(jsonPath("$.upvotes").value(1));
    }

    @Test
    void ownUnpublishedBannedAndAnonymousVotesAreRefused() throws Exception {
        User author = user();
        RequestPostProcessor self = TestAuth.contributor(author.getId());
        RequestPostProcessor member = TestAuth.contributor(user().getId());
        ForumPost approved = post(author, ModerationStatus.APPROVED);

        mvc.perform(put("/api/votes/forum-post/{id}", approved.getId()).with(self))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(containsString("your own post")));
        mvc.perform(put("/api/votes/forum-post/{id}", approved.getId()))
                .andExpect(status().isUnauthorized());

        for (ModerationStatus hidden : List.of(ModerationStatus.PENDING, ModerationStatus.NEEDS_FIXING,
                ModerationStatus.REJECTED, ModerationStatus.WITHDRAWN)) {
            ForumPost post = post(author, hidden);
            mvc.perform(put("/api/votes/forum-post/{id}", post.getId()).with(member))
                    .andExpect(status().isNotFound());
        }
        Roadmap pendingRoadmap = roadmaps.saveAndFlush(Roadmap.builder().author(author).title("Pending")
                .moderationStatus(ModerationStatus.PENDING).build());
        mvc.perform(put("/api/votes/roadmap/{id}", pendingRoadmap.getId()).with(member))
                .andExpect(status().isNotFound());
        // An unpublished item has nothing to upvote: no count in its response.
        mvc.perform(get("/api/roadmaps/{id}", pendingRoadmap.getId()).with(TestAuth.admin(user().getId())))
                .andExpect(jsonPath("$.upvotes").doesNotExist());

        User banned = users.saveAndFlush(User.builder().username("banned." + UUID.randomUUID().toString().substring(0, 8))
                .email(UUID.randomUUID() + "@example.test").passwordHash("external").banned(true).build());
        ForumPost bannedPost = post(banned, ModerationStatus.APPROVED);
        mvc.perform(put("/api/votes/forum-post/{id}", bannedPost.getId()).with(member))
                .andExpect(status().isNotFound());

        mvc.perform(put("/api/votes/something/{id}", approved.getId()).with(member))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/votes/forum-post/{id}", 9_999_999L).with(member))
                .andExpect(status().isNotFound());
        assertThat(votes.findAll()).noneMatch(vote -> vote.getTargetId().equals(approved.getId())
                && vote.getTargetType() == VoteTarget.FORUM_POST);
    }

    @Test
    void repliesMaterialsAndRoadmapsCanBeUpvoted() throws Exception {
        User author = user();
        RequestPostProcessor member = TestAuth.contributor(user().getId());
        ForumPost post = post(author, ModerationStatus.APPROVED);
        ForumReply reply = replies.saveAndFlush(ForumReply.builder().post(post).author(author).content("Reply").build());
        Resource material = materials.saveAndFlush(Resource.builder().author(author).title("Notes")
                .type(ResourceType.PDF).path("unused.pdf").originalFilename("notes.pdf").contentType("application/pdf")
                .sizeBytes(1L).scanStatus(ScanStatus.CLEAN).moderationStatus(ModerationStatus.APPROVED).build());
        Roadmap roadmap = roadmaps.saveAndFlush(Roadmap.builder().author(author).title("Path")
                .moderationStatus(ModerationStatus.APPROVED).build());

        mvc.perform(put("/api/votes/forum-reply/{id}", reply.getId()).with(member)).andExpect(status().isOk());
        mvc.perform(put("/api/votes/material/{id}", material.getId()).with(member)).andExpect(status().isOk());
        mvc.perform(put("/api/votes/roadmap/{id}", roadmap.getId()).with(member)).andExpect(status().isOk());

        mvc.perform(get("/api/forum/posts/{id}/replies", post.getId()).with(member))
                .andExpect(jsonPath("$[0].upvotes").value(1))
                .andExpect(jsonPath("$[0].upvoted").value(true));
        mvc.perform(get("/api/learning-materials/{id}", material.getId()).with(member))
                .andExpect(jsonPath("$.upvotes").value(1))
                .andExpect(jsonPath("$.upvoted").value(true));
        mvc.perform(get("/api/learning-materials"))
                .andExpect(jsonPath("$[?(@.id == %d)].upvotes".formatted(material.getId())).value(1));
        mvc.perform(get("/api/roadmaps/{id}", roadmap.getId()))
                .andExpect(jsonPath("$.upvotes").value(1));
        mvc.perform(get("/api/roadmaps/{id}/graph", roadmap.getId()).with(member))
                .andExpect(jsonPath("$.upvotes").value(1))
                .andExpect(jsonPath("$.upvoted").value(true));
        mvc.perform(get("/api/roadmaps"))
                .andExpect(jsonPath("$[?(@.id == %d)].upvotes".formatted(roadmap.getId())).value(1));

        // A reply under an unpublished post can't be voted on.
        ForumPost pending = post(author, ModerationStatus.PENDING);
        ForumReply hidden = replies.saveAndFlush(ForumReply.builder().post(pending).author(author).content("x").build());
        mvc.perform(put("/api/votes/forum-reply/{id}", hidden.getId()).with(member)).andExpect(status().isNotFound());
    }

    @Test
    void votesStayThroughAnApprovedEditAndGoWithTheItem() throws Exception {
        User author = user();
        RequestPostProcessor owner = TestAuth.contributor(author.getId());
        RequestPostProcessor admin = TestAuth.admin(user().getId());
        RequestPostProcessor member = TestAuth.contributor(user().getId());
        ForumPost post = post(author, ModerationStatus.APPROVED);
        ForumReply reply = replies.saveAndFlush(ForumReply.builder().post(post).author(author).content("Reply").build());
        mvc.perform(put("/api/votes/forum-post/{id}", post.getId()).with(member)).andExpect(status().isOk());
        mvc.perform(put("/api/votes/forum-reply/{id}", reply.getId()).with(member)).andExpect(status().isOk());

        // The author's edit waits for review: the published post keeps its votes, and so does the approved edit.
        mvc.perform(put("/api/forum/posts/{id}", post.getId()).with(owner)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"edited\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingRevision").value(true))
                .andExpect(jsonPath("$.upvotes").value(1));
        long version = -1;
        for (JsonNode item : json.readTree(mvc.perform(get("/api/admin/moderation").with(admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())) {
            if ("FORUM".equals(item.get("area").asText()) && item.get("id").asLong() == post.getId()) {
                version = item.get("details").get("version").asLong();
            }
        }
        assertThat(version).isNotNegative();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/admin/moderation/FORUM/{id}/approve", post.getId()).with(admin)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"version\":%d}".formatted(version)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/forum/posts/{id}", post.getId()))
                .andExpect(jsonPath("$.content").value("edited"))
                .andExpect(jsonPath("$.upvotes").value(1));

        // Deleting the post removes its votes and those of its replies.
        mvc.perform(delete("/api/forum/posts/{id}", post.getId()).with(admin)).andExpect(status().isNoContent());
        assertThat(votes.findAll()).noneMatch(vote ->
                (vote.getTargetType() == VoteTarget.FORUM_POST && vote.getTargetId().equals(post.getId()))
                        || (vote.getTargetType() == VoteTarget.FORUM_REPLY && vote.getTargetId().equals(reply.getId())));

        Roadmap roadmap = roadmaps.saveAndFlush(Roadmap.builder().author(author).title("Path")
                .moderationStatus(ModerationStatus.APPROVED).build());
        mvc.perform(put("/api/votes/roadmap/{id}", roadmap.getId()).with(member)).andExpect(status().isOk());
        mvc.perform(delete("/api/roadmaps/{id}", roadmap.getId()).with(admin)).andExpect(status().isNoContent());
        assertThat(votes.findAll()).noneMatch(vote ->
                vote.getTargetType() == VoteTarget.ROADMAP && vote.getTargetId().equals(roadmap.getId()));
    }

    @Test
    void votesHaveAnHourlyBudget() throws Exception {
        User author = user();
        ForumPost post = post(author, ModerationStatus.APPROVED);
        RequestPostProcessor member = TestAuth.contributor(user().getId());
        for (int i = 0; i < 20; i++) {
            mvc.perform(i % 2 == 0 ? put("/api/votes/forum-post/{id}", post.getId()).with(member)
                            : delete("/api/votes/forum-post/{id}", post.getId()).with(member))
                    .andExpect(status().isOk());
        }
        mvc.perform(put("/api/votes/forum-post/{id}", post.getId()).with(member))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(containsString("Too many votes")));
    }

    private ForumPost post(User author, ModerationStatus status) {
        return posts.saveAndFlush(ForumPost.builder().author(author).title("Post " + UUID.randomUUID())
                .content("content").moderationStatus(status)
                .tags(new HashSet<>(Set.of(tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow()))).build());
    }

    private User user() {
        String name = "votes." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
