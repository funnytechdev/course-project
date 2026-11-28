package edu.cvmatch.support;

import edu.cvmatch.auth.SessionRepository;
import edu.cvmatch.auth.StoredSession;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class FakeSessionRepository implements SessionRepository {

    private final Map<String, StoredSession> rows = new ConcurrentHashMap<>();

    public void reset() {
        rows.clear();
    }

    public int size() {
        return rows.size();
    }

    @Override
    public void insert(StoredSession session) {
        if (rows.putIfAbsent(session.tokenHash(), session) != null) {
            throw new IllegalStateException("duplicate token hash");
        }
    }

    @Override
    public Optional<StoredSession> findByTokenHash(String tokenHash) {
        return Optional.ofNullable(rows.get(tokenHash));
    }

    @Override
    public void deleteByTokenHash(String tokenHash) {
        rows.remove(tokenHash);
    }

    @Override
    public int deleteExpiredBefore(Instant threshold) {
        int before = rows.size();
        rows.values().removeIf(s -> s.expiresAt().isBefore(threshold));
        return before - rows.size();
    }
}
