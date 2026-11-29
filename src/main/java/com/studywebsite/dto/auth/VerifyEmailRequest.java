package com.studywebsite.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record VerifyEmailRequest(
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{43}$", message = "Invalid verification link") String token,
        @NotBlank @Size(max = 72) String password
) {
    @Override public String toString() { return "VerifyEmailRequest[redacted]"; }
}
