package edu.cvmatch.auth;

import static org.assertj.core.api.Assertions.assertThat;

import edu.cvmatch.config.CvMatchProperties;
import edu.cvmatch.support.FakeSessionRepository;
import edu.cvmatch.support.MutableClock;
import java.security.SecureRandom;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/** Mirrors the reference TestSessionLifecycle, plus the expired/unknown distinction. */
class SessionLifecycleTest {

    private final MutableClock clock = new MutableClock();
    private final FakeSessionRepository repository = new FakeSessionRepository();
    private final SessionService sessions = new SessionService(repository, clock, new SecureRandom(), properties());

    static CvMatchProperties properties() {
        return new CvMatchProperties(
                new CvMatchProperties.Upload(DataSize.ofKilobytes(128), DataSize.ofKilobytes(512)),
                new CvMatchProperties.Session(Duration.ofHours(1), Duration.ofDays(1), false),
                new CvMatchProperties.Login(5, Duration.ofMinutes(15), Duration.ofMinutes(15), 100),
                new CvMatchProperties.Score(java.net.URI.create("http://ds:8090"), Duration.ofSeconds(3)),
                new CvMatchProperties.Schema(false));
    }

    @Test
    void createLookupRevoke() {
        SessionService.NewSession created = sessions.create(1);
        assertThat(created.token()).matches("[A-Za-z0-9_-]{43}");
        assertThat(created.cookieMaxAge()).as("cookie outlives the session by the retention period")
                .isEqualTo(created.ttl().plus(Duration.ofDays(1)));
        assertThat(sessions.lookup(created.token())).isInstanceOfSatisfying(SessionService.Lookup.Valid.class,
                valid -> assertThat(valid.userId()).isEqualTo(1));

        sessions.revokeToken(created.token());
        assertThat(sessions.lookup(created.token())).isInstanceOf(SessionService.Lookup.Unknown.class);
    }

    @Test
    void expiredIsReportedAsExpiredNotUnknown() {
        String token = sessions.create(1).token();
        clock.advance(Duration.ofMinutes(59));
        assertThat(sessions.lookup(token)).isInstanceOf(SessionService.Lookup.Valid.class);
        clock.advance(Duration.ofMinutes(1));
        assertThat(sessions.lookup(token)).isInstanceOf(SessionService.Lookup.Expired.class);
    }

    @Test
    void onlyTheHashIsStored() {
        String token = sessions.create(7).token();
        assertThat(repository.findByTokenHash(token)).isEmpty();
        assertThat(repository.findByTokenHash(SessionService.hash(token))).isPresent();
    }

    @Test
    void tokensAreUniqueAndMalformedValuesAreUnknown() {
        assertThat(sessions.create(1).token()).isNotEqualTo(sessions.create(1).token());
        assertThat(sessions.lookup(null)).isInstanceOf(SessionService.Lookup.Unknown.class);
        assertThat(sessions.lookup("")).isInstanceOf(SessionService.Lookup.Unknown.class);
        assertThat(sessions.lookup("../../etc/passwd")).isInstanceOf(SessionService.Lookup.Unknown.class);
        assertThat(sessions.lookup("A".repeat(43))).isInstanceOf(SessionService.Lookup.Unknown.class);
    }

    @Test
    void longExpiredRowsAreRemovedOnNextLogin() {
        sessions.create(1);
        clock.advance(Duration.ofHours(1).plus(Duration.ofDays(1)).plusSeconds(1));
        sessions.create(2);
        assertThat(repository.size()).isEqualTo(1);
    }
}
