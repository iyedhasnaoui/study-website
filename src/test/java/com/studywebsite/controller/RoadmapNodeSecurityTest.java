package com.studywebsite.controller;

import com.studywebsite.config.SecurityConfig;
import com.studywebsite.model.ModerationStatus;
import com.studywebsite.model.Roadmap;
import com.studywebsite.model.RoadmapNode;
import com.studywebsite.repository.RoadmapRepository;
import com.studywebsite.repository.RoadmapNodeRepository;
import com.studywebsite.security.BearerTokenAuthenticationFilter;
import com.studywebsite.service.RoadmapService;
import com.studywebsite.service.RoadmapNodeService;
import com.studywebsite.service.auth.AuthTokenService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {RoadmapController.class, RoadmapNodeController.class},
        properties = "spring.docker.compose.enabled=false")
@Import({SecurityConfig.class, BearerTokenAuthenticationFilter.class,
        RoadmapService.class, RoadmapNodeService.class})
class RoadmapNodeSecurityTest {
    private static final String ROADMAP_URL = "/api/roadmaps/1";
    private static final String NODES_URL = ROADMAP_URL + "/nodes";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private RoadmapRepository roadmapRepository;
    @MockitoBean private RoadmapNodeRepository nodeRepository;
    @MockitoBean private AuthTokenService authTokenService;

    @ParameterizedTest(name = "endpoint={0}, moderation={1}")
    @MethodSource("publicReads")
    void allPublicReadsFollowSamePublicationPolicy(String endpoint, ModerationStatus moderation) throws Exception {
        stubRoadmap(moderation);
        if (moderation == null || moderation == ModerationStatus.APPROVED) {
            String nodePath = endpoint.equals(ROADMAP_URL) ? "$.nodes[0]"
                    : endpoint.equals(NODES_URL) ? "$[0]" : "$";
            mockMvc.perform(get(endpoint))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath(nodePath + ".id").value(7))
                    .andExpect(jsonPath(nodePath + ".roadmapId").value(1))
                    .andExpect(jsonPath(nodePath + ".title").value("First step"))
                    .andExpect(jsonPath(nodePath + ".content").value("Step content"))
                    .andExpect(jsonPath(nodePath + ".orderIndex").value(0))
                    .andExpect(jsonPath(nodePath + ".childSteps").isEmpty());
        } else {
            mockMvc.perform(get(endpoint)).andExpect(status().isNotFound());
            verifyNoInteractions(nodeRepository);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {NODES_URL, NODES_URL + "/7"})
    void missingRoadmapIsNotFoundBeforeQueryingNodes(String endpoint) throws Exception {
        when(roadmapRepository.findById(1L)).thenReturn(Optional.empty());
        mockMvc.perform(get(endpoint)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Roadmap entity not found"));
        verifyNoInteractions(nodeRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"USER", "ADMIN"})
    void signingInDoesNotBypassPublicationChecks(String role) throws Exception {
        stubRoadmap(ModerationStatus.PENDING);
        mockMvc.perform(get(NODES_URL).with(user("viewer").roles(role)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(NODES_URL + "/7").with(user("viewer").roles(role)))
                .andExpect(status().isNotFound());
        verifyNoInteractions(nodeRepository);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void nodeMustStillBelongToRequestedRoadmap(boolean orphaned) throws Exception {
        stubRoadmap(ModerationStatus.APPROVED);
        RoadmapNode node = new RoadmapNode();
        if (!orphaned) {
            Roadmap other = new Roadmap();
            other.setId(2L);
            node.setRoadmap(other);
        }
        when(nodeRepository.findById(7L)).thenReturn(Optional.of(node));
        mockMvc.perform(get(NODES_URL + "/7")).andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {NODES_URL, NODES_URL + "/7"})
    void rejectionHidesPreviouslyApprovedNodes(String endpoint) throws Exception {
        Roadmap roadmap = stubRoadmap(ModerationStatus.APPROVED);
        mockMvc.perform(get(endpoint)).andExpect(status().isOk());
        clearInvocations(nodeRepository);
        roadmap.setModerationStatus(ModerationStatus.REJECTED);
        mockMvc.perform(get(endpoint)).andExpect(status().isNotFound());
        verifyNoInteractions(nodeRepository);
    }

    private Roadmap stubRoadmap(ModerationStatus moderation) {
        Roadmap roadmap = new Roadmap();
        roadmap.setId(1L);
        roadmap.setTitle("Study plan");
        roadmap.setModerationStatus(moderation);
        RoadmapNode node = new RoadmapNode();
        node.setId(7L);
        node.setRoadmap(roadmap);
        node.setTitle("First step");
        node.setContent("Step content");
        node.setOrderIndex(0);
        when(roadmapRepository.findById(1L)).thenReturn(Optional.of(roadmap));
        when(nodeRepository.findById(7L)).thenReturn(Optional.of(node));
        when(nodeRepository.findByRoadmap_IdOrderByOrderIndexAscIdAsc(eq(1L), any(org.springframework.data.domain.Pageable.class))).thenReturn(List.of(node));
        return roadmap;
    }

    private static Stream<Arguments> publicReads() {
        return Stream.of(ROADMAP_URL, NODES_URL, NODES_URL + "/7").flatMap(endpoint ->
                Stream.concat(Stream.<ModerationStatus>of((ModerationStatus) null),
                                Arrays.stream(ModerationStatus.values()))
                        .map(moderation -> Arguments.of(endpoint, moderation)));
    }
}
