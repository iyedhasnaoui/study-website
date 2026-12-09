package com.studywebsite.zitouna;

import com.studywebsite.support.MediaFixtures;
import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;
import com.studywebsite.model.TagTypeDefinition;
import com.studywebsite.model.User;
import com.studywebsite.repository.TagTypeDefinitionRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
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

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:taglifecycledb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.open-in-view=false",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class TagLifecycleIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private TagTypeDefinitionRepository types;
    @Autowired private ZitounaTagRepository tags;
    @MockitoBean private JwtDecoder jwtDecoder;
    @TempDir static Path storage;

    @DynamicPropertySource
    static void configureStorage(DynamicPropertyRegistry properties) {
        properties.add("app.upload.material-directory", storage::toString);
    }

    @Test
    void onlyAdminsCanCreateApprovedTagsAndDuplicateNamesAreRejected() throws Exception {
        User author = user("tag.create.author");
        User admin = user("tag.create.admin");
        TagTypeDefinition topicType = type(TagField.TOPIC);
        String payload = """
                {"name":"Admin-created topic","typeId":%d}
                """.formatted(topicType.getId());

        mvc.perform(post("/api/admin/tags").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json").content(payload))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/admin/tags").with(TestAuth.admin(admin.getId()))
                        .contentType("application/json").content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Admin-created topic"))
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mvc.perform(post("/api/admin/tags").with(TestAuth.admin(admin.getId()))
                        .contentType("application/json").content(payload))
                .andExpect(status().isBadRequest());

        var rejected = tags.findByNormalizedNameAndParentIsNull("admin-created topic").orElseThrow();
        rejected.setStatus(TagStatus.REJECTED);
        tags.saveAndFlush(rejected);
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("""
                                {"title":"Rejected tag proposal","content":"A post cannot reuse a rejected tag.",
                                 "tagSelection":{"proposals":[{"name":"Admin-created topic","field":"TOPIC"}]}}
                                """))
                .andExpect(status().isBadRequest());

        TagTypeDefinition subtopicType = type(TagField.SUBTOPIC);
        long approvedTopicId = tags.findByNormalizedNameAndParentIsNull("analysis 1").orElseThrow().getId();
        mvc.perform(post("/api/admin/tags").with(TestAuth.admin(admin.getId()))
                        .contentType("application/json")
                        .content("""
                                {"name":"Admin-created subtopic","typeId":%d,"parentId":%d}
                                """.formatted(subtopicType.getId(), approvedTopicId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentId").value(approvedTopicId));

        long institutionId = tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow().getId();
        mvc.perform(post("/api/admin/tags").with(TestAuth.admin(admin.getId()))
                        .contentType("application/json")
                        .content("""
                                {"name":"Invalid child","typeId":%d,"parentId":%d}
                                """.formatted(topicType.getId(), institutionId)))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/tags/proposals").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("{\"name\":\"Standalone proposal\",\"field\":\"TOPIC\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void proposalsAreCreatedThroughForumMaterialsAndRoadmapSubmissions() throws Exception {
        User author = user("tag.proposals.author");
        RequestPostProcessor contributor = TestAuth.contributor(author.getId());
        Long tum = tagId("tum");
        Long singapore = tagId("university of singapore");
        Long exchange = tagId("exchange program");

        // A proposed topic (Course) needs an institution and a program, like an approved one
        mvc.perform(post("/api/forum/posts").with(contributor)
                        .contentType("application/json")
                        .content("""
                                {"title":"Proposal forum post","content":"A post with a proposed tag.",
                                 "tagSelection":{"institutionIds":[%d,%d],"programIds":[%d],
                                   "proposals":[{"name":"Forum proposal","field":"TOPIC"}]}}
                                """.formatted(tum, singapore, exchange)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tags").value(org.hamcrest.Matchers.hasItem("Forum proposal")));

        mvc.perform(post("/api/roadmaps").with(contributor)
                        .contentType("application/json")
                        .content("""
                                {"title":"Proposal roadmap",
                                 "tagSelection":{"institutionIds":[%d],
                                   "proposals":[{"name":"Roadmap proposal","field":"PROGRAM"}]}}
                                """.formatted(tum)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tags").value(org.hamcrest.Matchers.hasItem("Roadmap proposal")));

        MockMultipartFile payload = new MockMultipartFile("payload", "", "application/json", """
                {"title":"Proposal material","type":"PDF",
                 "tags":{"proposals":[{"name":"Material proposal","field":"INSTITUTION"}]}}
                """.getBytes(StandardCharsets.UTF_8));
        MockMultipartFile file = new MockMultipartFile("file", "notes.pdf", "application/pdf",
                MediaFixtures.pdf());
        mvc.perform(multipart("/api/learning-materials").file(payload).file(file).with(contributor))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tags[0].name").value("Material proposal"));

        mvc.perform(get("/api/admin/tags/proposals").with(TestAuth.admin(user("tag.proposals.admin").getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name").value(org.hamcrest.Matchers.hasItems(
                        "Forum proposal", "Roadmap proposal", "Material proposal")));
        assertThat(tags.findByNormalizedNameAndParentIsNull("forum proposal").orElseThrow().getStatus())
                .isEqualTo(TagStatus.PROPOSED);
    }

    @Test
    void proposalRollsBackWhenTheContentTagSelectionIsInvalid() throws Exception {
        User author = user("tag.proposals.rollback");
        Long courseTagId = tags.findByNormalizedNameAndParentIsNull("analysis 1").orElseThrow().getId();

        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("""
                                {"title":"Invalid proposal post","content":"Missing required course tags.",
                                 "tagSelection":{"topicIds":[%d],
                                   "proposals":[{"name":"Should roll back","field":"TOPIC"}]}}
                                """.formatted(courseTagId)))
                .andExpect(status().isBadRequest());

        assertThat(tags.findByNormalizedNameAndParentIsNull("should roll back")).isEmpty();
    }

    @Test
    void proposedProgramCountsTowardApprovedTagRequirements() throws Exception {
        User author = user("tag.mixed.author");
        long courseId = tags.findByNormalizedNameAndParentIsNull("analysis 1").orElseThrow().getId();
        long homeId = tags.findByNormalizedNameAndParentIsNull("tum").orElseThrow().getId();

        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("""
                                {"title":"Mixed status tags","content":"Approved and proposed tags together.",
                                 "tagSelection":{"institutionIds":[%d],"topicIds":[%d],
                                   "proposals":[{"name":"Proposed program","field":"PROGRAM"}]}}
                                """.formatted(homeId, courseId)))
                .andExpect(status().isCreated());
    }

    @Test
    void existingProposedTagIdCanBeSelectedButRejectedCannot() throws Exception {
        User author = user("tag.select.proposed");
        TagTypeDefinition topicType = type(TagField.TOPIC);
        var proposed = tags.saveAndFlush(com.studywebsite.model.ZitounaTag.builder().name("Selectable proposed")
                .normalizedName("selectable proposed").type(topicType).status(TagStatus.PROPOSED).build());
        var rejected = tags.saveAndFlush(com.studywebsite.model.ZitounaTag.builder().name("Selectable rejected")
                .normalizedName("selectable rejected").type(topicType).status(TagStatus.REJECTED).build());
        String body = """
                {"title":"Select by id","content":"Selecting an existing tag by id.",
                 "tagSelection":{"institutionIds":[%d,%d],"programIds":[%d],"topicIds":[%d]}}
                """;
        Long tum = tagId("tum");
        Long singapore = tagId("university of singapore");
        Long exchange = tagId("exchange program");

        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json").content(body.formatted(tum, singapore, exchange, proposed.getId())))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json").content(body.formatted(tum, singapore, exchange, rejected.getId())))
                .andExpect(status().isBadRequest());
        // The proposed tag's type (Course) still needs its institution and program
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("""
                                {"title":"Select by id","content":"Selecting an existing tag by id.","tagSelection":{"topicIds":[%d]}}
                                """.formatted(proposed.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Selectable proposed (Course) requires at least 1 institution tag(s)"));
    }

    @Test
    void proposedTagsFollowTheirTypeMinimums() throws Exception {
        User author = user("tag.rules.author");
        Long exchangeType = types.findByNameIgnoreCase("Exchange").orElseThrow().getId();
        Long courseType = types.findByNameIgnoreCase("Course").orElseThrow().getId();
        Long tum = tagId("tum");
        Long exchange = tagId("exchange program");
        String body = """
                {"title":"Rules post","content":"A post checking the type minimums.","tagSelection":%s}
                """;

        // A proposed Exchange program needs two institutions
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json").content(body.formatted("""
                                {"institutionIds":[%d],"proposals":[{"name":"Erasmus Lyon","field":"PROGRAM","typeId":%d}]}
                                """.formatted(tum, exchangeType))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Erasmus Lyon (Exchange) requires at least 2 institution tag(s)"));
        assertThat(tags.findByNormalizedNameAndParentIsNull("erasmus lyon")).isEmpty();

        // An approved Exchange program is satisfied by two proposed institutions
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json").content(body.formatted("""
                                {"programIds":[%d],"proposals":[{"name":"Proposed home","field":"INSTITUTION"},
                                  {"name":"Proposed host","field":"INSTITUTION"}]}
                                """.formatted(exchange))))
                .andExpect(status().isCreated());

        // A proposed Course needs a program as well as an institution
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json").content(body.formatted("""
                                {"institutionIds":[%d],"proposals":[{"name":"Proposed course","field":"TOPIC","typeId":%d}]}
                                """.formatted(tum, courseType))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Proposed course (Course) requires at least 1 program or position tag(s)"));
    }

    @Test
    void proposalKeepsTheChosenTypeWhichMustMatchTheField() throws Exception {
        User author = user("tag.typed.author");
        Long companyId = types.findByNameIgnoreCase("Company").orElseThrow().getId();
        String body = """
                {"title":"Typed proposal","content":"A proposal with a chosen type.",
                 "tagSelection":{"proposals":[{"name":"%s","field":"%s","typeId":%d}]}}
                """;

        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json").content(body.formatted("Typed company", "INSTITUTION", companyId)))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/admin/tags/proposals").with(TestAuth.admin(user("tag.typed.admin").getId())))
                .andExpect(jsonPath("$[?(@.name == 'Typed company')].type").value("Company"));

        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json").content(body.formatted("Wrong field", "TOPIC", companyId)))
                .andExpect(status().isBadRequest());
        assertThat(tags.findByNormalizedNameAndParentIsNull("wrong field")).isEmpty();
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

    private TagTypeDefinition type(TagField field) {
        return types.findByFieldAndActiveTrueOrderByNameAsc(field).get(0);
    }
}