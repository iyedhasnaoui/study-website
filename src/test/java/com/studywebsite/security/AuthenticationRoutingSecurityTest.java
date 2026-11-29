package com.studywebsite.security;

import com.studywebsite.dto.auth.RegisterResponse;
import com.studywebsite.service.auth.EmailVerificationService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.servlet.context-path=/routing-test",
        "spring.datasource.url=jdbc:h2:mem:routingsecurity;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
class AuthenticationRoutingSecurityTest {
    @LocalServerPort int port;
    @MockitoBean EmailVerificationService verification;

    @Test void realServletRoutingCannotBypassSourceBudgetWithEncodedPathOrForwardedHeader() throws Exception {
        when(verification.requestRegistration(any())).thenReturn(new RegisterResponse("Check your email"));
        HttpClient client = HttpClient.newHttpClient();
        {
            for (int i = 0; i < 20; i++) {
                assertThat(signup(client, "register", i)).isEqualTo(202);
            }
            assertThat(signup(client, "register", 20)).isEqualTo(429);
            assertThat(signup(client, "%72egister", 21)).isEqualTo(429);
        }
    }

    private int signup(HttpClient client, String path, int sequence) throws Exception {
        String body = "{\"username\":\"routing.user" + sequence + "\",\"email\":\"routing" + sequence
                + "@example.test\",\"password\":\"valid-registration-password\"}";
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/routing-test/api/auth/" + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .header("X-Forwarded-For", "198.51.100." + sequence)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
