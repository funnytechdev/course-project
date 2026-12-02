package edu.cvmatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.cvmatch.support.ApiTestSupport;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Our counterpart of checks/lesson-03/fault-lab/persistence.py: reading a stored analysis
 * must return the saved score and never call the scorer again. The scorer is switched to a
 * different answer after the create, so a GET that recomputed would be caught.
 */
class ReadInvariantTest extends ApiTestSupport {

    @Test
    @DisplayName("GET and list return the stored score and never recompute it")
    void readDoesNotRecompute() throws Exception {
        Cookie session = login(LEARNER_A);
        score.score = 0;
        String id = createdId(session);
        assertThat(score.calls.get()).as("scored once on create").isEqualTo(1);

        // A recomputing GET would now return 100.
        score.score = 100;
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/v1/analyses/" + id).cookie(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.score").value(0));
        }
        mvc.perform(get("/api/v1/analyses").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].analysis_id").value(id))
                .andExpect(jsonPath("$.items[0].result.score").value(0));

        assertThat(score.calls.get()).as("reads never call the scorer").isEqualTo(1);
    }
}
