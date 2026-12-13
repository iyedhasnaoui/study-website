package com.studywebsite.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** The file host serves signed files only: every other path is a 404 there, so the API is not reachable from it. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FileHostFilter extends OncePerRequestFilter {
    private final String filesHost;

    public FileHostFilter(@Value("${app.files.host:127.0.0.1}") String filesHost) {
        this.filesHost = filesHost;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean onFileHost = filesHost.equalsIgnoreCase(request.getServerName());
        if (onFileHost && !request.getRequestURI().startsWith("/files/") && !"OPTIONS".equals(request.getMethod())) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request, response);
    }
}
