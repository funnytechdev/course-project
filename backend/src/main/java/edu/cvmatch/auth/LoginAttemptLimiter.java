package edu.cvmatch.auth;

import edu.cvmatch.config.CvMatchProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Counts failed logins per account (normalised e-mail) and per client address.
 * After {@code maxFailures} failures inside {@code window} the key is locked for
 * {@code lockout}; while locked, login answers 429 without checking the password.
 * A successful login clears the account key. State is in memory (one instance).
 */
@Component
public class LoginAttemptLimiter {

    private static final int MAX_KEYS = 100_000;

    private final Clock clock;
    private final CvMatchProperties.Login policy;
    private final Map<String, Attempts> state = new ConcurrentHashMap<>();

    public LoginAttemptLimiter(Clock clock, CvMatchProperties properties) {
        this.clock = clock;
        this.policy = properties.login();
    }

    private record Attempts(int failures, Instant windowStart, Instant lockedUntil) {
    }

    /** Seconds to wait if the account or the client is locked; empty if login may proceed. */
    public OptionalLong retryAfterSeconds(String email, String client) {
        Instant now = clock.instant();
        long wait = Math.max(remaining(accountKey(email), now), remaining(clientKey(client), now));
        return wait > 0 ? OptionalLong.of(wait) : OptionalLong.empty();
    }

    public void recordFailure(String email, String client) {
        Instant now = clock.instant();
        if (state.size() > MAX_KEYS) {
            evictStale(now);
        }
        increment(accountKey(email), policy.maxFailures(), now);
        increment(clientKey(client), policy.maxFailuresPerClient(), now);
    }

    public void recordSuccess(String email) {
        state.remove(accountKey(email));
    }

    private long remaining(String key, Instant now) {
        Attempts a = state.get(key);
        if (a == null || a.lockedUntil() == null || !now.isBefore(a.lockedUntil())) {
            return 0;
        }
        // Round up: a client that waits Retry-After seconds is never refused again.
        return Math.max(1, Duration.between(now, a.lockedUntil()).plusMillis(999).toSeconds());
    }

    private void increment(String key, int limit, Instant now) {
        state.compute(key, (k, a) -> {
            if (a == null || isOver(a, now)) {
                a = new Attempts(0, now, null);
            }
            int failures = a.failures() + 1;
            Instant lockedUntil = failures >= limit ? now.plus(policy.lockout()) : a.lockedUntil();
            return new Attempts(failures, a.windowStart(), lockedUntil);
        });
    }

    /** The counter starts again: no active lock, and either the window ended or a lock has expired. */
    private boolean isOver(Attempts a, Instant now) {
        boolean windowOver = !now.isBefore(a.windowStart().plus(policy.window()));
        boolean unlocked = a.lockedUntil() == null || !now.isBefore(a.lockedUntil());
        return unlocked && (windowOver || a.lockedUntil() != null);
    }

    private void evictStale(Instant now) {
        state.entrySet().removeIf(e -> isOver(e.getValue(), now));
    }

    private static String accountKey(String email) {
        return "account:" + (email == null ? "" : email.strip().toLowerCase(Locale.ROOT));
    }

    private static String clientKey(String client) {
        return "client:" + (client == null ? "" : client);
    }
}
