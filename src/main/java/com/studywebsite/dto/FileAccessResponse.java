package com.studywebsite.dto;

import java.time.Instant;

/** A signed, short-lived link to a file. downloadUrl is only present when the file may be downloaded. */
public record FileAccessResponse(String url, String downloadUrl, Instant expiresAt) {
}
