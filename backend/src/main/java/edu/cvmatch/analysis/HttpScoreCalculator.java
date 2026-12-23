package edu.cvmatch.analysis;

import edu.cvmatch.config.CvMatchProperties;
import edu.cvmatch.web.AnalysisEvents;
import edu.cvmatch.web.ApiException;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.UnexpectedEndOfInputException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
class HttpScoreCalculator implements ScoreCalculator {
    private static final String INVALID = "invalid_response";
    private static final String INCOMPLETE = "incomplete_response";
    private static final String UNAVAILABLE = "unavailable";
    private static final String TIMEOUT = "timeout";
    private final Duration timeout;
    private final HttpClient client;
    private final URI endpoint;
    private final JsonMapper json;

    HttpScoreCalculator(CvMatchProperties properties, JsonMapper json) {
        this.endpoint = properties.score().baseUrl().resolve("/score");
        this.timeout = properties.score().timeout();
        // A stopped Compose service can leave a cached address that silently drops SYNs.
        Duration connect = Duration.ofMillis(Math.min(1000, timeout.toMillis()));
        this.client = HttpClient.newBuilder().connectTimeout(connect).build();
        this.json = json;
    }

    @Override
    public String source() {
        return "score-v1";
    }

    @Override
    public int score(String resumeText, String vacancyText) {
        var body = json.writeValueAsBytes(Map.of("resume_text", resumeText, "vacancy_text", vacancyText));
        String id = MDC.get("request_id");
        var request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("X-Correlation-Id", id != null ? id : UUID.randomUUID().toString())
                .header("Content-Type", "application/json");
        for (int attempt = 1; ; attempt++) {
            if (Thread.currentThread().isInterrupted()) throw ApiException.dependencyFailed(UNAVAILABLE);
            AnalysisEvents.record("ds_call", "started", System.nanoTime(), attempt, null);
            long start = System.nanoTime();
            try {
                byte[] result = send(request, body);
                long received = System.nanoTime();
                int value = parse(result);
                AnalysisEvents.at("ds_result", "200", start, received, attempt, null);
                return value;
            } catch (Failure failure) {
                AnalysisEvents.record("ds_result", failure.status, start, attempt, failure.category);
                if (!failure.transientError || attempt == 2) throw ApiException.dependencyFailed(failure.category);
                try {
                    Thread.sleep(200);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw ApiException.dependencyFailed(UNAVAILABLE);
                }
            }
        }
    }

    private byte[] send(HttpRequest.Builder builder, byte[] body) {
        // DNS may stall before HttpClient's TCP timer starts. A response timeout
        // is possible only once the transport has asked for the request body.
        var sending = new AtomicBoolean();
        var publisher = HttpRequest.BodyPublishers.ofInputStream(() -> {
            sending.set(true);
            return new ByteArrayInputStream(body);
        });
        var request = builder.POST(HttpRequest.BodyPublishers.fromPublisher(publisher, body.length)).build();
        var handler = new ScoreBodyHandler();
        var pending = new FutureTask<>(() -> client.send(request, handler));
        Thread.startVirtualThread(pending);
        try {
            var response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            int status = response.statusCode();
            if (status != 200) throw new Failure(UNAVAILABLE, Integer.toString(status), status == 503);
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure(UNAVAILABLE, "interrupted", false);
        } catch (TimeoutException e) {
            throw new Failure(sending.get() ? TIMEOUT : UNAVAILABLE, "failed", true);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof HttpConnectTimeoutException) throw new Failure(UNAVAILABLE, "failed", true);
            if (e.getCause() instanceof HttpTimeoutException) {
                throw new Failure(sending.get() ? TIMEOUT : UNAVAILABLE, "failed", true);
            }
            if (handler.oversize) throw new Failure(INVALID, "failed", false);
            if (handler.receivedHeaders) throw new Failure(INCOMPLETE, "failed", false);
            throw new Failure(UNAVAILABLE, "failed", true);
        } finally {
            pending.cancel(true);
        }
    }

    private int parse(byte[] bytes) {
        try {
            var result = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(bytes);
            if (result == null || result.isMissingNode() || (result.isObject() && !result.hasNonNull("score"))) {
                throw new Failure(INCOMPLETE, "200", false);
            }
            return ScoreCalculator.readScore(result);
        } catch (UnexpectedEndOfInputException e) {
            throw new Failure(INCOMPLETE, "200", false);
        } catch (JacksonException | StoredResultInvalidException e) {
            throw new Failure(INVALID, "200", false);
        }
    }

    private static final class Failure extends RuntimeException {
        final String category;
        final String status;
        final boolean transientError;

        Failure(String category, String status, boolean transientError) {
            this.category = category;
            this.status = status;
            this.transientError = transientError;
        }
    }
}
