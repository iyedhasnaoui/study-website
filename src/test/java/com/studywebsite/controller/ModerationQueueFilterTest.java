package com.studywebsite.controller;

import com.studywebsite.dto.zitouna.ZitounaDtos;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.TagField;
import com.studywebsite.model.User;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import com.studywebsite.service.TagService;
import com.studywebsite.service.admin.KeycloakAdminClient;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:queuefilterdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
@Transactional
class ModerationQueueFilterTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private RoadmapRepository roadmapRepository;
    @Autowired private ZitounaTagRepository tagRepository;
    @Autowired private TagService tagService;
    @MockitoBean private JwtDecoder jwtDecoder;
    @MockitoBean private KeycloakAdminClient keycloakAdminClient;

    private Long adminId;
    private Long parentTagId;
    private Long childTagId;

    @BeforeEach
    void setUp() {
        adminId = createUser("qf.admin");
        Long authorId = createUser("qf.author");
        parentTagId = tagService.propose(new ZitounaDtos.TagProposalRequest("Analysis", TagField.TOPIC, null), authorId).id();
        // A subtopic can only be proposed under an approved parent.
        Long topicTypeId = tagRepository.findById(parentTagId).orElseThrow().getType().getId();
        tagService.approve(parentTagId, new ZitounaDtos.TagDecisionRequest(topicTypeId, null, null));
        childTagId = tagService.propose(new ZitounaDtos.TagProposalRequest("Limits", TagField.SUBTOPIC, parentTagId), authorId).id();

        Roadmap tagged = roadmap("Calculus path", "Series and sequences", authorId);
        tagged.getTags().add(tagRepository.findById(childTagId).orElseThrow());
        roadmapRepository.saveAndFlush(tagged);
        roadmapRepository.saveAndFlush(roadmap("Algebra path", "Matrices", authorId));
    }

    @Test
    void filtersByArea() throws Exception {
        queue("areas", "ROADMAP").andExpect(jsonPath("$.length()").value(2));
        queue("areas", "FORUM,LEARNING_MATERIAL").andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void filtersByTagIncludingParentTags() throws Exception {
        for (Long tagId : java.util.List.of(childTagId, parentTagId)) {
            queue("tagIds", tagId.toString())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].title").value("Calculus path"));
        }
    }

    @Test
    void searchesTitleDescriptionAndTagNames() throws Exception {
        for (String query : java.util.List.of("ALGEBRA", "matri")) {
            queue("q", query)
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].title").value("Algebra path"));
        }
        queue("q", "limits")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].title").value("Calculus path"));
    }

    @Test
    void combinesFiltersBeforePaginating() throws Exception {
        mockMvc.perform(get("/api/admin/moderation").with(TestAuth.admin(adminId))
                        .param("q", "path").param("areas", "ROADMAP").param("tagIds", parentTagId.toString())
                        .param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content[0].title").value("Calculus path"));
    }

    private ResultActions queue(String name, String value) throws Exception {
        return mockMvc.perform(get("/api/admin/moderation").with(TestAuth.admin(adminId)).param(name, value))
                .andExpect(status().isOk());
    }

    private Roadmap roadmap(String title, String description, Long authorId) {
        Roadmap roadmap = new Roadmap();
        roadmap.setTitle(title);
        roadmap.setDescription(description);
        roadmap.setAuthor(userRepository.findById(authorId).orElseThrow());
        roadmap.setModerationStatus(ModerationStatus.PENDING);
        return roadmap;
    }

    private Long createUser(String username) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "@example.com");
        user.setPasswordHash("external");
        user.setKeycloakId("kc-" + username);
        user.setBanned(false);
        return userRepository.saveAndFlush(user).getId();
    }
}
