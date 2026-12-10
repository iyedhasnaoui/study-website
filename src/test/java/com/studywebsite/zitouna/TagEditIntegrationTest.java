package com.studywebsite.zitouna;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.User;
import com.studywebsite.repository.ForumPostRepository;
import com.studywebsite.repository.TagTypeDefinitionRepository;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admin tag edits (Step 10): name and type changes, their checks, and what happens to content using the tag. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:tageditdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.open-in-view=false",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class TagEditIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private TagTypeDefinitionRepository types;
    @Autowired private ZitounaTagRepository tags;
    @Autowired private ForumPostRepository posts;
    @Autowired private TransactionTemplate transactions;
    @MockitoBean private JwtDecoder jwtDecoder;

    @Test
    void renamesAndRefusesInvalidEdits() throws Exception {
        RequestPostProcessor admin = TestAuth.admin(user("edit.checks.admin").getId());
        Long tagId = tag("Edit checks school", "University", admin);
        Long otherId = tag("Edit checks other", "University", admin);

        mvc.perform(put("/api/admin/tags/" + tagId).with(admin).contentType("application/json")
                        .content(body("Edit checks renamed", typeId("University"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tag.name").value("Edit checks renamed"))
                .andExpect(jsonPath("$.tag.type").value("University"))
                .andExpect(jsonPath("$.needsFixing").value(0));
        assertThat(tags.findById(tagId).orElseThrow().getNormalizedName()).isEqualTo("edit checks renamed");

        // Duplicate name, into the subtopic field, and an inactive type
        mvc.perform(put("/api/admin/tags/" + tagId).with(admin).contentType("application/json")
                        .content(body(" edit CHECKS other ", typeId("University"))))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/tags/" + tagId).with(admin).contentType("application/json")
                        .content(body("Edit checks renamed", typeId("Subtopic"))))
                .andExpect(status().isBadRequest());
        transactions.executeWithoutResult(ignored -> {
            var company = types.findByNameIgnoreCase("Research institute").orElseThrow();
            company.setActive(false);
            types.save(company);
        });
        mvc.perform(get("/api/admin/tags/" + otherId + "/edit-impact").with(admin)
                        .param("name", "Edit checks other").param("typeId", String.valueOf(typeId("Research institute"))))
                .andExpect(status().isBadRequest());

        // Members can't edit tags
        mvc.perform(put("/api/admin/tags/" + tagId).with(TestAuth.contributor(user("edit.checks.member").getId()))
                        .contentType("application/json").content(body("Hijacked", typeId("University"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void movingAnInstitutionCountsBreaksAndLeavesTheOrder() throws Exception {
        User author = user("edit.move.author");
        RequestPostProcessor admin = TestAuth.admin(user("edit.move.admin").getId());
        Long home = tag("Edit move home", "University", admin);
        Long host = tag("Edit move host", "University", admin);
        Long exchange = tag("Edit move exchange", "Exchange", admin);

        JsonNode created = read(mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("""
                                {"title":"Exchange with two schools","content":"Home first, host second.",
                                 "tagSelection":{"institutionIds":[%d,%d],"programIds":[%d]}}
                                """.formatted(home, host, exchange)))
                .andExpect(status().isCreated()));
        long postId = created.get("id").asLong();
        transactions.executeWithoutResult(ignored -> {
            var post = posts.findById(postId).orElseThrow();
            post.setModerationStatus(ModerationStatus.APPROVED);
            posts.save(post);
        });

        // A rename alone breaks nothing; the host becoming a program leaves Exchange with one institution
        mvc.perform(get("/api/admin/tags/" + host + "/edit-impact").with(admin)
                        .param("name", "Edit move host renamed").param("typeId", String.valueOf(typeId("University"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affected").value(0));
        mvc.perform(get("/api/admin/tags/" + host + "/edit-impact").with(admin)
                        .param("name", "Edit move host").param("typeId", String.valueOf(typeId("Master"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.affected").value(1));

        mvc.perform(put("/api/admin/tags/" + host).with(admin).contentType("application/json")
                        .content(body("Edit move host", typeId("Master"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tag.field").value("PROGRAM"))
                .andExpect(jsonPath("$.needsFixing").value(1));

        transactions.executeWithoutResult(ignored -> {
            var post = posts.findById(postId).orElseThrow();
            assertThat(post.getModerationStatus()).isEqualTo(ModerationStatus.NEEDS_FIXING);
            assertThat(post.getInstitutionOrder()).extracting("id").containsExactly(home);
            assertThat(post.getHomeInstitution().getId()).isEqualTo(home);
            assertThat(post.getPartnerInstitution()).isNull();
            // The tag stays on the post, now as a program
            assertThat(post.getTags()).extracting("id").contains(host);
        });
    }

    private String body(String name, Long typeId) {
        return "{\"name\":\"%s\",\"typeId\":%d}".formatted(name, typeId);
    }

    private Long tag(String name, String type, RequestPostProcessor admin) throws Exception {
        return read(mvc.perform(post("/api/admin/tags").with(admin)
                        .contentType("application/json").content(body(name, typeId(type))))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    private Long typeId(String name) {
        return types.findByNameIgnoreCase(name).orElseThrow().getId();
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private User user(String username) {
        return users.saveAndFlush(User.builder()
                .username(username)
                .email(username + "@example.test")
                .passwordHash("external")
                .build());
    }
}
