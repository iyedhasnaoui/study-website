package com.studywebsite.auth;
import com.studywebsite.model.*;
import com.studywebsite.repository.VerificationMailOutboxRepository;
import com.studywebsite.service.auth.*;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.MailSendException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:outbox;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class VerificationOutboxTest {
    static final String KEY="AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    @Autowired VerificationOutbox outbox;
    @Autowired VerificationMailOutboxRepository repository;
    @Autowired PlatformTransactionManager manager;
    private String enqueue() {
        String token=UUID.randomUUID().toString();
        var pending=new PendingRegistration(); pending.setEmail("outbox@example.test");
        pending.setTokenHash(EmailVerificationService.hash(token)); pending.setExpiresAt(Instant.now().plusSeconds(3600));
        new TransactionTemplate(manager).executeWithoutResult(s -> outbox.enqueue(pending,token));
        return token;
    }
    @Test void persistedEncryptedWorkSurvivesWorkerRecreationAndRetriesSmtpFailure() {
        String token=enqueue(),hash=EmailVerificationService.hash(token);
        assertThat(repository.findById(hash).orElseThrow().getEncryptedToken()).doesNotContain(token);
        outbox.deliver(hash,event -> { throw new MailSendException("SMTP unavailable"); });
        var row=repository.findById(hash).orElseThrow(); assertThat(row.getAttempts()).isEqualTo(1);
        assertThat(row.getNextAttemptAt()).isAfter(Instant.now());
        AtomicInteger sends=new AtomicInteger(); outbox.deliver(hash,event -> sends.incrementAndGet());
        assertThat(sends).hasValue(0);
        row.setNextAttemptAt(Instant.now().minusSeconds(1)); repository.saveAndFlush(row);
        var restarted=new VerificationOutbox(repository,KEY);
        new TransactionTemplate(manager).executeWithoutResult(s -> restarted.deliver(hash,event -> {
            assertThat(event.token()).isEqualTo(token); assertThat(event.email()).isEqualTo("outbox@example.test"); sends.incrementAndGet();
        }));
        assertThat(sends).hasValue(1); assertThat(repository.findById(hash)).isEmpty();
    }
    @Test void registrationRollbackAlsoRollsBackOutbox() {
        String token=UUID.randomUUID().toString(),hash=EmailVerificationService.hash(token);
        var pending=new PendingRegistration(); pending.setEmail("rollback@example.test");pending.setTokenHash(hash);pending.setExpiresAt(Instant.now().plusSeconds(3600));
        new TransactionTemplate(manager).executeWithoutResult(s -> { outbox.enqueue(pending,token);s.setRollbackOnly(); });
        assertThat(repository.findById(hash)).isEmpty();
    }
    @Test void concurrentWorkersDoNotSendTheSameCommittedRowTwice() throws Exception {
        String hash=EmailVerificationService.hash(enqueue()); AtomicInteger sends=new AtomicInteger();
        ExecutorService workers=Executors.newFixedThreadPool(2);
        try {
            var first=workers.submit(() -> outbox.deliver(hash,event -> sends.incrementAndGet()));
            var second=workers.submit(() -> outbox.deliver(hash,event -> sends.incrementAndGet()));
            first.get(10,TimeUnit.SECONDS);second.get(10,TimeUnit.SECONDS);
            assertThat(sends).hasValue(1);
        } finally {workers.shutdownNow();}
    }
    @Test void expiredMailIsRemovedWithoutSending() {
        String hash=EmailVerificationService.hash(enqueue());var row=repository.findById(hash).orElseThrow();
        row.setExpiresAt(Instant.now().minusSeconds(1));repository.saveAndFlush(row);
        outbox.deliver(hash,event -> fail("Expired proof must not be mailed"));
        assertThat(repository.findById(hash)).isEmpty();
    }
    @Test void missingKeyAndWrongKeyCannotExposeOrDeliverProof() {
        assertThatThrownBy(() -> new VerificationOutbox(repository,"")).isInstanceOf(IllegalArgumentException.class);
        String hash=EmailVerificationService.hash(enqueue());
        var wrong=new VerificationOutbox(repository,"AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");
        new TransactionTemplate(manager).executeWithoutResult(s -> wrong.deliver(hash,event -> fail("Wrong key must not decrypt")));
        assertThat(repository.findById(hash).orElseThrow().getAttempts()).isEqualTo(1);
    }
}
