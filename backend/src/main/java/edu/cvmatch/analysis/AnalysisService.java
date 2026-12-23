package edu.cvmatch.analysis;

import edu.cvmatch.web.AnalysisEvents;
import edu.cvmatch.web.ApiException;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class AnalysisService {

    private final AnalysisRepository analyses;
    private final ScoreCalculator scorer;

    public AnalysisService(AnalysisRepository analyses, ScoreCalculator scorer) {
        this.analyses = analyses;
        this.scorer = scorer;
    }

    /**
     * Synchronous create, as in the reference: score now, store, return 201 with the result.
     * There is no idempotency key, so sending the same input twice creates two records.
     */
    public Analysis create(long ownerId, String resumeText, String vacancyText) {
        int score = scorer.score(resumeText, vacancyText);
        if (score < 0 || score > 100) {
            throw ApiException.dependencyFailed();
        }
        long start = System.nanoTime();
        try {
            Analysis saved = analyses.insert(ownerId, resumeText, vacancyText, scorer.source(), score);
            AnalysisEvents.record("insert", "ok", start);
            return saved;
        } catch (DataAccessException | StoredResultInvalidException e) {
            AnalysisEvents.record("insert", "failed", start, 0, "analysis_store_failed");
            throw ApiException.operationFailed("analysis_store_failed", "Analysis could not be stored");
        }
    }

    public List<Analysis> list(long ownerId) {
        try {
            return analyses.listByOwner(ownerId);
        } catch (DataAccessException | StoredResultInvalidException e) {
            throw ApiException.operationFailed("analysis_list_failed", "Analyses could not be loaded");
        }
    }

    /** 404 if there is no such record, 403 if it belongs to someone else. */
    public Analysis get(long callerId, long analysisId) {
        Optional<Analysis> found;
        try {
            found = analyses.findById(analysisId);
        } catch (DataAccessException | StoredResultInvalidException e) {
            throw ApiException.operationFailed("analysis_lookup_failed", "Analysis could not be loaded");
        }
        Analysis analysis = found.orElseThrow(() -> ApiException.notFound("Analysis not found"));
        if (analysis.ownerId() != callerId) {
            throw ApiException.forbidden();
        }
        return analysis;
    }
}
