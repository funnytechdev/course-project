package edu.cvmatch.user;

import java.util.Optional;

public interface UserRepository {

    Optional<UserAccount> findByEmail(String email);

    Optional<UserAccount> findById(long userId);

    /** Creates the user or replaces its password hash (used only by the seed command). */
    void upsertPasswordHash(String email, String passwordHash);
}
