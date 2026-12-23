package edu.cvmatch.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import edu.cvmatch.config.CvMatchProperties;
import edu.cvmatch.web.ApiException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

class HttpScoreCalculatorTest {
    private HttpServer server;
    private HttpScoreCalculator scorer;
    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private volatile String reply = "{\"score\":0}";
    private volatile int status = 200;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile boolean recover;
    private volatile boolean stall;
    private volatile boolean truncate;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/score", exchange -> {
            try (exchange) {
                if (!exchange.getRequestMethod().equals("POST") ||
                        !"application/json".equals(exchange.getRequestHeaders().getFirst("Content-Type"))) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
                int attempt = calls.incrementAndGet();
                exchange.sendResponseHeaders(recover && attempt > 1 ? 200 : status, bytes.length + (truncate ? 1 : 0));
                if (stall) {
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                exchange.getResponseBody().write(bytes);
                exchange.getResponseBody().flush();
                if (truncate) {
                    // Give the client time to consume the headers before the socket closes.
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        });
        server.start();
        scorer = calculator(Duration.ofSeconds(3));
    }

    private HttpScoreCalculator calculator(Duration timeout) {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        return new HttpScoreCalculator(new CvMatchProperties(null, null, null,
                new CvMatchProperties.Score(base, timeout), null), json);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 100})
    void sendsBothDocumentsAndAcceptsBoundary(int score) {
        reply = "{\"score\":" + score + "}";
        assertThat(scorer.score("Тестовое резюме", "Тестовая вакансия")).isEqualTo(score);
        assertThat(json.readTree(requestBody.get())).isEqualTo(json.readTree(
                "{\"resume_text\":\"Тестовое резюме\",\"vacancy_text\":\"Тестовая вакансия\"}"));
        assertThat(scorer.source()).isEqualTo("score-v1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "bad", "{\"score\":0,\"score\":1}", "{\"score\":\"0\"}", "{\"score\":1.5}",
            "{\"score\":-1}", "{\"score\":101}", "{\"score\":0,\"extra\":2}", "{\"score\":0}{}"})
    void rejectsMalformedResult(String body) {
        reply = body;
        expectFailure("invalid_response", 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"score\":null}", "{\"score\":1"})
    void missingOrCutOff(String body) {
        reply = body;
        expectFailure("incomplete_response", 1);
    }

    @Test
    void connectionClosedDuringBody() {
        truncate = true;
        expectFailure("incomplete_response", 1);
    }

    @Test
    void boundsResponse() {
        reply += " ".repeat(16384);
        expectFailure("invalid_response", 1);
    }

    @Test
    void timesOutWhileReadingBody() {
        scorer = calculator(Duration.ofMillis(400));
        stall = true;
        expectFailure("timeout", 2);
    }

    @Test
    void recoversOnSecondAttempt() {
        status = 503;
        recover = true;
        assertThat(scorer.score("TXT", "vacancy")).isZero();
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void doesNotRetryOtherHttpErrors() {
        status = 500;
        expectFailure("unavailable", 1);
    }

    @Test
    void rejectsNonSuccessEvenWithValidScore() {
        status = 503;
        expectFailure("unavailable", 2);
    }

    private void expectFailure(String category, int expectedCalls) {
        assertThatThrownBy(() -> scorer.score("TXT", "vacancy")).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status().value()).isEqualTo(502);
            assertThat(e.code()).isEqualTo("dependency_failed");
            assertThat(e.headers()).containsEntry("X-Score-Failure", category);
        });
        assertThat(calls.get()).isEqualTo(expectedCalls);
    }
}
