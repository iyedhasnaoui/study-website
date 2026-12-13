package com.studywebsite.security;

import com.studywebsite.model.User;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Write budgets are applied to real requests and reported as 429 with Retry-After. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:writeratelimitdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false",
        "app.rate-limit.posts-per-hour=2"
})
@AutoConfigureMockMvc
class WriteRateLimitIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @MockitoBean JwtDecoder decoder;

    @Test
    void postsBeyondTheHourlyBudgetAreRefusedPerUser() throws Exception {
        Long author = user().getId();
        Long other = user().getId();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author))
                            .contentType("application/json").content(postBody()))
                    .andExpect(status().isCreated());
        }
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author))
                        .contentType("application/json").content(postBody()))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").value("Too many submissions. Please try again later."));

        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(other))
                        .contentType("application/json").content(postBody()))
                .andExpect(status().isCreated());
    }

    /** A valid post proposing its own new institution tag (no type minimums), so every request can succeed on its own merits. */
    private static String postBody() {
        String tag = "{\"name\":\"Rate limit institution " + UUID.randomUUID() + "\",\"field\":\"INSTITUTION\"}";
        return "{\"title\":\"Rate limited post\",\"content\":\"A body for the rate limit test.\","
                + "\"tagSelection\":{\"proposals\":[" + tag + "]}}";
    }

    private User user() {
        String name = "ratelimit." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
