package edu.cvmatch.health;

import edu.cvmatch.web.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** GET /health: 200 {"status":"ok"} or 503 not_ready. Not part of the public contract. */
@RestController
class HealthController {

    private final DatabaseHealth database;

    HealthController(DatabaseHealth database) {
        this.database = database;
    }

    @GetMapping("/health")
    Map<String, String> health() {
        if (!database.isReady()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "not_ready", "Database unavailable");
        }
        return Map.of("status", "ok");
    }
}
