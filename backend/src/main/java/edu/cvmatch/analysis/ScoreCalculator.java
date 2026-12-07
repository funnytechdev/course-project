package edu.cvmatch.analysis;

import tools.jackson.databind.JsonNode;

/** Source of a new score and the shared wire/storage result format. */
public interface ScoreCalculator {

    /** The value stored in analyses.score_source. */
    String source();

    /** An integer in 0..100. */
    int score(String resumeText, String vacancyText);

    static int readScore(JsonNode result) {
        if (result == null || !result.isObject() || result.size() != 1 || !result.has("score")) {
            throw new StoredResultInvalidException("expected a single score field");
        }
        JsonNode score = result.get("score");
        if (!score.isIntegralNumber() || !score.canConvertToInt() || score.asInt() < 0 || score.asInt() > 100) {
            throw new StoredResultInvalidException("expected an integer score in 0..100");
        }
        return score.asInt();
    }
}
