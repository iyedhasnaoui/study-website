package com.studywebsite.zitouna;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.User;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.repository.TagTypeDefinitionRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import com.studywebsite.support.MediaFixtures;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The chosen order of a content's institutions (Step 9): saved, returned, kept through revisions and merges. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:institutionorderdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.open-in-view=false",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class InstitutionOrderIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private TagTypeDefinitionRepository types;
    @Autowired private ZitounaTagRepository tags;
    @Autowired private ForumPostRepository posts;
    @Autowired private RoadmapRepository roadmaps;
    @Autowired private TransactionTemplate transactions;
    @MockitoBean private JwtDecoder jwtDecoder;
    @TempDir static Path storage;

    @DynamicPropertySource
    static void configureStorage(DynamicPropertyRegistry properties) {
        properties.add("app.upload.material-directory", storage::toString);
    }

    @Test
    void exchangeTypeHasHomeAndHostLabelsAndLabelsRoundTrip() throws Exception {
        mvc.perform(get("/api/tag-types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name == 'Exchange')].institutionLabels[0]").value("Home"))
                .andExpect(jsonPath("$[?(@.name == 'Exchange')].institutionLabels[1]").value("Host"));

        mvc.perform(post("/api/admin/tag-types").with(TestAuth.admin(user("order.labels.admin").getId()))
                        .contentType("application/json")
                        .content("""
                                {"name":"Joint program","field":"PROGRAM","minimumInstitutions":3,"minimumPrograms":0,
                                 "active":true,"institutionLabels":[" Lead ","","Partner, A","Partner B"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.institutionLabels.length()").value(3))
                .andExpect(jsonPath("$.institutionLabels[0]").value("Lead"))
                .andExpect(jsonPath("$.institutionLabels[1]").value("Partner  A"));
    }

    @Test
    void aProposedInstitutionCanBeHomeOfAForumPost() throws Exception {
        User author = user("order.forum.author");
        Long tum = tagId("tum");
        Long exchange = tagId("exchange program");

        JsonNode created = body(mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("""
                                {"title":"Exchange from a new school","content":"Home is proposed, host is TUM.",
                                 "tagSelection":{"institutionIds":[%d],"programIds":[%d],
                                   "proposals":[{"name":"Proposed home school","field":"INSTITUTION","institutionPosition":1}]}}
                                """.formatted(tum, exchange)))
                .andExpect(status().isCreated()));
        Long proposed = tagId("proposed home school");
        assertThat(ids(created.get("institutionOrder"))).containsExactly(proposed, tum);

        transactions.executeWithoutResult(ignored -> {
            var post = posts.findById(created.get("id").asLong()).orElseThrow();
            assertThat(post.getHomeInstitution().getId()).isEqualTo(proposed);
            assertThat(post.getPartnerInstitution().getId()).isEqualTo(tum);
        });
    }

    @Test
    void roadmapEditKeepsThePublishedOrderUntilApprovedAndMergesKeepThePosition() throws Exception {
        User author = user("order.roadmap.author");
        User admin = user("order.roadmap.admin");
        RequestPostProcessor contributor = TestAuth.contributor(author.getId());
        // Own institutions, so the merge below doesn't touch the seeded ones other tests use
        Long tum = institution("Order home university", admin);
        Long singapore = institution("Order host university", admin);
        Long other = institution("Order other university", admin);
        Long exchange = tagId("exchange program");

        JsonNode created = body(mvc.perform(post("/api/roadmaps").with(contributor)
                        .contentType("application/json")
                        .content("""
                                {"title":"Exchange roadmap","tagSelection":{"institutionIds":[%d,%d],"programIds":[%d]}}
                                """.formatted(singapore, tum, exchange)))
                .andExpect(status().isCreated()));
        long id = created.get("id").asLong();
        assertThat(ids(created.get("institutionOrder"))).containsExactly(singapore, tum);

        transactions.executeWithoutResult(ignored -> {
            var roadmap = roadmaps.findById(id).orElseThrow();
            roadmap.setModerationStatus(ModerationStatus.APPROVED);
            roadmaps.save(roadmap);
        });

        // The swap waits for review: readers keep the published order, the author sees the edit
        mvc.perform(put("/api/roadmaps/" + id).with(contributor)
                        .contentType("application/json")
                        .content("""
                                {"tagSelection":{"institutionIds":[%d,%d],"programIds":[%d]}}
                                """.formatted(tum, singapore, exchange)))
                .andExpect(status().isOk());
        assertThat(graphOrder(id, null)).containsExactly(singapore, tum);
        assertThat(graphOrder(id, contributor)).containsExactly(tum, singapore);

        long version = transactions.execute(ignored -> roadmaps.findById(id).orElseThrow().getVersion());
        mvc.perform(post("/api/admin/moderation/ROADMAP/" + id + "/approve").with(TestAuth.admin(admin.getId()))
                        .contentType("application/json").content("{\"version\":%d}".formatted(version)))
                .andExpect(status().isNoContent());
        assertThat(graphOrder(id, null)).containsExactly(tum, singapore);

        // Merging the home institution into another one keeps it first
        Long universityType = types.findByNameIgnoreCase("University").orElseThrow().getId();
        JsonNode merged = body(mvc.perform(post("/api/admin/tags/merge").with(TestAuth.admin(admin.getId()))
                        .contentType("application/json")
                        .content("""
                                {"ids":[%d,%d],"name":"TUM merged","typeId":%d,"field":"INSTITUTION"}
                                """.formatted(tum, other, universityType)))
                .andExpect(status().isOk()));
        assertThat(graphOrder(id, null)).containsExactly(merged.get("id").asLong(), singapore);
    }

    @Test
    void materialOrderIsSavedAndReturned() throws Exception {
        User author = user("order.material.author");
        Long tum = tagId("tum");
        Long singapore = tagId("university of singapore");
        MockMultipartFile payload = new MockMultipartFile("payload", "", "application/json", """
                {"title":"Ordered material","type":"PDF",
                 "tags":{"institutionIds":[%d,%d],
                   "proposals":[{"name":"Second school","field":"INSTITUTION","institutionPosition":2}]}}
                """.formatted(singapore, tum).getBytes(StandardCharsets.UTF_8));
        MockMultipartFile file = new MockMultipartFile("file", "notes.pdf", "application/pdf", MediaFixtures.pdf());

        JsonNode created = body(mvc.perform(multipart("/api/learning-materials").file(payload).file(file)
                        .with(TestAuth.contributor(author.getId())))
                .andExpect(status().isCreated()));
        assertThat(ids(created.get("institutionOrder"))).containsExactly(singapore, tagId("second school"), tum);
    }

    private java.util.List<Long> graphOrder(long id, RequestPostProcessor auth) throws Exception {
        var request = get("/api/roadmaps/" + id + "/graph");
        if (auth != null) request = request.with(auth);
        return ids(body(mvc.perform(request).andExpect(status().isOk())).get("institutionOrder"));
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static java.util.List<Long> ids(JsonNode array) {
        java.util.List<Long> ids = new java.util.ArrayList<>();
        array.forEach(node -> ids.add(node.asLong()));
        return ids;
    }

    private Long institution(String name, User admin) throws Exception {
        Long universityType = types.findByNameIgnoreCase("University").orElseThrow().getId();
        return body(mvc.perform(post("/api/admin/tags").with(TestAuth.admin(admin.getId()))
                        .contentType("application/json")
                        .content("{\"name\":\"%s\",\"typeId\":%d}".formatted(name, universityType)))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    private User user(String username) {
        return users.saveAndFlush(User.builder()
                .username(username)
                .email(username + "@example.test")
                .passwordHash("external")
                .build());
    }

    private Long tagId(String normalizedName) {
        return tags.findByNormalizedNameAndParentIsNull(normalizedName).orElseThrow().getId();
    }
}
