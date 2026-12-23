package edu.cvmatch.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/** All tunable limits of the service in one place (see application.properties). */
@ConfigurationProperties("cvmatch")
public record CvMatchProperties(
        @DefaultValue Upload upload,
        @DefaultValue Session session,
        @DefaultValue Login login,
        @DefaultValue Score score,
        @DefaultValue Schema schema) {

    public record Upload(
            @DefaultValue("128KB") DataSize maxFileSize,
            @DefaultValue("512KB") DataSize maxRequestSize) {
        public Upload {
            requirePositive(maxFileSize.toBytes(), "cvmatch.upload.max-file-size");
            if (maxRequestSize.toBytes() <= maxFileSize.toBytes()) {
                throw new IllegalArgumentException("cvmatch.upload.max-request-size must exceed max-file-size");
            }
        }
    }

    public record Session(
            @DefaultValue("PT1H") Duration ttl,
            @DefaultValue("P1D") Duration expiredRetention,
            @DefaultValue("false") boolean cookieSecure) {
        public Session {
            requirePositive(ttl.toSeconds(), "cvmatch.session.ttl");
            if (expiredRetention.isNegative()) {
                throw new IllegalArgumentException("cvmatch.session.expired-retention must not be negative");
            }
        }
    }

    public record Login(
            @DefaultValue("5") int maxFailures,
            @DefaultValue("PT15M") Duration window,
            @DefaultValue("PT15M") Duration lockout,
            @DefaultValue("100") int maxFailuresPerClient) {
        public Login {
            requirePositive(maxFailures, "cvmatch.login.max-failures");
            requirePositive(maxFailuresPerClient, "cvmatch.login.max-failures-per-client");
            requirePositive(window.toSeconds(), "cvmatch.login.window");
            requirePositive(lockout.toSeconds(), "cvmatch.login.lockout");
        }
    }

    public record Score(URI baseUrl, Duration timeout) {
        public Score {
            if (!isOrigin(baseUrl)) {
                throw new IllegalArgumentException("DS_BASE_URL requires an HTTP(S) origin");
            }
            if (timeout == null || timeout.toMillis() < 1) {
                throw new IllegalArgumentException("DS_TIMEOUT must be at least 1ms");
            }
        }
    }

    static boolean isOrigin(URI uri) {
        return uri != null && ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                && uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawPath().isEmpty()
                && uri.getRawQuery() == null && uri.getRawFragment() == null
                && uri.getPort() != 0 && uri.getPort() <= 65535;
    }

    public record Schema(@DefaultValue("true") boolean apply) {
    }

    private static void requirePositive(long value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
