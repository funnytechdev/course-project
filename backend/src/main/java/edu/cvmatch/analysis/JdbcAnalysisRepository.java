package edu.cvmatch.analysis;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
class JdbcAnalysisRepository implements AnalysisRepository {

    private static final String COLUMNS = "analysis_id, user_id, vacancy_text, created_at, score_source, result::text AS result";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcAnalysisRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Analysis insert(long ownerId, String resumeText, String vacancyText, String scoreSource, int score) {
        String result = "{\"score\":" + score + "}";
        return jdbc.sql("INSERT INTO analyses(user_id, resume_text, vacancy_text, result, score_source) "
                        + "VALUES (?, ?, ?, CAST(? AS jsonb), ?) RETURNING " + COLUMNS)
                .params(ownerId, resumeText, vacancyText, result, scoreSource)
                .query(this::map)
                .single();
    }

    @Override
    public List<Analysis> listByOwner(long ownerId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM analyses WHERE user_id = ? "
                        + "ORDER BY created_at DESC, analysis_id DESC")
                .param(ownerId)
                .query(this::map)
                .list();
    }

    @Override
    public Optional<Analysis> findById(long analysisId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM analyses WHERE analysis_id = ?")
                .param(analysisId)
                .query(this::map)
                .optional();
    }

    private Analysis map(ResultSet rs, int row) throws SQLException {
        return new Analysis(
                rs.getLong("analysis_id"),
                rs.getLong("user_id"),
                rs.getString("vacancy_text"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getString("score_source"),
                scoreOf(rs.getString("result")));
    }

    /** Same rule as the reference validateStoredScoreOnly: exactly {"score": integer 0..100}. */
    private int scoreOf(String result) {
        JsonNode node;
        try {
            node = json.readTree(result);
        } catch (JacksonException e) {
            throw new StoredResultInvalidException("stored result is not JSON");
        }
        if (node == null || !node.isObject() || node.size() != 1 || !node.has("score")) {
            throw new StoredResultInvalidException("stored result must be exactly {\"score\": n}");
        }
        JsonNode score = node.get("score");
        if (!score.isIntegralNumber() || !score.canConvertToInt()
                || score.asInt() < 0 || score.asInt() > 100) {
            throw new StoredResultInvalidException("stored score must be an integer 0..100");
        }
        return score.asInt();
    }
}
