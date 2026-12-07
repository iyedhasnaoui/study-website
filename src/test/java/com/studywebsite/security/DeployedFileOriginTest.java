package com.studywebsite.security;

import com.studywebsite.service.files.FileUrlSigner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shipped application.properties reading a deployment's .env file, on a real Tomcat behind a
 * (simulated) TLS proxy: signed links use the public files origin, and forwarded scheme and host are honoured.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        args = {"--spring.config.location=file:src/main/resources/application.properties",
                "--APP_ENV_FILE=src/test/resources/deployment.env"},
        properties = {
                "SPRING_DATASOURCE_URL=jdbc:h2:mem:deployedorigin;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.sql.init.mode=never"
        })
class DeployedFileOriginTest {
    @LocalServerPort int port;
    @Autowired FileUrlSigner signer;
    @MockitoBean JwtDecoder decoder;

    @Test
    void signedLinksUseThePublicFilesOrigin() {
        String url = signer.url(FileUrlSigner.THUMB, 4, FileUrlSigner.INLINE, Instant.now().plusSeconds(60));
        assertThat(url).startsWith("https://files.cloud.example/files/thumb/4?d=inline&exp=");
    }

    @Test
    void theBearerChallengeUsesTheForwardedScheme() throws Exception {
        HttpResponse<String> response = send("app.cloud.example", "/api/learning-materials/5/file-access", "GET");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(
                header -> assertThat(header).contains("https://app.cloud.example"));
    }

    @Test
    void theFileHostServesOnlyFilesAndAllowsTheApplicationOrigin() throws Exception {
        // A validly signed link to a missing record: 404 from the file controller, 403 once tampered with.
        String link = signer.url(FileUrlSigner.MATERIAL, 999, FileUrlSigner.INLINE, Instant.now().plusSeconds(60));
        String path = link.substring("https://files.cloud.example".length());

        HttpResponse<String> found = send("files.cloud.example", path, "GET");
        assertThat(found.statusCode()).isEqualTo(404);
        assertThat(found.headers().firstValue("Access-Control-Allow-Origin")).hasValue("https://app.cloud.example");
        assertThat(send("files.cloud.example", path + "x", "GET").statusCode()).isEqualTo(403);
        assertThat(send("files.cloud.example", "/api/tags", "GET").statusCode()).isEqualTo(404);
        assertThat(send("app.cloud.example", path + "x", "GET").statusCode()).isEqualTo(404);

        HttpResponse<String> preflight = send("files.cloud.example", path, "OPTIONS");
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).hasValue("https://app.cloud.example");
    }

    private HttpResponse<String> send(String forwardedHost, String path, String method) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", forwardedHost)
                .header("Origin", "https://app.cloud.example");
        if ("OPTIONS".equals(method)) request.header("Access-Control-Request-Method", "GET");
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
