package com.studywebsite.service.auth;

public record VerificationMailRequested(String email, String token) {
    @Override public String toString() { return "VerificationMailRequested[redacted]"; }
}
