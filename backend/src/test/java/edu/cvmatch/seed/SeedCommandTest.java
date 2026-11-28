package edu.cvmatch.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.cvmatch.support.FakeUserRepository;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Ports the reference seed_test.go and adds the refusal paths. */
class SeedCommandTest {

    private static final String PASSWORD = "synthetic-seed-value";

    private final FakeUserRepository users = new FakeUserRepository();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private SeedCommand command(PasswordSource source) {
        return new SeedCommand(users, encoder, source,
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    /** Reference TestSeedUsesOneSharedTrainingPassword (SEED_PASSWORD set). */
    @Test
    void seedUsesOneSharedTrainingPassword() {
        PasswordSource fromEnv = new EnvOrConsolePasswordSource(Map.of("SEED_PASSWORD", PASSWORD)::get, () -> null);

        assertThat(command(fromEnv).run()).isZero();

        assertThat(users.upsertedHashes).hasSize(2);
        assertThat(users.upsertedHashes.get(0)).isEqualTo(users.upsertedHashes.get(1));
        assertThat(encoder.matches(PASSWORD, users.upsertedHashes.getFirst())).isTrue();
        assertThat(users.findByEmail("learner-a@example.invalid")).isPresent();
        assertThat(users.findByEmail("learner-b@example.invalid")).isPresent();
    }

    @Test
    void neverPrintsThePassword() {
        command(() -> PASSWORD.toCharArray()).run();
        String printed = out.toString(StandardCharsets.UTF_8) + err.toString(StandardCharsets.UTF_8);
        assertThat(printed).doesNotContain(PASSWORD).contains("Training users prepared; no values printed.");
    }

    @Test
    void rerunReplacesTheHash() {
        command(() -> PASSWORD.toCharArray()).run();
        command(() -> "another-synthetic-value".toCharArray()).run();
        assertThat(encoder.matches("another-synthetic-value",
                users.findByEmail("learner-a@example.invalid").orElseThrow().passwordHash())).isTrue();
    }

    @Test
    void lengthIsCheckedInBytes() {
        assertThat(command(() -> "short-11-ch".toCharArray()).run()).isEqualTo(1);
        assertThat(command(() -> "x".repeat(73).toCharArray()).run()).isEqualTo(1);
        // 37 Cyrillic letters = 74 UTF-8 bytes: over BCrypt's 72-byte limit.
        assertThat(command(() -> "я".repeat(37).toCharArray()).run()).isEqualTo(1);
        assertThat(err.toString(StandardCharsets.UTF_8)).contains("training password length invalid");
        assertThat(users.upsertedHashes).isEmpty();
        assertThat(command(() -> "x".repeat(72).toCharArray()).run()).isZero();
    }

    @Test
    void withoutTerminalAndWithoutEnvItRefuses() {
        PasswordSource noTty = new EnvOrConsolePasswordSource(name -> null, () -> null);
        assertThatThrownBy(noTty::read).isInstanceOf(SeedException.class).hasMessage("interactive terminal required");
        assertThat(command(noTty).run()).isEqualTo(1);
        assertThat(users.upsertedHashes).isEmpty();
    }

    @Test
    void passwordArrayIsWipedAfterUse() {
        char[] value = PASSWORD.toCharArray();
        command(() -> value).run();
        assertThat(new String(value)).isEqualTo("\0".repeat(PASSWORD.length()));
    }
}
