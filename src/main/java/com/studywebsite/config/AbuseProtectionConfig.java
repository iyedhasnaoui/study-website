package com.studywebsite.config;
import com.studywebsite.security.AuthenticationAbuseFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
@Configuration
@RequiredArgsConstructor
public class AbuseProtectionConfig implements WebMvcConfigurer {
    private final AuthenticationAbuseFilter authenticationLimits;
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authenticationLimits);
    }
}
