package com.studywebsite.service.auth;

import com.studywebsite.dto.auth.AuthResponse;
import com.studywebsite.dto.auth.AuthenticatedUserResponse;
import com.studywebsite.dto.auth.LoginRequest;
import com.studywebsite.dto.auth.RegisterRequest;
import com.studywebsite.dto.auth.RegisterResponse;
import com.studywebsite.model.User;
import com.studywebsite.model.UserRole;
import com.studywebsite.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthTokenService authTokenService;
    private final String dummyPasswordHash;
    private final EmailVerificationService emailVerificationService;
    private final com.studywebsite.security.RequestLimits limits = new com.studywebsite.security.RequestLimits();

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthTokenService authTokenService,
            EmailVerificationService emailVerificationService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authTokenService = authTokenService;
        this.emailVerificationService = emailVerificationService;
        this.dummyPasswordHash = passwordEncoder.encode("not-a-real-user-password");
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        String username = normalizeUsername(request.username());
        String email = normalizeEmail(request.email());

        limits.check("register:" + email, 5, java.time.Duration.ofHours(1));
        validatePasswordBytes(request.password());

        return emailVerificationService.requestRegistration(new RegisterRequest(username, email, request.password()));
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        return login(request, "internal");
    }

    @Transactional
    public AuthResponse login(LoginRequest request, String sourceAddress) {
        String email = normalizeEmail(request.email());
        // Keep account attempts isolated by trusted transport source, never forwarded headers.
        limits.check("login:" + sourceAddress + ":" + email, 10, java.time.Duration.ofMinutes(15));
        validatePasswordBytes(request.password());
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);

        if (user == null) {
            passwordEncoder.matches(request.password(), dummyPasswordHash);
            throw new InvalidCredentialsException();
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        if (Boolean.TRUE.equals(user.getBanned())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account has been banned");
        }

        AuthTokenService.IssuedToken token = authTokenService.issueAuthentication(user);
        Set<String> roles = user.getUserRoles().stream()
                .map(UserRole::getRole)
                .collect(Collectors.toUnmodifiableSet());

        return new AuthResponse(
                token.value(),
                "Bearer",
                token.expiresAt(),
                toResponse(user, roles)
        );
    }

    @Transactional
    public void logout(Long sessionId) {
        authTokenService.invalidateAuthentication(sessionId);
    }

    private String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private void validatePasswordBytes(String password) {
        if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must contain at most 72 UTF-8 bytes");
        }
    }

    private String normalizeUsername(String username) {
        return username.strip();
    }

    private AuthenticatedUserResponse toResponse(User user, Set<String> roles) {
        return new AuthenticatedUserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                Set.copyOf(roles),
                user.getJoinedAt()
        );
    }
}
