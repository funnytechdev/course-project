package edu.cvmatch.analysis;

import java.util.List;
import java.util.Optional;

public interface AnalysisRepository {

    Analysis insert(long ownerId, String resumeText, String vacancyText, String scoreSource, int score);

    /** Newest first: created_at DESC, analysis_id DESC. */
    List<Analysis> listByOwner(long ownerId);

    /** Looks the record up regardless of owner, so the service can tell 403 from 404. */
    Optional<Analysis> findById(long analysisId);
}
