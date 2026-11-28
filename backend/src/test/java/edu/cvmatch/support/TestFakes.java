package edu.cvmatch.support;

import edu.cvmatch.analysis.ScoreCalculator;
import edu.cvmatch.health.DatabaseHealth;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** In-memory replacements for everything that would talk to PostgreSQL, plus a hand-driven clock. */
@TestConfiguration(proxyBeanMethods = false)
public class TestFakes {

    /** Deterministic score; counts calls so tests can prove that GET never recomputes. */
    public static class FixedScore implements ScoreCalculator {
        public volatile int score = 42;
        public final AtomicInteger calls = new AtomicInteger();

        @Override
        public String source() {
            return "random-v1";
        }

        @Override
        public int score(String resumeText, String vacancyText) {
            calls.incrementAndGet();
            return score;
        }
    }

    public static class SwitchableHealth implements DatabaseHealth {
        public volatile boolean ready = true;

        @Override
        public boolean isReady() {
            return ready;
        }
    }

    @Bean
    @Primary
    MutableClock testClock() {
        return new MutableClock();
    }

    @Bean
    @Primary
    FakeUserRepository fakeUserRepository() {
        return new FakeUserRepository();
    }

    @Bean
    @Primary
    FakeSessionRepository fakeSessionRepository() {
        return new FakeSessionRepository();
    }

    @Bean
    @Primary
    FakeAnalysisRepository fakeAnalysisRepository(MutableClock clock) {
        return new FakeAnalysisRepository(clock);
    }

    @Bean
    @Primary
    SwitchableHealth switchableHealth() {
        return new SwitchableHealth();
    }

    @Bean
    @Primary
    FixedScore fixedScore() {
        return new FixedScore();
    }
}
