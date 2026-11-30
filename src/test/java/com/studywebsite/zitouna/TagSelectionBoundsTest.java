package com.studywebsite.zitouna;

import com.studywebsite.dto.TagSelectionDto;
import com.studywebsite.model.User;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.ZitounaTagRepository;
import com.studywebsite.service.TagService;
import com.studywebsite.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** One contribution cannot attach or propose an unbounded number of tags. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:tagboundsdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never",
        "spring.docker.compose.enabled=false"
})
@AutoConfigureMockMvc
class TagSelectionBoundsTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired ZitounaTagRepository tags;
    @Autowired TagService tagService;
    @MockitoBean JwtDecoder decoder;

    @Test
    void oversizedProposalBatchIsRejectedWithoutCreatingAnyTag() throws Exception {
        User author = user();
        long before = tags.count();
        String proposals = IntStream.range(0, 21)
                .mapToObj(i -> "{\"name\":\"Bulk " + UUID.randomUUID() + "\",\"field\":\"INSTITUTION\"}")
                .collect(Collectors.joining(","));

        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("{\"title\":\"Bulk\",\"content\":\"Too many proposals\",\"tagSelection\":{\"proposals\":[" + proposals + "]}}"))
                .andExpect(status().isBadRequest());

        assertThat(tags.count()).isEqualTo(before);
    }

    @Test
    void oversizedIdListsAndLegacyTagListsAreRejectedByValidation() throws Exception {
        User author = user();
        String ids = LongStream.rangeClosed(1, 65).mapToObj(Long::toString).collect(Collectors.joining(","));
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("{\"title\":\"Ids\",\"content\":\"Too many ids\",\"tagSelection\":{\"topicIds\":[" + ids + "]}}"))
                .andExpect(status().isBadRequest());

        String names = IntStream.range(0, 65).mapToObj(i -> "\"legacy" + i + "\"").collect(Collectors.joining(","));
        mvc.perform(post("/api/forum/posts").with(TestAuth.contributor(author.getId()))
                        .contentType("application/json")
                        .content("{\"title\":\"Legacy\",\"content\":\"Too many names\",\"tags\":[" + names + "]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void combinedSelectionAboveTheLimitIsRejectedInTheServiceForUnvalidatedCallers() {
        TagSelectionDto selection = TagSelectionDto.builder()
                .institutionIds(LongStream.rangeClosed(1, 40).boxed().toList())
                .topicIds(LongStream.rangeClosed(41, 80).boxed().toList())
                .build();
        long before = tags.count();

        assertThatThrownBy(() -> tagService.resolveSelection(selection, List.of(), user().getId()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("64");
        assertThatThrownBy(() -> tagService.resolveSelection(null, List.of("x".repeat(121)), user().getId()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(tags.count()).isEqualTo(before);
    }

    private User user() {
        String name = "bounds." + UUID.randomUUID().toString().substring(0, 8);
        return users.saveAndFlush(User.builder().username(name).email(name + "@example.test")
                .passwordHash("external").build());
    }
}
