package com.studywebsite.controller.auth;

import com.studywebsite.dto.auth.AuthResponse;
import com.studywebsite.dto.auth.LoginRequest;
import com.studywebsite.dto.auth.RegisterRequest;
import com.studywebsite.dto.auth.RegisterResponse;
import com.studywebsite.security.AuthenticatedUserPrincipal;
import com.studywebsite.service.auth.AuthService;
import com.studywebsite.service.auth.EmailVerificationService;
import com.studywebsite.dto.auth.VerifyEmailRequest;
import com.studywebsite.dto.auth.VerifyEmailResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final EmailVerificationService emailVerificationService;

    public AuthController(AuthService authService, EmailVerificationService emailVerificationService) {
        this.authService = authService;
        this.emailVerificationService = emailVerificationService;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        RegisterResponse response = authService.register(request);
        return ResponseEntity.accepted().body(response);
    }

    @PostMapping("/verify-email")
    public ResponseEntity<VerifyEmailResponse> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        try {
            return ResponseEntity.ok(emailVerificationService.verify(request));
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            return ResponseEntity.status(409).body(new VerifyEmailResponse(
                    "Account details changed while verifying. Please register for a new link.", false));
        }
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request,
            jakarta.servlet.http.HttpServletRequest servletRequest) {
        return ResponseEntity.ok(authService.login(request, servletRequest.getRemoteAddr()));
    }

    @DeleteMapping("/session")
    public ResponseEntity<Void> logout(
            @AuthenticationPrincipal AuthenticatedUserPrincipal principal
    ) {
        authService.logout(principal.sessionId());
        return ResponseEntity.noContent().build();
    }
}
