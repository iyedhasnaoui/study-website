package com.studywebsite.controller;

import com.studywebsite.config.SecurityConfig;
import com.studywebsite.model.User;
import com.studywebsite.model.UserRole;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.UserRoleRepository;
import com.studywebsite.security.BearerTokenAuthenticationFilter;
import com.studywebsite.service.AdminGuard;
import com.studywebsite.service.auth.AuthTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = DevController.class, properties = "spring.docker.compose.enabled=false")
@ActiveProfiles("dev")
@Import({SecurityConfig.class, BearerTokenAuthenticationFilter.class, AdminGuard.class})
class DevControllerSecurityTest {
    @Autowired private MockMvc mockMvc;
    @MockitoBean private UserRepository userRepository;
    @MockitoBean private UserRoleRepository userRoleRepository;
    @MockitoBean private AuthTokenService authTokenService;

    @Test
    void anonymousCannotPromoteEvenWithSpoofedIdentityHeader() throws Exception {
        mockMvc.perform(post("/api/dev/promote/2").header("X-User-Id", "1"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(userRepository, userRoleRepository);
    }

    @Test
    void invalidBearerCannotPromote() throws Exception {
        when(authTokenService.authenticate("invalid")).thenReturn(Optional.empty());
        mockMvc.perform(post("/api/dev/promote/2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(userRepository, userRoleRepository);
    }

    @Test
    void regularUserCannotPromote() throws Exception {
        authenticate(Set.of("USER"));
        performPromotion().andExpect(status().isForbidden());
        verifyNoInteractions(userRepository, userRoleRepository);
    }

    @Test
    void administratorCanPromoteAndRepeatedRequestsDoNotDuplicateRole() throws Exception {
        authenticate(Set.of("ADMIN"));
        when(userRoleRepository.existsByIdUserIdAndIdRoleIgnoreCase(1L, "ADMIN")).thenReturn(true);
        User target = new User();
        target.setId(2L);
        target.setUsername("student");
        when(userRepository.findById(2L)).thenReturn(Optional.of(target));
        UserRole adminRole = UserRole.builder().user(target).role("ADMIN").build();
        when(userRoleRepository.findByUser_Id(2L)).thenReturn(List.of()).thenReturn(List.of(adminRole));

        performPromotion().andExpect(status().isOk())
                .andExpect(content().string("User 2 (student) promoted to ADMIN"));
        performPromotion().andExpect(status().isOk());
        verify(userRoleRepository, times(1)).save(any(UserRole.class));
    }

    @Test
    void controllerRechecksDatabaseRoleBeforeLookingUpTarget() throws Exception {
        authenticate(Set.of("ADMIN"));
        when(userRoleRepository.existsByIdUserIdAndIdRoleIgnoreCase(1L, "ADMIN")).thenReturn(false);
        performPromotion().andExpect(status().isForbidden());
        verifyNoInteractions(userRepository);
        verify(userRoleRepository, never()).save(any(UserRole.class));
    }

    @Test
    void productionProfileDoesNotRegisterDevelopmentController() {
        new ApplicationContextRunner()
                .withPropertyValues("spring.profiles.active=prod")
                .withUserConfiguration(DevController.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(DevController.class);
                });
    }

    private void authenticate(Set<String> roles) {
        when(authTokenService.authenticate("test-token")).thenReturn(Optional.of(
                new AuthTokenService.AuthenticatedSession(10L, 1L, "caller", "caller@example.com", roles)));
    }

    private org.springframework.test.web.servlet.ResultActions performPromotion() throws Exception {
        return mockMvc.perform(post("/api/dev/promote/2")
                .header(HttpHeaders.AUTHORIZATION, "Bearer test-token"));
    }
}
