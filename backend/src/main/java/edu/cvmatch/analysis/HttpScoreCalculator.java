package edu.cvmatch.analysis;

import edu.cvmatch.config.CvMatchProperties;
import edu.cvmatch.web.ApiException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
class HttpScoreCalculator implements ScoreCalculator {
    private final Duration timeout;
    private final HttpClient client;
    private final URI endpoint;
    private final JsonMapper json;

    HttpScoreCalculator(CvMatchProperties properties, JsonMapper json) {
        this.endpoint = properties.score().baseUrl().resolve("/score");
        this.timeout = properties.score().timeout();
        this.client = HttpClient.newBuilder().connectTimeout(timeout).build();
        this.json = json;
    }

    @Override
    public String source() {
        return "score-v1";
    }

    @Override
    public int score(String resumeText, String vacancyText) {
        var body = json.writeValueAsBytes(Map.of("resume_text", resumeText, "vacancy_text", vacancyText));
        var request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        var handler = HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(), 16 * 1024);
        var pending = client.sendAsync(request, handler);
        try {
            var response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() != 200) throw ApiException.dependencyFailed();
            var result = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(response.body());
            return ScoreCalculator.readScore(result);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.dependencyFailed();
        } catch (ExecutionException | TimeoutException | JacksonException | StoredResultInvalidException e) {
            throw ApiException.dependencyFailed();
        } finally {
            pending.cancel(true);
        }
    }
}
