package com.studywebsite.roadmap;

import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.User;
import com.studywebsite.repository.RoadmapRepository;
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
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * An administrator approves exactly the roadmap version they reviewed. Edits that only touch nodes
 * still change the version, so a stale approval is refused instead of publishing unseen content.
 * Not @Transactional: every request must commit on its own, as in production.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:roadmapversiondb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class RoadmapReviewVersionTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired RoadmapRepository roadmaps;
    @Autowired ZitounaTagRepository tags;
    @MockitoBean JwtDecoder decoder;

    @Test
    void nodeOnlyEditAfterReviewMakesTheReviewedVersionStale() throws Exception {
        RequestPostProcessor author = TestAuth.contributor(user().getId());
        RequestPostProcessor admin = TestAuth.admin(user().getId());
        long roadmapId = createRoadmap(author);

        long reviewed = versionInQueue(admin, roadmapId);

        // The author adds a step after the admin loaded the queue; only node rows change.
        mvc.perform(post("/api/roadmaps/{id}/nodes", roadmapId).with(author)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Added after review\"}"))
                .andExpect(status().isCreated());
        assertThat(roadmaps.findById(roadmapId).orElseThrow().getVersion()).isGreaterThan(reviewed);

        decide(admin, roadmapId, reviewed, 409);
        assertThat(roadmaps.findById(roadmapId).orElseThrow().getModerationStatus()).isEqualTo(ModerationStatus.PENDING);

        decide(admin, roadmapId, versionInQueue(admin, roadmapId), 204);
        assertThat(roadmaps.findById(roadmapId).orElseThrow().getModerationStatus()).isEqualTo(ModerationStatus.APPROVED);
    }

    @Test
    void graphSaveAlsoInvalidatesAnEarlierReview() throws Exception {
        RequestPostProcessor author = TestAuth.contributor(user().getId());
        RequestPostProcessor admin = TestAuth.admin(user().getId());
        long roadmapId = createRoadmap(author);
        long reviewed = versionInQueue(admin, roadmapId);

        String graph = mvc.perform(get("/api/roadmaps/{id}/graph", roadmapId).with(author))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var root = json.readTree(graph).get("nodes").get(0);
        String payload = """
                {"nodes":[
                  {"id":%d,"ref":"root","title":"Renamed root","nodeType":"ROOT","gate":false,"positionX":0,"positionY":0},
                  {"ref":"a","title":"First step","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":200},
                  {"ref":"b","title":"Second step","nodeType":"PRIMARY","gate":false,"positionX":0,"positionY":400}],
                 "edges":[{"sourceRef":"root","targetRef":"a"},{"sourceRef":"a","targetRef":"b"}]}
                """.formatted(root.get("id").asLong());
        mvc.perform(put("/api/roadmaps/{id}/graph", roadmapId).with(author)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());

        decide(admin, roadmapId, reviewed, 409);
    }

    @Test
    void approvalWithoutAVersionIsRefused() throws Exception {
        RequestPostProcessor author = TestAuth.contributor(user().getId());
        long roadmapId = createRoadmap(author);
        mvc.perform(post("/api/admin/moderation/ROADMAP/{id}/approve", roadmapId)
                        .with(TestAuth.admin(user().getId()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
    }

    private void decide(RequestPostProcessor admin, long roadmapId, long version, int expected) throws Exception {
        mvc.perform(post("/api/admin/moderation/ROADMAP/{id}/approve", roadmapId).with(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + version + "}"))
                .andExpect(status().is(expected));
    }

    private long versionInQueue(RequestPostProcessor admin, long roadmapId) throws Exception {
        String body = mvc.perform(get("/api/admin/moderation").with(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.area == 'ROADMAP' && @.id == " + roadmapId + ")]").exists())
                .andReturn().getResponse().getContentAsString();
        for (var item : json.readTree(body)) {
            if ("ROADMAP".equals(item.get("area").asText()) && item.get("id").asLong() == roadmapId) {
                return item.get("details").get("version").asLong();
            }
        }
        throw new AssertionError("Roadmap " + roadmapId + " is not in the moderation queue");
    }

    private long createRoadmap(RequestPostProcessor author) throws Exception {
        long institution = tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow().getId();
        String body = mvc.perform(post("/api/roadmaps").with(author).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Versioned %s","description":"review me","tagSelection":{"institutionIds":[%d]}}
                                """.formatted(UUID.randomUUID(), institution)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private User user() {
        String name = "version." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
