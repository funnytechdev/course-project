package edu.cvmatch.seed;

import java.io.Console;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * As in the reference: SEED_PASSWORD if set (non-interactive use), otherwise one
 * hidden prompt on the terminal. Without a terminal the command refuses to run.
 */
@Component
class EnvOrConsolePasswordSource implements PasswordSource {

    static final String PROMPT = "Set local training password (12–72 bytes, hidden): ";

    private final Function<String, String> env;
    private final Supplier<Console> console;

    EnvOrConsolePasswordSource() {
        this(System::getenv, System::console);
    }

    EnvOrConsolePasswordSource(Function<String, String> env, Supplier<Console> console) {
        this.env = env;
        this.console = console;
    }

    @Override
    public char[] read() throws SeedException {
        String fromEnv = env.apply("SEED_PASSWORD");
        if (fromEnv != null && !fromEnv.isEmpty()) {
            return fromEnv.toCharArray();
        }
        Console terminal = console.get();
        if (terminal == null || !terminal.isTerminal()) {
            throw new SeedException("interactive terminal required");
        }
        char[] value = terminal.readPassword("%s", PROMPT);
        if (value == null) {
            throw new SeedException("input unavailable");
        }
        return value;
    }
}
