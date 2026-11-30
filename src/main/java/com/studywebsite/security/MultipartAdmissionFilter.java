package com.studywebsite.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Semaphore;

/**
 * Bounds how many multipart (upload) requests one instance processes at once, so concurrent uploads
 * cannot exhaust temporary disk or memory while the servlet container spools request bodies.
 *
 * <p>It is installed in the security chain after authorization (see SecurityConfig): callers who are
 * not allowed to upload are rejected before they can occupy a slot. Multipart bodies are parsed later,
 * by the DispatcherServlet, so admission still happens before any temporary file is written.
 * It deliberately is not a Spring bean, which would also register it as a plain servlet filter.
 */
public class MultipartAdmissionFilter extends OncePerRequestFilter {

    public static final int MIN_CONCURRENT = 1;
    public static final int MAX_CONCURRENT = 32;

    private final Semaphore slots;

    public MultipartAdmissionFilter(int maxConcurrentRequests) {
        if (maxConcurrentRequests < MIN_CONCURRENT || maxConcurrentRequests > MAX_CONCURRENT) {
            throw new IllegalArgumentException("app.upload.max-concurrent-requests must be between "
                    + MIN_CONCURRENT + " and " + MAX_CONCURRENT);
        }
        this.slots = new Semaphore(maxConcurrentRequests);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String type = request.getContentType();
        return type == null || !type.toLowerCase(Locale.ROOT).startsWith("multipart/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!slots.tryAcquire()) {
            response.setStatus(429);
            response.setHeader("Retry-After", "5");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"status\":429,\"error\":\"Too Many Requests\","
                    + "\"message\":\"Uploads are busy. Please try again in a few seconds.\"}");
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            slots.release();
        }
    }
}
