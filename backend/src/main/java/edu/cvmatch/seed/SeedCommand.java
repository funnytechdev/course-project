package edu.cvmatch.seed;

import edu.cvmatch.user.UserRepository;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * {@code docker compose run --rm backend seed}: creates (or resets) the two
 * training users with one shared password, as the reference does. The password
 * is read hidden, hashed once with BCrypt and never printed or logged.
 */
@Component
public class SeedCommand {

    public static final List<String> TRAINING_USERS =
            List.of("learner-a@example.invalid", "learner-b@example.invalid");
    static final int MIN_BYTES = 12;
    static final int MAX_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final PasswordSource source;
    private final PrintStream out;
    private final PrintStream err;

    @Autowired
    public SeedCommand(UserRepository users, PasswordEncoder passwords, PasswordSource source) {
        this(users, passwords, source, System.out, System.err);
    }

    SeedCommand(UserRepository users, PasswordEncoder passwords, PasswordSource source,
                PrintStream out, PrintStream err) {
        this.users = users;
        this.passwords = passwords;
        this.source = source;
        this.out = out;
        this.err = err;
    }

    /** Process exit code: 0 on success, 1 on any failure (with a value-free message). */
    public int run() {
        try {
            seed();
            out.println("Training users prepared; no values printed.");
            return 0;
        } catch (SeedException e) {
            err.println("seed failed: " + e.getMessage());
            return 1;
        }
    }

    void seed() throws SeedException {
        char[] password = source.read();
        String hash;
        try {
            int bytes = utf8Length(password);
            if (bytes < MIN_BYTES || bytes > MAX_BYTES) {
                throw new SeedException("training password length invalid");
            }
            try {
                hash = passwords.encode(new String(password));
            } catch (RuntimeException e) {
                throw new SeedException("hashing failed");
            }
        } finally {
            Arrays.fill(password, '\0');
        }
        for (String email : TRAINING_USERS) {
            try {
                users.upsertPasswordHash(email, hash);
            } catch (DataAccessException e) {
                throw new SeedException("seed failed");
            }
        }
    }

    private static int utf8Length(char[] value) {
        ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(value));
        int length = encoded.remaining();
        if (encoded.hasArray()) {
            Arrays.fill(encoded.array(), (byte) 0);
        }
        return length;
    }
}
