package edu.cvmatch.analysis;

/** The score seam. Lesson 02: random; lesson 04 replaces it with the DS service. */
public interface ScoreCalculator {

    /** The value stored in analyses.score_source. */
    String source();

    /** An integer in 0..100. */
    int score(String resumeText, String vacancyText);
}
