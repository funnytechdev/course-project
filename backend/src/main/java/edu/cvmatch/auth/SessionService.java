package edu.cvmatch.auth;

import edu.cvmatch.config.CvMatchProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Opaque server-side sessions. The cookie carries 32 random bytes (base64url);
 * the database stores only their SHA-256, so a leaked table does not leak sessions.
 */
@Service
public class SessionService {

    /** 32 bytes in unpadded base64url are exactly 43 characters. */
    private static final Pattern TOKEN = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    private final SessionRepository sessions;
    private final Clock clock;
    private final SecureRandom random;
    private final Duration ttl;
    private final Duration expiredRetention;

    public SessionService(SessionRepository sessions, Clock clock, SecureRandom random, CvMatchProperties properties) {
        this.sessions = sessions;
        this.clock = clock;
        this.random = random;
        this.ttl = properties.session().ttl();
        this.expiredRetention = properties.session().expiredRetention();
    }

    /** Result of looking a cookie value up. */
    public sealed interface Lookup {
        record Valid(long userId, String tokenHash) implements Lookup {
        }

        record Expired(String tokenHash) implements Lookup {
        }

        record Unknown() implements Lookup {
        }
    }

    /**
     * {@code cookieMaxAge} = session lifetime + retention of expired rows. The browser keeps
     * sending the cookie after the session expires, so the server can answer 401 token_expired
     * instead of unauthorized; whether the session is still valid is decided only by the server
     * ({@code expires_at}), never by the cookie lifetime.
     */
    public record NewSession(String token, Duration ttl, Duration cookieMaxAge) {
        @Override
        public String toString() {
            return "NewSession[token=<hidden>, ttl=" + ttl + ", cookieMaxAge=" + cookieMaxAge + "]";
        }
    }

    public NewSession create(long userId) {
        Instant now = clock.instant();
        // Housekeeping: rows expired longer than the retention period are not needed for token_expired.
        sessions.deleteExpiredBefore(now.minus(expiredRetention));
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        sessions.insert(new StoredSession(hash(token), userId, now, now.plus(ttl)));
        return new NewSession(token, ttl, ttl.plus(expiredRetention));
    }

    public Lookup lookup(String token) {
        if (token == null || !TOKEN.matcher(token).matches()) {
            return new Lookup.Unknown();
        }
        String tokenHash = hash(token);
        return sessions.findByTokenHash(tokenHash)
                .<Lookup>map(s -> clock.instant().isBefore(s.expiresAt())
                        ? new Lookup.Valid(s.userId(), tokenHash)
                        : new Lookup.Expired(tokenHash))
                .orElseGet(Lookup.Unknown::new);
    }

    /** Revokes the session behind a cookie value; unknown values are ignored. */
    public void revokeToken(String token) {
        if (token != null && TOKEN.matcher(token).matches()) {
            sessions.deleteByTokenHash(hash(token));
        }
    }

    public void revokeHash(String tokenHash) {
        sessions.deleteByTokenHash(tokenHash);
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
    }
}
