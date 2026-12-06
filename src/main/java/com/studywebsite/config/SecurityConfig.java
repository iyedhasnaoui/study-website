package com.studywebsite.config;

import com.studywebsite.security.DevRoleOverrideFilter;
import com.studywebsite.security.KeycloakRealmRoleConverter;
import com.studywebsite.security.LocalUserProvisioningFilter;
import com.studywebsite.security.MultipartAdmissionFilter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            KeycloakRealmRoleConverter realmRoleConverter,
            LocalUserProvisioningFilter localUserProvisioningFilter,
            ObjectProvider<DevRoleOverrideFilter> devRoleOverrideFilterProvider,
            @Value("${app.upload.max-concurrent-requests:4}") int maxConcurrentUploads
    ) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/error").permitAll()

                        // User management is ADMIN-only, enforced again on each method.
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")

                        .requestMatchers("/api/users/me").authenticated()

                        // Reading is open; every write needs an account, and the role is then
                        // checked per action by @PreAuthorize on the controller methods.
                        .requestMatchers(HttpMethod.POST, "/api/**").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/**").authenticated()
                        .requestMatchers(HttpMethod.PATCH, "/api/**").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/**").authenticated()

                        // Signed file links are only handed to signed-in users.
                        .requestMatchers(HttpMethod.GET, "/api/learning-materials/*/file-access",
                                "/api/forum/attachments/*/file-access").authenticated()

                        .requestMatchers("/api/**").permitAll()
                        .anyRequest().permitAll()
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(realmRoleConverter))
                )
                // Runs before authorization so that the local user id and role are already
                // attached when access rules and @PreAuthorize are evaluated.
                .addFilterBefore(localUserProvisioningFilter, AuthorizationFilter.class)
                // After authorization: only callers allowed to upload can occupy an upload slot.
                .addFilterAfter(new MultipartAdmissionFilter(maxConcurrentUploads), AuthorizationFilter.class);
        DevRoleOverrideFilter devRoleOverrideFilter = devRoleOverrideFilterProvider.getIfAvailable();
        if (devRoleOverrideFilter != null) {
            http.addFilterAfter(devRoleOverrideFilter, BearerTokenAuthenticationFilter.class);
        }

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:http://localhost:5173,http://127.0.0.1:5173}") List<String> allowedOrigins
    ) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins.stream().map(String::trim).filter(o -> !o.isEmpty()).toList());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"));
        config.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "X-Requested-With",
                "Accept",
                "Origin",
                "X-Dev-Role",
                "x-user-id"
        ));
        config.setExposedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
