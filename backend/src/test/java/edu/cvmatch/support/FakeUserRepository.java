package edu.cvmatch.support;

import edu.cvmatch.user.UserAccount;
import edu.cvmatch.user.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class FakeUserRepository implements UserRepository {

    private final List<UserAccount> rows = new ArrayList<>();
    private long nextId = 1;
    /** Every hash passed to upsertPasswordHash, in call order (seed tests). */
    public final List<String> upsertedHashes = new ArrayList<>();

    public synchronized void reset() {
        rows.clear();
        upsertedHashes.clear();
        nextId = 1;
    }

    public synchronized UserAccount add(String email, String passwordHash) {
        UserAccount user = new UserAccount(nextId++, email, passwordHash);
        rows.add(user);
        return user;
    }

    public synchronized void remove(long userId) {
        rows.removeIf(u -> u.id() == userId);
    }

    @Override
    public synchronized Optional<UserAccount> findByEmail(String email) {
        return rows.stream().filter(u -> u.email().equals(email)).findFirst();
    }

    @Override
    public synchronized Optional<UserAccount> findById(long userId) {
        return rows.stream().filter(u -> u.id() == userId).findFirst();
    }

    @Override
    public synchronized void upsertPasswordHash(String email, String passwordHash) {
        upsertedHashes.add(passwordHash);
        if (findByEmail(email).isPresent()) {
            rows.replaceAll(u -> u.email().equals(email) ? new UserAccount(u.id(), email, passwordHash) : u);
        } else {
            add(email, passwordHash);
        }
    }
}
