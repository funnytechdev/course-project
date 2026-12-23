package edu.cvmatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import edu.cvmatch.support.ApiTestSupport;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.MDC;

class CorrelationTest extends ApiTestSupport {
    @ParameterizedTest
    @CsvSource({",,", "bad!,short,", "bad!,fallback-id,fallback-id", "priority-id,fallback-id,priority-id"})
    void sharesOneValidatedId(String correlation, String legacy, String expected) throws Exception {
        var request = get("/api/v1/me");
        if (correlation != null) request.header("X-Correlation-Id", correlation);
        if (legacy != null) request.header("X-Request-ID", legacy);
        var response = mvc.perform(request).andExpect(error(401, "unauthorized")).andReturn().getResponse();
        String id = response.getHeader("X-Request-ID");
        assertThat(id).isEqualTo(expected == null ? UUID.fromString(id).toString() : expected);
        assertThat(MDC.get("request_id")).isNull();
    }
}
