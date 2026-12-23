package edu.cvmatch.web;

import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/** Log only fixed stage names, status codes, counters and the validated request id. */
public final class AnalysisEvents {
    private static final Logger LOG = LoggerFactory.getLogger(AnalysisEvents.class);

    private AnalysisEvents() {}

    public static void record(String stage, String status, long start) {
        record(stage, status, start, 0, null);
    }

    public static void record(String stage, String status, long start, int attempt, String category) {
        at(stage, status, start, System.nanoTime(), attempt, category);
    }

    public static void at(String stage, String status, long start, long end, int attempt, String category) {
        LOG.info("operation=createAnalysis stage={} status={} duration_ms={} correlation_id={}{}{}",
                stage, status, TimeUnit.NANOSECONDS.toMillis(end - start),
                MDC.get("request_id"), attempt == 0 ? "" : " attempt=" + attempt,
                category == null ? "" : " category=" + category);
    }
}
