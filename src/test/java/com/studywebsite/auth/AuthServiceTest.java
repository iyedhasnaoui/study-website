package com.studywebsite.auth;

import com.studywebsite.dto.auth.AuthResponse;
import com.studywebsite.dto.auth.LoginRequest;
import com.studywebsite.dto.auth.RegisterRequest;
import com.studywebsite.dto.auth.RegisterResponse;
import com.studywebsite.model.User;
import com.studywebsite.model.UserRole;
import com.studywebsite.model.UserRoleId;
import com.studywebsite.repository.UserRepository;
import com.studywebsite.repository.UserRoleRepository;
import com.studywebsite.service.auth.AuthService;
import com.studywebsite.service.auth.AuthTokenService;
import com.studywebsite.service.auth.DuplicateEmailException;
import com.studywebsite.service.auth.DuplicateUsernameException;
import com.studywebsite.service.auth.InvalidCredentialsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthTokenService authTokenService;
    @Mock private com.studywebsite.service.auth.EmailVerificationService emailVerificationService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode("not-a-real-user-password")).thenReturn("dummy-hash");
        authService = new AuthService(userRepository, passwordEncoder, authTokenService, emailVerificationService);
    }

    @Test
    void registerNormalizesDetailsAndRequestsVerificationWithoutCreatingAnAccount() {
        when(emailVerificationService.requestRegistration(any())).thenReturn(new RegisterResponse("Check your inbox"));

        RegisterResponse response = authService.register(
                new RegisterRequest(" Student.example ", " Student@Example.COM ", "correct-horse")
        );

        verify(emailVerificationService).requestRegistration(new RegisterRequest("Student.example", "student@example.com", "correct-horse"));
        assertThat(response.message()).isEqualTo("Check your inbox");
        org.mockito.Mockito.verifyNoInteractions(userRepository, authTokenService);
    }

    @Test
    void registerRejectsPasswordsExceedingBcryptByteLimit() {
        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("student", "student@example.com", "é".repeat(40))
        )).isInstanceOf(IllegalArgumentException.class);

        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void registerLimitsRepeatedRequestsForTheSameEmail() {
        when(emailVerificationService.requestRegistration(any())).thenReturn(new RegisterResponse("Check your inbox"));
        for (int i = 0; i < 5; i++) authService.register(new RegisterRequest("Student", "new@example.com", "correct-horse"));
        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Student", "new@example.com", "correct-horse")
        )).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        verify(emailVerificationService, org.mockito.Mockito.times(5)).requestRegistration(any());
    }

    @Test
    void loginReturnsBearerTokenForCorrectCredentials() {
        User user = userWithRole();
        when(userRepository.findByEmailIgnoreCase("student@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("correct-horse", "stored-hash")).thenReturn(true);
        when(authTokenService.issueAuthentication(user)).thenReturn(
                new AuthTokenService.IssuedToken("raw-token", Instant.parse("2030-01-01T00:00:00Z"), 50L)
        );

        AuthResponse response = authService.login(new LoginRequest("Student@Example.com", "correct-horse"));

        assertThat(response.accessToken()).isEqualTo("raw-token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.user().username()).isEqualTo("student");
        assertThat(response.user().roles()).containsExactly("USER");
    }

    @Test
    void loginUsesSamePublicErrorForUnknownEmailAndWrongPassword() {
        when(userRepository.findByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.matches("wrong-password", "dummy-hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(
                new LoginRequest("missing@example.com", "wrong-password")
        )).isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Invalid email or password");
    }

    private User userWithRole() {
        User user = new User();
        user.setId(10L);
        user.setUsername("student");
        user.setEmail("student@example.com");
        user.setPasswordHash("stored-hash");
        user.setJoinedAt(LocalDateTime.parse("2026-08-28T10:00:00"));

        UserRole role = UserRole.builder()
                .id(new UserRoleId(10L, "USER"))
                .user(user)
                .role("USER")
                .build();
        user.setUserRoles(new ArrayList<>());
        user.getUserRoles().add(role);
        return user;
    }
}
