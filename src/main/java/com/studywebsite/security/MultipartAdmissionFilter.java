package com.studywebsite.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Admit multipart requests before servlet parsing can spool temporary files. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class MultipartAdmissionFilter extends OncePerRequestFilter {
    private final Semaphore slots;
    public MultipartAdmissionFilter(@Value("${app.upload.max-concurrent-requests:4}") int maximum) {
        if (maximum < 1 || maximum > 32) throw new IllegalArgumentException("Upload concurrency must be 1..32");
        slots = new Semaphore(maximum);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String type = request.getContentType();
        if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("multipart/")) {
            chain.doFilter(request, response);
            return;
        }
        if (!slots.tryAcquire()) {
            response.setStatus(429);
            response.setHeader("Retry-After", "5");
            response.setContentType("application/json");
            response.getWriter().write("{\"message\":\"Uploads are busy. Please try again shortly.\"}");
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            slots.release();
        }
    }
}
