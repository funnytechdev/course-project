package edu.cvmatch.support;

import edu.cvmatch.analysis.Analysis;
import edu.cvmatch.analysis.AnalysisRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public class FakeAnalysisRepository implements AnalysisRepository {

    public record Row(Analysis analysis, String resumeText) {
    }

    private final Clock clock;
    private final List<Row> rows = new ArrayList<>();
    private long nextId = 1;

    public FakeAnalysisRepository(Clock clock) {
        this.clock = clock;
    }

    public synchronized void reset() {
        rows.clear();
        nextId = 1;
    }

    public synchronized List<Row> rows() {
        return List.copyOf(rows);
    }

    @Override
    public synchronized Analysis insert(long ownerId, String resumeText, String vacancyText,
                                        String scoreSource, int score) {
        Analysis a = new Analysis(nextId++, ownerId, vacancyText, clock.instant(), scoreSource, score);
        rows.add(new Row(a, resumeText));
        return a;
    }

    @Override
    public synchronized List<Analysis> listByOwner(long ownerId) {
        return rows.stream().map(Row::analysis).filter(a -> a.ownerId() == ownerId)
                .sorted(Comparator.comparing(Analysis::createdAt).thenComparingLong(Analysis::id).reversed())
                .toList();
    }

    @Override
    public synchronized Optional<Analysis> findById(long analysisId) {
        return rows.stream().map(Row::analysis).filter(a -> a.id() == analysisId).findFirst();
    }
}
