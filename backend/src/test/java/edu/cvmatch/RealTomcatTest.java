package edu.cvmatch;

import static org.assertj.core.api.Assertions.assertThat;

import edu.cvmatch.support.FakeAnalysisRepository;
import edu.cvmatch.support.FakeSessionRepository;
import edu.cvmatch.support.FakeUserRepository;
import edu.cvmatch.support.TestFakes;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The same application on a real embedded Tomcat (still with in-memory fakes):
 * covers what MockMvc cannot — errors produced by the container itself and the
 * multipart size limits enforced while Tomcat streams the upload.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestFakes.class)
class RealTomcatTest {

    private static final String PASSWORD = "synthetic-test-value";
    private static final String BOUNDARY = "cvmatchBoundary7MA4YWxkTrZu0gW";

    @Value("${local.server.port}")
    int port;
    @Autowired FakeUserRepository users;
    @Autowired FakeSessionRepository sessions;
    @Autowired FakeAnalysisRepository analyses;
    @Autowired JsonMapper json;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() {
        users.reset();
        sessions.reset();
        analyses.reset();
        users.add("learner-a@example.invalid", new BCryptPasswordEncoder(4).encode(PASSWORD));
    }

    @ParameterizedTest(name = "container rejects {0} with the JSON error body")
    @ValueSource(strings = {"/api/v1/analyses/%zz", "/api/v1/analyses/1%2F2", "/api/v1/analyses/1%5C2", "/api/v1/%00"})
    void containerLevelErrorsAreJson(String path) throws Exception {
        RawResponse response = raw("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n");
        assertThat(response.status()).isEqualTo(400);
        assertJsonError(response, "invalid_request");
    }

    @Test
    void oversizedHeadersAreJson() throws Exception {
        String big = "a".repeat(20_000);
        RawResponse response = raw("GET /api/v1/me HTTP/1.1\r\nHost: localhost\r\nCookie: edu_session=" + big
                + "\r\nConnection: close\r\n\r\n");
        assertThat(response.status()).isIn(400, 431);
        assertJsonError(response, response.status() == 431 ? "headers_too_large" : "invalid_request");
    }

    @Test
    void uploadLimitsAreEnforcedByTheContainerWhileStreaming() throws Exception {
        String cookie = login();

        HttpResponse<String> ok = upload(cookie, filled(1024), false);
        assertThat(ok.statusCode()).isEqualTo(201);

        // File part over 128 KiB inside a request under 512 KiB.
        HttpResponse<String> bigFile = upload(cookie, filled(200 * 1024), false);
        assertThat(bigFile.statusCode()).isEqualTo(413);
        assertThat(json.readTree(bigFile.body()).at("/error/code").stringValue()).isEqualTo("invalid_file");

        // No Content-Length (chunked), so only the streaming parser can notice: 600 KiB > 512 KiB.
        HttpResponse<String> chunked = upload(cookie, filled(600 * 1024), true);
        assertThat(chunked.statusCode()).isEqualTo(413);
        assertThat(json.readTree(chunked.body()).at("/error/code").stringValue()).isIn("payload_too_large", "invalid_file");

        // Declared Content-Length over the limit: refused before the body is parsed.
        HttpResponse<String> declared = upload(cookie, filled(600 * 1024), false);
        assertThat(declared.statusCode()).isEqualTo(413);
        assertThat(json.readTree(declared.body()).at("/error/code").stringValue()).isEqualTo("payload_too_large");

        assertThat(analyses.rows()).hasSize(1);
    }

    @Test
    void anonymousUploadIsRefusedBeforeParsing() throws Exception {
        HttpResponse<String> response = upload(null, filled(200 * 1024), false);
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(json.readTree(response.body()).at("/error/code").stringValue()).isEqualTo("unauthorized");
    }

    // ---- helpers ----

    private void assertJsonError(RawResponse response, String code) {
        assertThat(response.headers().toLowerCase()).contains("content-type: application/json");
        assertThat(response.headers().toLowerCase()).contains("cache-control: no-store").contains("x-request-id: ");
        JsonNode body = json.readTree(response.body());
        assertThat(body.at("/error/code").stringValue()).isEqualTo(code);
        assertThat(body.get("error").propertyNames()).containsExactlyInAnyOrder("code", "message", "field", "request_id");
    }

    private String login() throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"learner-a@example.invalid\",\"password\":\"" + PASSWORD + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }

    private HttpResponse<String> upload(String cookie, byte[] resume, boolean chunked) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"resume_file\"; filename=\"resume.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(resume);
        body.write(("\r\n--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"vacancy_text\"\r\n\r\nJunior\r\n--"
                + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        byte[] bytes = body.toByteArray();
        HttpRequest.BodyPublisher publisher = chunked
                ? HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(bytes))
                : HttpRequest.BodyPublishers.ofByteArray(bytes);
        HttpRequest.Builder request = HttpRequest.newBuilder(uri("/api/v1/analyses"))
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(publisher);
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static byte[] filled(int size) {
        byte[] bytes = new byte[size];
        Arrays.fill(bytes, (byte) 'a');
        return bytes;
    }

    private record RawResponse(int status, String headers, String body) {
    }

    private RawResponse raw(String request) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            InputStream in = socket.getInputStream();
            String all = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            int split = all.indexOf("\r\n\r\n");
            String head = all.substring(0, split);
            String rest = all.substring(split + 4);
            int status = Integer.parseInt(head.substring(9, 12));
            String bodyText = head.toLowerCase().contains("transfer-encoding: chunked") ? dechunk(rest) : rest;
            return new RawResponse(status, head, bodyText);
        }
    }

    private static String dechunk(String chunked) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (true) {
            int lineEnd = chunked.indexOf("\r\n", i);
            int size = Integer.parseInt(chunked.substring(i, lineEnd).trim(), 16);
            if (size == 0) {
                return out.toString();
            }
            out.append(chunked, lineEnd + 2, lineEnd + 2 + size);
            i = lineEnd + 2 + size + 2;
        }
    }
}
