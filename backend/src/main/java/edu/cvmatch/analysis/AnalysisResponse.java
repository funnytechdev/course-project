package edu.cvmatch.analysis;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Public {@code Analysis} — the same five fields as the reference; the resume text is never returned. */
public record AnalysisResponse(
        @JsonProperty("analysis_id") String analysisId,
        @JsonProperty("vacancy_text") String vacancyText,
        @JsonProperty("created_at") String createdAt,
        @JsonProperty("score_source") String scoreSource,
        @JsonProperty("result") Result result) {

    public record Result(@JsonProperty("score") int score) {
    }

    public record ListResponse(@JsonProperty("items") List<AnalysisResponse> items) {
    }

    public static AnalysisResponse of(Analysis a) {
        return new AnalysisResponse(
                Long.toString(a.id()),
                a.vacancyText(),
                DateTimeFormatter.ISO_INSTANT.format(a.createdAt()),
                a.scoreSource(),
                new Result(a.score()));
    }
}
