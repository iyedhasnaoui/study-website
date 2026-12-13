package com.studywebsite.zitouna;

import com.studywebsite.model.TagField;
import com.studywebsite.model.TagStatus;
import com.studywebsite.model.User;
import com.studywebsite.model.ZitounaTag;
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

import java.util.Locale;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Public tag listing must not reveal other users' proposals, rejected tags, or moderation reasons. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:tagprivacydb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.open-in-view=false",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class TagPrivacyIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private TagTypeDefinitionRepository types;
    @Autowired private ZitounaTagRepository tags;
    @MockitoBean private JwtDecoder jwtDecoder;

    @Test
    void anonymousCallersSeeOnlyApprovedTagsWithoutReasons() throws Exception {
        User owner = user();
        ZitounaTag approved = tag("Approved " + suffix(), TagStatus.APPROVED, owner, "internal approval note");
        ZitounaTag proposed = tag("Proposed " + suffix(), TagStatus.PROPOSED, owner, null);
        ZitounaTag rejected = tag("Rejected " + suffix(), TagStatus.REJECTED, owner, "secret rejection reason");

        mvc.perform(get("/api/tags"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem(approved.getName())))
                .andExpect(content().string(not(containsString("internal approval note"))));

        for (TagStatus hidden : new TagStatus[]{TagStatus.PROPOSED, TagStatus.REJECTED}) {
            mvc.perform(get("/api/tags").param("status", hidden.name()))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString(proposed.getName()))))
                    .andExpect(content().string(not(containsString(rejected.getName()))))
                    .andExpect(content().string(not(containsString("secret rejection reason"))));
        }
    }

    @Test
    void signedInUsersSeeOnlyTheirOwnProposalsAndNeverRejectedTags() throws Exception {
        User owner = user();
        User other = user();
        ZitounaTag mine = tag("Mine " + suffix(), TagStatus.PROPOSED, owner, null);
        ZitounaTag theirs = tag("Theirs " + suffix(), TagStatus.PROPOSED, other, null);
        ZitounaTag myRejected = tag("My rejected " + suffix(), TagStatus.REJECTED, owner, "secret rejection reason");

        mvc.perform(get("/api/tags").param("status", "PROPOSED").with(TestAuth.contributor(owner.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem(mine.getName())))
                .andExpect(content().string(not(containsString(theirs.getName()))));

        mvc.perform(get("/api/tags").param("status", "REJECTED").with(TestAuth.contributor(owner.getId())))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(myRejected.getName()))))
                .andExpect(content().string(not(containsString("secret rejection reason"))));
    }

    @Test
    void administratorsKeepTheFullListingIncludingReasons() throws Exception {
        User owner = user();
        User admin = user();
        ZitounaTag rejected = tag("Admin visible " + suffix(), TagStatus.REJECTED, owner, "visible to admins");

        mvc.perform(get("/api/tags").param("status", "REJECTED").with(TestAuth.admin(admin.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem(rejected.getName())))
                .andExpect(jsonPath("$[*].decisionReason", hasItem("visible to admins")));

        mvc.perform(get("/api/admin/tags/proposals").with(TestAuth.contributor(owner.getId())))
                .andExpect(status().isForbidden());
    }

    private ZitounaTag tag(String name, TagStatus status, User proposer, String reason) {
        return tags.saveAndFlush(ZitounaTag.builder()
                .name(name)
                .normalizedName(name.toLowerCase(Locale.ROOT))
                .type(types.findByFieldAndActiveTrueOrderByNameAsc(TagField.TOPIC).get(0))
                .status(status)
                .proposedBy(proposer)
                .decisionReason(reason)
                .build());
    }

    private User user() {
        String username = "tag.privacy." + suffix();
        return users.saveAndFlush(User.builder()
                .username(username)
                .email(username + "@example.test")
                .passwordHash("external")
                .build());
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
