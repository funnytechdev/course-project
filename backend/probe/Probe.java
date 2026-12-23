import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Standalone JRE probe. Only the explicit -ds mode sends synthetic documents. */
public final class Probe {
    private static final Duration LIMIT = Duration.ofSeconds(3);
    private static final String CONTROL = """
            {"resume_text":"Go PostgreSQL","vacancy_text":"Go PostgreSQL Docker"}
            """;
    // Match the entire control response, including only JSON whitespace.
    private static final String WS = "[ \\t\\r\\n]*";
    private static final Pattern EXPECTED = Pattern.compile(
            WS + "\\{" + WS + "\"score\"" + WS + ":" + WS + "100" + WS + "\\}" + WS);

    private Probe() {}

    public static void main(String[] args) {
        boolean ds = args.length == 1 && "-ds".equals(args[0]);
        if (!ds && args.length != 0) fail("invalid_arguments");
        try {
            var builder = HttpRequest.newBuilder().timeout(LIMIT);
            if (ds) {
                builder.uri(URI.create(System.getenv("DS_BASE_URL")).resolve("/score"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(CONTROL));
            } else {
                builder.uri(URI.create("http://127.0.0.1:8080/health")).GET();
            }
            var client = HttpClient.newBuilder().connectTimeout(LIMIT).build();
            var pending = client.sendAsync(builder.build(),
                    HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), 16 * 1024));
            try {
                var response = pending.get(LIMIT.toMillis(), TimeUnit.MILLISECONDS);
                if (response.statusCode() != 200) fail("http_failed status=" + response.statusCode());
                if (ds && !EXPECTED.matcher(new String(response.body(), StandardCharsets.UTF_8)).matches()) {
                    fail("unexpected_score_response");
                }
            } finally {
                pending.cancel(true);
            }
            System.out.println(ds ? "probe=ok operation=score expected=100" : "probe=ok operation=health");
        } catch (IllegalArgumentException | NullPointerException e) {
            fail("invalid_config");
        } catch (Exception e) {
            fail("transport_or_body_failed");
        }
    }

    private static void fail(String reason) {
        System.out.println("probe=" + reason);
        System.exit(1);
    }
}
