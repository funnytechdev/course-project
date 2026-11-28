package edu.cvmatch.auth;

import java.time.Instant;
import java.util.Optional;

public interface SessionRepository {

    void insert(StoredSession session);

    Optional<StoredSession> findByTokenHash(String tokenHash);

    void deleteByTokenHash(String tokenHash);

    /** Removes rows that expired before {@code threshold}; returns how many. */
    int deleteExpiredBefore(Instant threshold);
}
