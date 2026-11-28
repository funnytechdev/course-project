package edu.cvmatch.auth;

import java.time.Instant;

/** A server-side session row; the key is the SHA-256 of the cookie value. */
public record StoredSession(String tokenHash, long userId, Instant createdAt, Instant expiresAt) {
}
