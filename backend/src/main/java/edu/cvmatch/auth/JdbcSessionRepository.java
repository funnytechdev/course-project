package edu.cvmatch.auth;

import java.time.ZoneOffset;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSessionRepository implements SessionRepository {

    private final JdbcClient jdbc;

    JdbcSessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(StoredSession s) {
        jdbc.sql("INSERT INTO sessions(token_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)")
                .params(s.tokenHash(), s.userId(), utc(s.createdAt()), utc(s.expiresAt()))
                .update();
    }

    @Override
    public Optional<StoredSession> findByTokenHash(String tokenHash) {
        return jdbc.sql("SELECT token_hash, user_id, created_at, expires_at FROM sessions WHERE token_hash = ?")
                .param(tokenHash)
                .query((rs, n) -> new StoredSession(
                        rs.getString("token_hash"),
                        rs.getLong("user_id"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("expires_at", OffsetDateTime.class).toInstant()))
                .optional();
    }

    @Override
    public void deleteByTokenHash(String tokenHash) {
        jdbc.sql("DELETE FROM sessions WHERE token_hash = ?").param(tokenHash).update();
    }

    @Override
    public int deleteExpiredBefore(Instant threshold) {
        return jdbc.sql("DELETE FROM sessions WHERE expires_at < ?").param(utc(threshold)).update();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
