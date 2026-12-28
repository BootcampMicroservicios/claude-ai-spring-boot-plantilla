package com.example.person.security;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/** Fixed-window limiter on failed token requests, keyed by remote address. In-memory, single instance. */
@Component
public class FailedAttemptLimiter {
    private record Window(Instant start, int failures) {}

    private static final int MAX_TRACKED = 10_000;

    private final int max;
    private final Duration window;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public FailedAttemptLimiter(SecurityProperties props) {
        this.max = props.maxFailedAttempts();
        this.window = props.failedAttemptsWindow();
    }

    public boolean isBlocked(String key) {
        Window w = windows.get(key);
        return w != null && !expired(w) && w.failures() >= max;
    }

    public void recordFailure(String key) {
        Instant now = Instant.now();
        if (windows.size() >= MAX_TRACKED) {
            windows.values().removeIf(this::expired);
        }
        windows.merge(key, new Window(now, 1),
                (old, fresh) -> expired(old) ? fresh : new Window(old.start(), old.failures() + 1));
    }

    public void reset(String key) {
        windows.remove(key);
    }

    private boolean expired(Window w) {
        return w.start().plus(window).isBefore(Instant.now());
    }
}
