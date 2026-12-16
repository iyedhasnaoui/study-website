package com.studywebsite.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-user hourly budgets for content writes (posts, replies, new tag proposals, upvotes).
 *
 * <p>Counters live in memory: they are per application instance and reset on restart, so this is a
 * guard against runaway clients and casual flooding, not a distributed rate limiter. Ingress limits
 * remain the primary protection. Login and registration throttling belong to Keycloak.
 */
@Component
public class WriteRateLimiter {

    public enum Action { POST, REPLY, TAG_PROPOSAL, VOTE }

    private static final Duration WINDOW = Duration.ofHours(1);
    /** Above this many tracked keys, expired windows are purged; beyond twice it, new keys are refused. */
    private static final int SOFT_KEY_LIMIT = 50_000;

    private record Window(long startMillis, int count) {}

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Map<Action, Integer> limits;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public WriteRateLimiter(
            @Value("${app.rate-limit.posts-per-hour:100}") int postsPerHour,
            @Value("${app.rate-limit.replies-per-hour:120}") int repliesPerHour,
            @Value("${app.rate-limit.tag-proposals-per-hour:120}") int proposalsPerHour,
            @Value("${app.rate-limit.votes-per-hour:300}") int votesPerHour
    ) {
        this(Map.of(Action.POST, postsPerHour, Action.REPLY, repliesPerHour, Action.TAG_PROPOSAL, proposalsPerHour,
                        Action.VOTE, votesPerHour),
                Clock.systemUTC());
    }

    public WriteRateLimiter(int postsPerHour, int repliesPerHour, int proposalsPerHour) {
        this(postsPerHour, repliesPerHour, proposalsPerHour, 300);
    }

    WriteRateLimiter(Map<Action, Integer> limits, Clock clock) {
        limits.forEach((action, limit) -> {
            if (limit < 1) throw new IllegalArgumentException("Rate limit for " + action + " must be positive");
        });
        this.limits = Map.copyOf(limits);
        this.clock = clock;
    }

    /** Counts one write by {@code userId}, throwing {@link RateLimitExceededException} once over budget. */
    public void check(Action action, Long userId) {
        if (userId == null) return; // Writes are authenticated; anonymous calls are rejected before this point.
        long now = clock.millis();
        long window = WINDOW.toMillis();
        if (windows.size() > SOFT_KEY_LIMIT) {
            windows.values().removeIf(entry -> now - entry.startMillis() >= window);
        }
        String key = action + ":" + userId;
        if (!windows.containsKey(key) && windows.size() > 2 * SOFT_KEY_LIMIT) {
            throw new RateLimitExceededException("The service is busy. Please try again later.", 60);
        }
        Integer limit = limits.get(action);
        if (limit == null) return; // No budget configured for this action.
        Window updated = windows.compute(key, (ignored, current) -> {
            if (current == null || now - current.startMillis() >= window) return new Window(now, 1);
            return new Window(current.startMillis(), current.count() + 1);
        });
        if (updated.count() > limit) {
            long retryAfter = Math.max(1, (updated.startMillis() + window - now + 999) / 1000);
            throw new RateLimitExceededException(action == Action.VOTE ? "Too many votes. Please try again later."
                    : "Too many submissions. Please try again later.", retryAfter);
        }
    }
}
