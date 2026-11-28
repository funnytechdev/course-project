package edu.cvmatch.user;

import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcUserRepository implements UserRepository {

    private static final RowMapper<UserAccount> ROW = (rs, n) ->
            new UserAccount(rs.getLong("user_id"), rs.getString("email"), rs.getString("password_hash"));

    private final JdbcClient jdbc;

    JdbcUserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UserAccount> findByEmail(String email) {
        return jdbc.sql("SELECT user_id, email, password_hash FROM users WHERE email = ?")
                .param(email)
                .query(ROW)
                .optional();
    }

    @Override
    public Optional<UserAccount> findById(long userId) {
        return jdbc.sql("SELECT user_id, email, password_hash FROM users WHERE user_id = ?")
                .param(userId)
                .query(ROW)
                .optional();
    }

    @Override
    public void upsertPasswordHash(String email, String passwordHash) {
        jdbc.sql("""
                INSERT INTO users(email, password_hash) VALUES (?, ?)
                ON CONFLICT (email) DO UPDATE SET password_hash = EXCLUDED.password_hash""")
                .params(email, passwordHash)
                .update();
    }
}
