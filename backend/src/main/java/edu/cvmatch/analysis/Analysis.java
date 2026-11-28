package edu.cvmatch.analysis;

import java.time.Instant;

/** A stored analysis. The resume text is stored but never returned by the API. */
public record Analysis(long id, long ownerId, String vacancyText, Instant createdAt, String scoreSource, int score) {
}
