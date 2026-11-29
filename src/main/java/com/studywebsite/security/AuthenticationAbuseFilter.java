package com.studywebsite.security;

import com.studywebsite.controller.auth.AuthController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/** Handler matching makes equivalent accepted URLs share the same budget. */
@Component
public class AuthenticationAbuseFilter implements HandlerInterceptor {
    private final RequestLimits limits = new RequestLimits();
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method && AuthController.class.isAssignableFrom(method.getBeanType())
                && "POST".equals(request.getMethod())) {
            String action = method.getMethod().getName();
            if (action.equals("register") || action.equals("login") || action.equals("verifyEmail")) {
                boolean register = action.equals("register");
                try {
                    limits.check(action + ":" + request.getRemoteAddr(), register ? 20 : 60,
                            register ? Duration.ofHours(1) : Duration.ofMinutes(1));
                } catch (org.springframework.web.server.ResponseStatusException exception) {
                    response.setHeader("Retry-After", register ? "3600" : "60");
                    throw exception;
                }
            }
        }
        return true;
    }
}
