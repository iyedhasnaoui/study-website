package com.studywebsite.controller;

import com.studywebsite.dto.auth.ApiErrorResponse;
import com.studywebsite.service.auth.AccountDeletionBlockedException;
import com.studywebsite.service.media.ForumAttachmentStorageException;
import com.studywebsite.service.media.InsufficientStorageException;
import com.studywebsite.service.media.MalwareDetectedException;
import com.studywebsite.service.media.ScannerUnavailableException;
import com.studywebsite.service.media.InvalidForumAttachmentException;
import com.studywebsite.service.media.InvalidForumContributionException;
import com.studywebsite.security.RateLimitExceededException;
import com.studywebsite.security.UnauthenticatedException;
import com.studywebsite.service.admin.ProtectedRoleException;
import org.springframework.security.access.AccessDeniedException;
import com.studywebsite.service.roadmap.InvalidRoadmapGraphException;
import com.studywebsite.service.roadmap.RoadmapAccessDeniedException;
import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(
            MethodArgumentNotValidException exception,
            HttpServletRequest request
    ) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage())
        );
        // Length limits carry a readable sentence ("... at most N characters"); clients show only the message.
        String message = fieldErrors.values().stream()
                .filter(error -> error.endsWith("characters"))
                .findFirst()
                .orElse("Request validation failed");
        return response(HttpStatus.BAD_REQUEST, message, request, fieldErrors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleMalformedJson(
            HttpMessageNotReadableException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.BAD_REQUEST, "Malformed JSON request", request, Map.of());
    }

    @ExceptionHandler(AccountDeletionBlockedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccountDeletionBlocked(
            AccountDeletionBlockedException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.CONFLICT, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler({InvalidForumAttachmentException.class, InvalidForumContributionException.class})
    public ResponseEntity<ApiErrorResponse> handleInvalidForumMedia(
            RuntimeException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.BAD_REQUEST, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(MalwareDetectedException.class)
    public ResponseEntity<ApiErrorResponse> handleMalware(
            MalwareDetectedException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(ScannerUnavailableException.class)
    public ResponseEntity<ApiErrorResponse> handleScannerUnavailable(
            ScannerUnavailableException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleOversizedUpload(
            MaxUploadSizeExceededException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.PAYLOAD_TOO_LARGE, "The upload is larger than the 200 MB request limit", request, Map.of());
    }

    @ExceptionHandler(UnauthenticatedException.class)
    public ResponseEntity<ApiErrorResponse> handleUnauthenticated(
            UnauthenticatedException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.UNAUTHORIZED, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(ProtectedRoleException.class)
    public ResponseEntity<ApiErrorResponse> handleProtectedRole(
            ProtectedRoleException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.FORBIDDEN, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(
            AccessDeniedException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.FORBIDDEN,
                "Your role does not allow this action", request, Map.of());
    }

    @ExceptionHandler(RoadmapAccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleRoadmapAccessDenied(
            RoadmapAccessDeniedException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.FORBIDDEN, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(com.studywebsite.service.vote.VoteRefusedException.class)
    public ResponseEntity<ApiErrorResponse> handleVoteRefused(
            com.studywebsite.service.vote.VoteRefusedException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.FORBIDDEN, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(InvalidRoadmapGraphException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidRoadmapGraph(
            InvalidRoadmapGraphException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.BAD_REQUEST, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(
            EntityNotFoundException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.NOT_FOUND, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidRequest(
            IllegalArgumentException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.BAD_REQUEST, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleRateLimit(
            RateLimitExceededException exception,
            HttpServletRequest request
    ) {
        ResponseEntity<ApiErrorResponse> response =
                response(HttpStatus.TOO_MANY_REQUESTS, exception.getMessage(), request, Map.of());
        return ResponseEntity.status(response.getStatusCode())
                .header(org.springframework.http.HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfterSeconds()))
                .body(response.getBody());
    }

    /** Someone else changed the same content concurrently (optimistic lock); the client should reload. */
    @ExceptionHandler(org.springframework.orm.ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiErrorResponse> handleConcurrentChange(
            org.springframework.orm.ObjectOptimisticLockingFailureException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.CONFLICT, "This content changed while you were working on it. Reload and try again.",
                request, Map.of());
    }

    @ExceptionHandler(InsufficientStorageException.class)
    public ResponseEntity<ApiErrorResponse> handleInsufficientStorage(
            InsufficientStorageException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.INSUFFICIENT_STORAGE, exception.getMessage(), request, Map.of());
    }

    @ExceptionHandler(ForumAttachmentStorageException.class)
    public ResponseEntity<ApiErrorResponse> handleStorageFailure(
            ForumAttachmentStorageException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "The media file could not be processed", request, Map.of());
    }

    private ResponseEntity<ApiErrorResponse> response(
            HttpStatus status,
            String message,
            HttpServletRequest request,
            Map<String, String> fieldErrors
    ) {
        ApiErrorResponse body = new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                request.getRequestURI(),
                fieldErrors
        );
        return ResponseEntity.status(status).body(body);
    }
}
