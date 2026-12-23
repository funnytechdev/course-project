package edu.cvmatch.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.cvmatch.auth.LoginAttemptLimiter;
import edu.cvmatch.auth.SessionCookies;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockPart;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full Spring MVC stack (filters, interceptor, advice, error controller) over MockMvc,
 * with in-memory repositories instead of PostgreSQL. No Docker needed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestFakes.class)
public abstract class ApiTestSupport {

    public static final String LEARNER_A = "learner-a@example.invalid";
    public static final String LEARNER_B = "learner-b@example.invalid";
    /** Synthetic test value only. */
    public static final String PASSWORD = "synthetic-test-value";
    private static final JsonMapper STRICT_JSON = JsonMapper.builder().build();
    private static final String HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);

    @Autowired protected MockMvc mvc;
    @Autowired protected JsonMapper json;
    @Autowired protected MutableClock clock;
    @Autowired protected FakeUserRepository users;
    @Autowired protected FakeSessionRepository sessions;
    @Autowired protected FakeAnalysisRepository analyses;
    @Autowired protected TestFakes.FixedScore score;
    @Autowired protected TestFakes.SwitchableHealth health;
    @Autowired protected LoginAttemptLimiter limiter;

    protected long learnerA;
    protected long learnerB;

    @BeforeEach
    void resetFakes() {
        clock.reset();
        users.reset();
        sessions.reset();
        analyses.reset();
        score.score = 42;
        score.calls.set(0);
        health.ready = true;
        // A successful login clears the per-account counter; make both accounts start clean.
        limiter.recordSuccess(LEARNER_A);
        limiter.recordSuccess(LEARNER_B);
        learnerA = users.add(LEARNER_A, HASH).id();
        learnerB = users.add(LEARNER_B, HASH).id();
    }

    // ---- requests ----

    protected ResultActions loginRequest(String email, String password, Cookie... cookies) throws Exception {
        String body = json.writeValueAsString(Map.of("email", email, "password", password));
        var request = post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body);
        if (cookies.length > 0) {
            request.cookie(cookies);
        }
        return mvc.perform(request);
    }

    /** Logs in and returns the session cookie. */
    protected Cookie login(String email) throws Exception {
        MvcResult result = loginRequest(email, PASSWORD).andExpect(status().isOk()).andReturn();
        Cookie cookie = result.getResponse().getCookie(SessionCookies.NAME);
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isNotEmpty();
        return cookie;
    }

    protected ResultActions createAnalysis(Cookie session, byte[] resume, String fileName, String vacancy)
            throws Exception {
        var request = multipart("/api/v1/analyses")
                .part(new MockPart("resume_file", fileName, resume, MediaType.TEXT_PLAIN))
                .part(new MockPart("vacancy_text", vacancy.getBytes(StandardCharsets.UTF_8)));
        if (session != null) {
            request.cookie(session);
        }
        return mvc.perform(request);
    }

    protected ResultActions createAnalysis(Cookie session, String resume) throws Exception {
        return createAnalysis(session, resume.getBytes(StandardCharsets.UTF_8), "resume.txt", "Junior: Java, PostgreSQL");
    }

    /** Creates an analysis for the session and returns its id. */
    protected String createdId(Cookie session) throws Exception {
        String body = createAnalysis(session, "Synthetic resume: Java, PostgreSQL")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("analysis_id").stringValue();
    }

    // ---- assertions ----

    /** The single error envelope: code, message, field, request_id (= X-Request-ID), no-store. */
    protected static ResultMatcher error(int status, String code) {
        return result -> {
            status().is(status).match(result);
            jsonPath("$.error.code").value(code).match(result);
            jsonPath("$.error.message").isString().match(result);
            jsonPath("$.error.request_id").isString().match(result);
            JsonNode error = STRICT_JSON.readTree(result.getResponse().getContentAsByteArray()).get("error");
            // Exactly the four keys; "field" is present even when null.
            assertThat(error.propertyNames()).containsExactlyInAnyOrder("code", "message", "field", "request_id");
            header().string("Cache-Control", "no-store").match(result);
            String requestId = result.getResponse().getHeader("X-Request-ID");
            assertThat(requestId).isNotBlank();
            header().string("X-Correlation-Id", requestId).match(result);
            jsonPath("$.error.request_id").value(requestId).match(result);
            assertThat(result.getResponse().getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        };
    }

    protected static ResultMatcher errorField(String field) {
        return jsonPath("$.error.field").value(field);
    }

    protected JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }
}
