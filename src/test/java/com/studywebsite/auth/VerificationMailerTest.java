package com.studywebsite.auth;
import com.studywebsite.service.auth.*;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VerificationMailerTest {
    @Test void deliveryUsesTrustedUrlAndOnlyPassesHashToDurableWorker() {
        var mail=mock(JavaMailSender.class); var outbox=mock(VerificationOutbox.class);
        var event=new VerificationMailRequested("student@example.test","secret-token");
        doAnswer(inv -> { Consumer<VerificationMailRequested> callback=inv.getArgument(1); callback.accept(event); return null; })
                .when(outbox).deliver(eq(EmailVerificationService.hash(event.token())),any());
        new VerificationMailer(mail,outbox,Runnable::run,"https://study.example.test/app/","sender@example.test").deliver(event);
        var capture=ArgumentCaptor.forClass(SimpleMailMessage.class); verify(mail).send(capture.capture());
        assertThat(capture.getValue().getText()).contains("https://study.example.test/app/#verify-email?token=secret-token");
        assertThat(event.toString()).doesNotContain("secret-token","student@example.test");
    }
    @Test void unsafePublicUrlsAreRejected() {
        for(String base:new String[]{"http://study.example.test","https://user:password@study.example.test","https://study.example.test/#fragment","https://study.example.test/?query=1","file:///tmp","not a URL"})
            assertThatThrownBy(() -> new VerificationMailer(mock(JavaMailSender.class),mock(VerificationOutbox.class),Runnable::run,base,"sender@example.test"))
                    .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void saturatedWorkerLeavesDurableWorkUntouched() {
        var outbox=mock(VerificationOutbox.class);
        Executor busy=task -> { throw new RejectedExecutionException(); };
        var sender=new VerificationMailer(mock(JavaMailSender.class),outbox,busy,"http://localhost:5173","sender@example.test");
        assertThatCode(() -> sender.deliver(new VerificationMailRequested("student@example.test","token"))).doesNotThrowAnyException();
        verifyNoInteractions(outbox);
    }
    @Test void scheduledRecoverySubmitsPreviouslyPersistedRows() {
        var outbox=mock(VerificationOutbox.class); when(outbox.due()).thenReturn(java.util.List.of("saved-hash"));
        new VerificationMailer(mock(JavaMailSender.class),outbox,Runnable::run,"http://localhost:5173","sender@example.test").retryPending();
        verify(outbox).deliver(eq("saved-hash"),any());
    }
}
