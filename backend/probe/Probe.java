import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Health-only probe, a port of the reference cmd/probe: GET http://127.0.0.1:8080/health,
 * 3 s timeout, no redirects, body read up to 16 KiB. Prints one status line and never
 * prints requests, URLs or headers. Exit code 0 only on HTTP 200.
 * Installed as /usr/local/bin/probe (a wrapper that runs this class on the JRE).
 */
public final class Probe {

    private Probe() {
    }

    public static void main(String[] args) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:8080/health"))
                .timeout(Duration.ofSeconds(3))
                .GET()
                .build();
        HttpResponse<InputStream> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (Exception e) {
            System.out.println("probe=transport_failed");
            System.exit(1);
            return;
        }
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                System.out.println("probe=http_failed status=" + response.statusCode());
                System.exit(1);
            }
            body.readNBytes(16 * 1024 + 1);
        } catch (Exception e) {
            System.out.println("probe=body_failed");
            System.exit(1);
        }
        System.out.println("probe=ok operation=health");
    }
}
