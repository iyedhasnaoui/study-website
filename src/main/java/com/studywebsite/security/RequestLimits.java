package com.studywebsite.security;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Bounded, single-instance fixed-window limits. Never trust client forwarding headers. */
public class RequestLimits {
    private record Window(long start, int count) {}
    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    public RequestLimits() { this(Clock.systemUTC()); }
    public RequestLimits(Clock clock) { this.clock = clock; }

    public synchronized void check(String key, int limit, Duration duration) {
        long now = clock.millis();
        windows.entrySet().removeIf(e -> now - e.getValue().start() >= Duration.ofHours(1).toMillis());
        Window old = windows.get(key);
        if (old != null && now - old.start() < duration.toMillis()) {
            if (old.count() >= limit) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many requests. Please try again later.");
            windows.put(key, new Window(old.start(), old.count() + 1));
        } else {
            // Fail closed rather than evicting active limits under a key-flood attack.
            if (old == null && windows.size() >= 10000) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            windows.put(key, new Window(now, 1));
        }
    }
}
