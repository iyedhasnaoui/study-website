package com.studywebsite.security;

import com.studywebsite.security.WriteRateLimiter.Action;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WriteRateLimiterTest {

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-30T12:00:00Z");
        void advance(Duration duration) { now = now.plus(duration); }
        @Override public Instant instant() { return now; }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
    }

    private final MutableClock clock = new MutableClock();
    private final WriteRateLimiter limiter = new WriteRateLimiter(
            Map.of(Action.POST, 2, Action.REPLY, 3, Action.TAG_PROPOSAL, 1), clock);

    @Test
    void budgetIsEnforcedPerUserAndPerAction() {
        limiter.check(Action.POST, 1L);
        limiter.check(Action.POST, 1L);
        assertThatThrownBy(() -> limiter.check(Action.POST, 1L)).isInstanceOf(RateLimitExceededException.class);

        // Other users and other actions keep their own budgets.
        assertThatCode(() -> limiter.check(Action.POST, 2L)).doesNotThrowAnyException();
        assertThatCode(() -> limiter.check(Action.REPLY, 1L)).doesNotThrowAnyException();
    }

    @Test
    void budgetResetsAfterTheWindowAndReportsWhenToRetry() {
        limiter.check(Action.TAG_PROPOSAL, 7L);
        clock.advance(Duration.ofMinutes(20));
        assertThatThrownBy(() -> limiter.check(Action.TAG_PROPOSAL, 7L))
                .isInstanceOfSatisfying(RateLimitExceededException.class,
                        exception -> assertThat(exception.retryAfterSeconds()).isBetween(39 * 60L, 40 * 60L));

        clock.advance(Duration.ofMinutes(41));
        assertThatCode(() -> limiter.check(Action.TAG_PROPOSAL, 7L)).doesNotThrowAnyException();
    }

    @Test
    void nonPositiveLimitsAreRejectedAtStartup() {
        assertThatThrownBy(() -> new WriteRateLimiter(0, 1, 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
