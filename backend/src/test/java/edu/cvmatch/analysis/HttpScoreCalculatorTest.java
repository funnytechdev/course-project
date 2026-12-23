package edu.cvmatch.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import edu.cvmatch.config.CvMatchProperties;
import edu.cvmatch.web.ApiException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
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

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/score", exchange -> {
            try (exchange) {
                if (!exchange.getRequestMethod().equals("POST") ||
                        !"application/json".equals(exchange.getRequestHeaders().getFirst("Content-Type"))) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        scorer = new HttpScoreCalculator(new CvMatchProperties(null, null, null,
                new CvMatchProperties.Score(base, java.time.Duration.ofSeconds(3)), null), json);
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
    @ValueSource(strings = {"{}", "null", "bad", "{\"score\":null}", "{\"score\":\"0\"}", "{\"score\":1.5}",
            "{\"score\":-1}", "{\"score\":101}", "{\"score\":0,\"extra\":2}", "{\"score\":0}{}"})
    void rejectsMalformedResult(String body) {
        reply = body;
        expectFailure();
    }

    @Test
    void rejectsNonSuccessEvenWithValidScore() {
        status = 503;
        expectFailure();
    }

    private void expectFailure() {
        assertThatThrownBy(() -> scorer.score("TXT", "vacancy")).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status().value()).isEqualTo(502);
            assertThat(e.code()).isEqualTo("dependency_failed");
        });
    }
}
