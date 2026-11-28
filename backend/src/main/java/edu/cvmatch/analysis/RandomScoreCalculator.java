package edu.cvmatch.analysis;

import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Component;

/** random-v1: the reference behaviour — a uniformly random integer 0..100, inputs ignored. */
@Component
class RandomScoreCalculator implements ScoreCalculator {

    @Override
    public String source() {
        return "random-v1";
    }

    @Override
    public int score(String resumeText, String vacancyText) {
        return ThreadLocalRandom.current().nextInt(101);
    }
}
