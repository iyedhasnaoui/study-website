package com.studywebsite.auth;

import com.studywebsite.dto.auth.RegisterRequest;
import com.studywebsite.model.*;
import com.studywebsite.repository.*;
import com.studywebsite.service.auth.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:verificationdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
class EmailVerificationIntegrationTest {
    private static final String PASSWORD = "correct-horse";
    private static final Pattern LINK = Pattern.compile("/#verify-email\\?token=([A-Za-z0-9_-]{43})");
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired UserRoleRepository roles;
    @Autowired AuthSessionRepository sessions;
    @Autowired PendingRegistrationRepository registrations;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailVerificationService verification;
    @Autowired AuthService auth;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean JavaMailSender mail;

    @Test void signupIsPendingAndCannotLoginBeforeVerification() throws Exception {
        Signup signup = signup();
        String token = register(signup);
        assertThat(users.existsByEmailIgnoreCase(signup.email())).isFalse();
        PendingRegistration pending = pending(token);
        assertThat(pending.getTokenHash()).isEqualTo(EmailVerificationService.hash(token)).hasSize(64).isNotEqualTo(token);
        assertThat(pending.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(encoder.matches(PASSWORD, pending.getPasswordHash())).isTrue();
        assertThat(pending.getExpiresAt()).isEqualTo(pending.getCreatedAt().plusSeconds(86400));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", signup.email(), "password", PASSWORD))))
                .andExpect(status().isUnauthorized());
    }

    @Test void validProofCreatesOnlyUserRoleAndAllowsLoginThenRejectsReplay() throws Exception {
        Signup signup = signup();
        String token = register(signup);
        verifyRequest(token, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.canSignIn").value(true));
        User user = users.findByEmailIgnoreCase(signup.email()).orElseThrow();
        assertThat(roles.findByUser_Id(user.getId())).extracting(UserRole::getRole).containsExactly("USER");
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", signup.email(), "password", PASSWORD))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isString());
        verifyRequest(token, PASSWORD).andExpect(status().isBadRequest());
    }

    @Test void publicRegistrationResponseIsIdenticalForNewEmailExistingEmailAndExistingUsername() throws Exception {
        Signup existing = signup();
        seedUser(existing, false);
        register(signup());
        register(new Signup("other." + suffix(), existing.email()));
        register(new Signup(existing.username(), "other." + suffix() + "@example.test"));
        // register() checks the same complete JSON response and absent Location for all cases.
    }

    @Test void expiredProofCannotActivateAndCleanupRemovesIt() throws Exception {
        Signup signup = signup();
        String token = register(signup);
        PendingRegistration pending = pending(token);
        pending.setExpiresAt(Instant.now().minusSeconds(1));
        registrations.saveAndFlush(pending);
        verifyRequest(token, PASSWORD).andExpect(status().isBadRequest());
        assertThat(users.existsByEmailIgnoreCase(signup.email())).isFalse();
        verification.removeExpiredRegistrations();
        assertThat(registrations.findById(pending.getId())).isEmpty();
    }

    @Test void wrongPasswordDoesNotConsumeProofOrActivateAnAccount() throws Exception {
        Signup signup = signup();
        String token = register(signup);
        verifyRequest(token, "wrong-password").andExpect(status().isBadRequest());
        assertThat(users.existsByEmailIgnoreCase(signup.email())).isFalse();
        assertThat(pending(token).getConsumedAt()).isNull();
        verifyRequest(token, PASSWORD).andExpect(status().isOk());
    }

    @Test void duplicateEmailProofNeverChangesExistingCredentialsRolesOrBanStatus() throws Exception {
        Signup existing = signup();
        User user = seedUser(existing, true);
        String originalHash = user.getPasswordHash();
        roles.saveAndFlush(UserRole.builder().id(new UserRoleId(user.getId(), "ADMIN")).user(user).role("ADMIN").build());
        String token = register(new Signup("other." + suffix(), existing.email()));
        verifyRequest(token, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.canSignIn").value(true));
        User unchanged = users.findById(user.getId()).orElseThrow();
        assertThat(unchanged.getPasswordHash()).isEqualTo(originalHash);
        assertThat(encoder.matches("existing-password", unchanged.getPasswordHash())).isTrue();
        assertThat(unchanged.getBanned()).isTrue();
        assertThat(roles.findByUser_Id(user.getId())).extracting(UserRole::getRole).containsExactly("ADMIN");
    }

    @Test void usernameConflictIsOnlyRevealedAfterEmailAndPasswordProof() throws Exception {
        Signup existing = signup(); seedUser(existing, false);
        Signup other = new Signup(existing.username(), "other." + suffix() + "@example.test");
        String token = register(other);
        verifyRequest(token, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.canSignIn").value(false));
        assertThat(users.existsByEmailIgnoreCase(other.email())).isFalse();
        verifyRequest(token, PASSWORD).andExpect(status().isBadRequest());
    }

    @Test void getAndMissingPasswordCannotConsumeProof() throws Exception {
        Signup signup = signup(); String token = register(signup);
        mvc.perform(get("/api/auth/verify-email").param("token", token)).andExpect(status().isMethodNotAllowed());
        mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isBadRequest());
        assertThat(users.existsByEmailIgnoreCase(signup.email())).isFalse();
        assertThat(pending(token).getConsumedAt()).isNull();
    }

    @Test void simultaneousUsesOfTheSameProofOnlyActivateOnce() throws Exception {
        Signup signup = signup(); String token = register(signup);
        String body = json.writeValueAsString(Map.of("token", token, "password", PASSWORD));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> attempt = () -> mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                    .content(body)).andReturn().getResponse().getStatus();
            List<Future<Integer>> results = executor.invokeAll(List.of(attempt, attempt), 10, TimeUnit.SECONDS);
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(200, 400);
            User user = users.findByEmailIgnoreCase(signup.email()).orElseThrow();
            assertThat(roles.findByUser_Id(user.getId())).hasSize(1);
        } finally { executor.shutdownNow(); }
    }

    @Test void retriesDoNotInvalidateEarlierUnexpiredLinks() throws Exception {
        Signup signup = signup(); String first = register(signup); String second = register(signup);
        assertThat(first).isNotEqualTo(second);
        verifyRequest(first, PASSWORD).andExpect(status().isOk());
        // The second link can confirm ownership but cannot create another account or reset its password.
        verifyRequest(second, PASSWORD).andExpect(status().isOk());
        verifyRequest(first, PASSWORD).andExpect(status().isBadRequest());
    }

    @Test void smtpFailureKeepsSignupPendingAndReturnsTheSamePublicResponse() throws Exception {
        doThrow(new MailSendException("Test transport unavailable")).when(mail).send(any(SimpleMailMessage.class));
        Signup signup = signup(); register(signup);
        assertThat(users.existsByEmailIgnoreCase(signup.email())).isFalse();
        doNothing().when(mail).send(any(SimpleMailMessage.class));
        verifyRequest(register(signup), PASSWORD).andExpect(status().isOk());
    }

    @Test void transactionRollbackDoesNotSendEmailOrLeaveAPendingRegistration() throws Exception {
        Signup signup = signup();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            auth.register(new RegisterRequest(signup.username(), signup.email(), PASSWORD));
            status.setRollbackOnly();
        });
        verify(mail, after(200).never()).send(any(SimpleMailMessage.class));
        assertThat(registrations.findAll()).noneMatch(pending -> pending.getEmail().equals(signup.email()));
        assertThat(users.existsByEmailIgnoreCase(signup.email())).isFalse();
    }

    private String register(Signup signup) throws Exception {
        int previous = (int) mockingDetails(mail).getInvocations().stream().filter(invocation -> invocation.getMethod().getName().equals("send")).count();
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", signup.username(), "email", signup.email(), "password", PASSWORD))))
                .andExpect(status().isAccepted()).andExpect(header().doesNotExist("Location"))
                .andExpect(content().string(json.writeValueAsString(Map.of("message", EmailVerificationService.ACCEPTED_MESSAGE))))
                .andExpect(jsonPath("$.user").doesNotExist()).andExpect(jsonPath("$.token").doesNotExist());
        ArgumentCaptor<SimpleMailMessage> capture = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail, timeout(5000).times(previous + 1)).send(capture.capture());
        SimpleMailMessage delivered = capture.getAllValues().get(previous);
        assertThat(delivered.getTo()).containsExactly(signup.email().toLowerCase(Locale.ROOT));
        assertThat(delivered.getText()).doesNotContain(PASSWORD);
        var matcher = LINK.matcher(delivered.getText());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private PendingRegistration pending(String token) {
        return registrations.findAll().stream().filter(value -> value.getTokenHash().equals(EmailVerificationService.hash(token))).findFirst().orElseThrow();
    }
    private org.springframework.test.web.servlet.ResultActions verifyRequest(String token, String password) throws Exception {
        return mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", token, "password", password))));
    }
    private User seedUser(Signup signup, boolean banned) {
        User user = new User(); user.setEmail(signup.email()); user.setUsername(signup.username());
        user.setPasswordHash(encoder.encode("existing-password")); user.setBanned(banned);
        return users.saveAndFlush(user);
    }
    private Signup signup() { String id = suffix(); return new Signup("student." + id, "student." + id + "@example.test"); }
    private String suffix() { return UUID.randomUUID().toString().replace("-", "").substring(0, 12); }
    private record Signup(String username, String email) {}
}
