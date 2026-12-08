package edu.cvmatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.cvmatch.support.ApiTestSupport;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockPart;
import tools.jackson.databind.JsonNode;

class ApiBehaviourTest extends ApiTestSupport {

    @Nested
    class HappyPath {

        @Test
        @DisplayName("login -> me -> create (201 with result) -> list -> get")
        void fullFlow() throws Exception {
            var loginResult = loginRequest(LEARNER_A, PASSWORD)
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.user_id").value(Long.toString(learnerA)))
                    .andExpect(jsonPath("$.email").value(LEARNER_A))
                    .andReturn();
            String setCookie = loginResult.getResponse().getHeader("Set-Cookie");
            assertThat(setCookie).startsWith("edu_session=").contains("Path=/", "HttpOnly", "SameSite=Lax", "Max-Age=90000");
            Cookie session = loginResult.getResponse().getCookie("edu_session");

            mvc.perform(get("/api/v1/me").cookie(session))
                    .andExpect(status().isOk())
                    .andExpect(content().json("{\"user_id\":\"" + learnerA + "\",\"email\":\"" + LEARNER_A + "\"}", org.springframework.test.json.JsonCompareMode.STRICT));

            score.score = 77;
            JsonNode created = body(createAnalysis(session, "Синтетическое резюме: Java".getBytes(StandardCharsets.UTF_8),
                    "resume.txt", "Вакансия: Java, PostgreSQL")
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", matchesPattern("/api/v1/analyses/[1-9][0-9]*")))
                    .andExpect(jsonPath("$.vacancy_text").value("Вакансия: Java, PostgreSQL"))
                    .andExpect(jsonPath("$.score_source").value("score-v1"))
                    .andExpect(jsonPath("$.result.score").value(77))
                    .andExpect(jsonPath("$.created_at").value("2026-01-01T00:00:00Z")));
            // Exactly the reference fields: the resume text is never echoed.
            assertThat(created.propertyNames())
                    .containsExactlyInAnyOrder("analysis_id", "vacancy_text", "created_at", "score_source", "result");
            assertThat(created.get("result").propertyNames()).containsExactly("score");
            String id = created.get("analysis_id").stringValue();
            assertThat(analyses.rows().getFirst().resumeText()).isEqualTo("Синтетическое резюме: Java");

            clock.advance(Duration.ofSeconds(5));
            String newer = createdId(session);

            mvc.perform(get("/api/v1/analyses").cookie(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.items[0].analysis_id").value(newer))
                    .andExpect(jsonPath("$.items[1].analysis_id").value(id));

            int callsBefore = score.calls.get();
            mvc.perform(get("/api/v1/analyses/" + id).cookie(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.analysis_id").value(id))
                    .andExpect(jsonPath("$.result.score").value(77));
            assertThat(score.calls.get()).as("GET reads the stored result").isEqualTo(callsBefore);
        }

        @Test
        @DisplayName("empty list is {\"items\":[]}")
        void emptyList() throws Exception {
            mvc.perform(get("/api/v1/analyses").cookie(login(LEARNER_A)))
                    .andExpect(status().isOk())
                    .andExpect(content().json("{\"items\":[]}", org.springframework.test.json.JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("JSON with charset parameter and a UTF-8 BOM resume are accepted")
        void lenientButSafeInputs() throws Exception {
            mvc.perform(post("/api/v1/auth/login").contentType("application/json; charset=utf-8")
                            .content("{\"email\":\" " + LEARNER_A + " \",\"password\":\"" + PASSWORD + "\"}"))
                    .andExpect(status().isOk());
            Cookie session = login(LEARNER_A);
            createAnalysis(session, "﻿Резюме".getBytes(StandardCharsets.UTF_8), "cv", "Junior")
                    .andExpect(status().isCreated());
            assertThat(analyses.rows().getFirst().resumeText()).isEqualTo("Резюме");
        }
    }

    @Nested
    class Login {

        @Test
        @DisplayName("after 5 failures: 429 too_many_attempts with Retry-After, even with the right password")
        void rateLimit() throws Exception {
            for (int i = 0; i < 5; i++) {
                loginRequest(LEARNER_B, "wrong-password-" + i).andExpect(error(401, "invalid_login"));
            }
            var limited = loginRequest(LEARNER_B, PASSWORD)
                    .andExpect(error(429, "too_many_attempts"))
                    .andExpect(header().string("Retry-After", "900"))
                    .andReturn();
            assertThat(limited.getResponse().getHeader("Set-Cookie")).isNull();

            clock.advance(Duration.ofMinutes(10));
            loginRequest(LEARNER_B, PASSWORD).andExpect(header().string("Retry-After", "300"));

            clock.advance(Duration.ofMinutes(5));
            loginRequest(LEARNER_B, PASSWORD).andExpect(status().isOk());
            // A success resets the counter.
            loginRequest(LEARNER_B, "wrong").andExpect(error(401, "invalid_login"));
            loginRequest(LEARNER_B, PASSWORD).andExpect(status().isOk());
        }

        @Test
        @DisplayName("unknown accounts are limited too (no enumeration through the limiter)")
        void rateLimitUnknownAccount() throws Exception {
            for (int i = 0; i < 5; i++) {
                loginRequest("ghost@example.invalid", "x").andExpect(error(401, "invalid_login"));
            }
            loginRequest("ghost@example.invalid", "x").andExpect(error(429, "too_many_attempts"));
            loginRequest(" GHOST@example.invalid ", "x").andExpect(error(429, "too_many_attempts"));
        }

        @Test
        @DisplayName("failures older than the window are forgotten")
        void windowExpires() throws Exception {
            for (int i = 0; i < 4; i++) {
                loginRequest(LEARNER_A, "wrong").andExpect(status().isUnauthorized());
            }
            clock.advance(Duration.ofMinutes(16));
            loginRequest(LEARNER_A, "wrong").andExpect(status().isUnauthorized());
            loginRequest(LEARNER_A, PASSWORD).andExpect(status().isOk());
        }

        @Test
        @DisplayName("login revokes the session that came with it")
        void loginRevokesPreviousSession() throws Exception {
            Cookie first = login(LEARNER_A);
            Cookie second = loginRequest(LEARNER_A, PASSWORD, first).andExpect(status().isOk())
                    .andReturn().getResponse().getCookie("edu_session");
            assertThat(second.getValue()).isNotEqualTo(first.getValue());
            mvc.perform(get("/api/v1/me").cookie(first)).andExpect(error(401, "unauthorized"));
            mvc.perform(get("/api/v1/me").cookie(second)).andExpect(status().isOk());
            assertThat(sessions.size()).isEqualTo(1);
        }

        @ParameterizedTest(name = "broken JSON {0} -> 400 invalid_input")
        @ValueSource(strings = {
                "{", "", "null", "[]", "\"x\"", "{\"email\":1,\"password\":\"p\"}",
                "{\"email\":\"a@b\",\"password\":\"p\"} {}", "{\"email\":\"a@b\",\"email\":\"c@d\",\"password\":\"p\"}",
                "{\"email\":\"a@b\",\"password\":\"p\",\"admin\":true}", "{\"email\":\"no-at\",\"password\":\"p\"}",
                "{\"email\":\"a@b\",\"password\":\"\"}", "{\"email\":\"a@b\"}", "{\"password\":\"p\"}"})
        void brokenJson(String body) throws Exception {
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(error(400, "invalid_input"))
                    .andExpect(jsonPath("$.error.message").value("Email and password are required"));
        }

        @Test
        @DisplayName("password over 72 bytes -> 400 (BCrypt limit), field = password")
        void longPassword() throws Exception {
            loginRequest(LEARNER_A, "я".repeat(37)).andExpect(error(400, "invalid_input")).andExpect(errorField("password"));
        }

        @Test
        @DisplayName("not JSON -> 415 (from Spring itself), body over 8 KiB -> 413")
        void mediaTypeAndSize() throws Exception {
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.TEXT_PLAIN).content("x"))
                    .andExpect(error(415, "unsupported_media_type"));
            mvc.perform(post("/api/v1/auth/login").content("{}"))
                    .andExpect(error(415, "unsupported_media_type"));
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(new byte[8 * 1024 + 1]))
                    .andExpect(error(413, "payload_too_large"));
        }
    }

    @Nested
    class Logout {

        @Test
        @DisplayName("logout: 204, cookie expired, session gone; second logout is 401")
        void logout() throws Exception {
            Cookie session = login(LEARNER_A);
            var result = mvc.perform(post("/api/v1/auth/logout").cookie(session))
                    .andExpect(status().isNoContent())
                    .andReturn();
            assertThat(result.getResponse().getContentAsByteArray()).isEmpty();
            assertThat(result.getResponse().getHeader("Set-Cookie")).contains("edu_session=", "Max-Age=0", "Path=/");
            assertThat(sessions.size()).isZero();
            mvc.perform(get("/api/v1/me").cookie(session)).andExpect(error(401, "unauthorized"));
            mvc.perform(post("/api/v1/auth/logout").cookie(session)).andExpect(error(401, "unauthorized"));
        }

        @Test
        @DisplayName("a session whose user disappeared is ended on /me")
        void deletedUser() throws Exception {
            Cookie session = login(LEARNER_A);
            users.remove(learnerA);
            mvc.perform(get("/api/v1/me").cookie(session)).andExpect(error(401, "unauthorized"));
            assertThat(sessions.size()).isZero();
        }
    }

    @Nested
    class Analyses {

        @ParameterizedTest(name = "id {0} -> 400 invalid_id")
        @ValueSource(strings = {"abc", "0", "007", "-1", "1.5", "9223372036854775808", "99999999999999999999", "%20"})
        void invalidId(String id) throws Exception {
            mvc.perform(get("/api/v1/analyses/" + id).cookie(login(LEARNER_A)))
                    .andExpect(error(400, "invalid_id"))
                    .andExpect(errorField("analysis_id"));
        }

        @Test
        @DisplayName("largest bigint that does not exist -> 404 not_found")
        void notFound() throws Exception {
            Cookie session = login(LEARNER_A);
            mvc.perform(get("/api/v1/analyses/9223372036854775807").cookie(session))
                    .andExpect(error(404, "not_found"))
                    .andExpect(jsonPath("$.error.message").value("Analysis not found"));
            mvc.perform(get("/api/v1/analyses/1").cookie(session)).andExpect(error(404, "not_found"));
        }

        @Test
        @DisplayName("not multipart -> 415 unsupported_media_type, after the session check")
        void notMultipart() throws Exception {
            mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(error(401, "unauthorized"));
            mvc.perform(post("/api/v1/analyses").cookie(login(LEARNER_A))
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(error(415, "unsupported_media_type"))
                    .andExpect(jsonPath("$.error.message").value("Expected multipart/form-data"));
        }

        @Test
        @DisplayName("form shape: missing, duplicated, unexpected or mis-typed parts -> 400 invalid_input")
        void formShape() throws Exception {
            Cookie session = login(LEARNER_A);
            byte[] text = "Synthetic".getBytes(StandardCharsets.UTF_8);
            // no vacancy
            mvc.perform(multipart("/api/v1/analyses").cookie(session)
                            .part(new MockPart("resume_file", "r.txt", text, MediaType.TEXT_PLAIN)))
                    .andExpect(error(400, "invalid_input")).andExpect(errorField("vacancy_text"));
            // no resume
            mvc.perform(multipart("/api/v1/analyses").cookie(session).part(new MockPart("vacancy_text", text)))
                    .andExpect(error(400, "invalid_input")).andExpect(errorField("resume_file"));
            // resume sent as a plain field (no filename)
            mvc.perform(multipart("/api/v1/analyses").cookie(session)
                            .part(new MockPart("resume_file", text), new MockPart("vacancy_text", text)))
                    .andExpect(error(400, "invalid_input"));
            // two resumes
            mvc.perform(multipart("/api/v1/analyses").cookie(session)
                            .part(new MockPart("resume_file", "a.txt", text, MediaType.TEXT_PLAIN),
                                    new MockPart("resume_file", "b.txt", text, MediaType.TEXT_PLAIN),
                                    new MockPart("vacancy_text", text)))
                    .andExpect(error(400, "invalid_input")).andExpect(errorField("resume_file"));
            // an extra field
            mvc.perform(multipart("/api/v1/analyses").cookie(session)
                            .part(new MockPart("resume_file", "a.txt", text, MediaType.TEXT_PLAIN),
                                    new MockPart("vacancy_text", text), new MockPart("score", "100".getBytes())))
                    .andExpect(error(400, "invalid_input")).andExpect(errorField("score"));
            assertThat(analyses.rows()).isEmpty();
        }

        @ParameterizedTest(name = "vacancy {0} -> 400 invalid_input")
        @ValueSource(strings = {"", "   ", " \n", "nul\u0000inside"})
        void badVacancy(String vacancy) throws Exception {
            createAnalysis(login(LEARNER_A), "Synthetic".getBytes(StandardCharsets.UTF_8), "r.txt", vacancy)
                    .andExpect(error(400, "invalid_input")).andExpect(errorField("vacancy_text"));
        }

        @Test
        @DisplayName("vacancy: 20000 characters (not bytes) are fine, 20001 are not; invalid UTF-8 is 400")
        void vacancyLength() throws Exception {
            Cookie session = login(LEARNER_A);
            createAnalysis(session, "r".getBytes(), "r.txt", "я".repeat(20_000)).andExpect(status().isCreated());
            String firstLine = "я".repeat(19_998);
            createAnalysis(session, "r".getBytes(), "r.txt", firstLine + "\r\nx")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.vacancy_text").value(firstLine + "\nx"));
            createAnalysis(session, "r".getBytes(), "r.txt", "я".repeat(20_001))
                    .andExpect(error(400, "invalid_input"));
            mvc.perform(multipart("/api/v1/analyses").cookie(session)
                            .part(new MockPart("resume_file", "r.txt", "r".getBytes(), MediaType.TEXT_PLAIN),
                                    new MockPart("vacancy_text", new byte[] {'J', (byte) 0xFF})))
                    .andExpect(error(400, "invalid_input")).andExpect(errorField("vacancy_text"));
        }
    }

    @Nested
    class Framework {

        @Test
        @DisplayName("Spring's own 404 and 405 use the same error body")
        void springErrors() throws Exception {
            mvc.perform(get("/api/v1/unknown")).andExpect(error(404, "not_found"));
            mvc.perform(get("/nothing/here")).andExpect(error(404, "not_found"));
            mvc.perform(get("/api/v1/analyses/1/extra")).andExpect(error(404, "not_found"));
            mvc.perform(delete("/api/v1/me"))
                    .andExpect(error(405, "method_not_allowed"))
                    .andExpect(header().string("Allow", containsString("GET")));
            mvc.perform(get("/api/v1/auth/login")).andExpect(error(405, "method_not_allowed"));
            mvc.perform(get("/error")).andExpect(error(404, "not_found"));
        }

        @Test
        @DisplayName("an unexpected Accept header does not break the error body")
        void acceptHeader() throws Exception {
            mvc.perform(get("/api/v1/me").accept(MediaType.TEXT_HTML)).andExpect(error(401, "unauthorized"));
        }

        @Test
        @DisplayName("X-Request-ID: a sane client value is echoed, anything else is replaced")
        void requestId() throws Exception {
            mvc.perform(get("/api/v1/me").header("X-Request-ID", "client-trace-0001"))
                    .andExpect(header().string("X-Request-ID", "client-trace-0001"))
                    .andExpect(jsonPath("$.error.request_id").value("client-trace-0001"));
            mvc.perform(get("/api/v1/me").header("X-Request-ID", "bad value\r\nX-Evil: 1"))
                    .andExpect(header().string("X-Request-ID", matchesPattern("[0-9a-f-]{36}")));
        }

        @Test
        @DisplayName("GET /health: 200 ok, or 503 not_ready when the database is down")
        void health() throws Exception {
            mvc.perform(get("/health"))
                    .andExpect(status().isOk())
                    .andExpect(content().json("{\"status\":\"ok\"}", org.springframework.test.json.JsonCompareMode.STRICT))
                    .andExpect(header().string("Cache-Control", "no-store"));
            health.ready = false;
            mvc.perform(get("/health"))
                    .andExpect(error(503, "not_ready"))
                    .andExpect(jsonPath("$.error.message").value("Database unavailable"));
        }
    }
}
