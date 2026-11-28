package edu.cvmatch.auth;

import edu.cvmatch.user.UserAccount;
import edu.cvmatch.user.UserRepository;
import edu.cvmatch.web.ApiException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.OptionalLong;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Login: rate limit -> user lookup -> BCrypt check -> revoke the previous session -> new session.
 * "No such user" and "wrong password" are indistinguishable: same status, same body,
 * and BCrypt runs in both cases (against a dummy hash when the user does not exist).
 */
@Service
public class LoginService {

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final SessionService sessions;
    private final LoginAttemptLimiter limiter;
    private final String dummyHash;

    public LoginService(UserRepository users, PasswordEncoder passwords, SessionService sessions,
                        LoginAttemptLimiter limiter, SecureRandom random) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.limiter = limiter;
        byte[] unguessable = new byte[32];
        random.nextBytes(unguessable);
        // Same algorithm and cost as real hashes, so both branches take the same time.
        this.dummyHash = passwords.encode(Base64.getEncoder().encodeToString(unguessable));
    }

    public record LoginResult(UserAccount user, SessionService.NewSession session) {
    }

    public LoginResult login(String email, String password, String previousToken, String client) {
        OptionalLong wait = limiter.retryAfterSeconds(email, client);
        if (wait.isPresent()) {
            throw ApiException.tooManyAttempts(wait.getAsLong());
        }
        Optional<UserAccount> user;
        try {
            user = users.findByEmail(email);
        } catch (DataAccessException e) {
            throw ApiException.operationFailed("login_failed", "Login could not be completed");
        }
        String hash = user.map(UserAccount::passwordHash).orElse(dummyHash);
        boolean passwordMatches = passwords.matches(password, hash);
        if (user.isEmpty() || !passwordMatches) {
            limiter.recordFailure(email, client);
            throw ApiException.invalidLogin();
        }
        limiter.recordSuccess(email);
        try {
            // Session fixation defence: the session presented together with the login is revoked.
            if (previousToken != null) {
                sessions.revokeToken(previousToken);
            }
            return new LoginResult(user.get(), sessions.create(user.get().id()));
        } catch (DataAccessException e) {
            throw ApiException.operationFailed("session_failed", "Session creation failed");
        }
    }
}
