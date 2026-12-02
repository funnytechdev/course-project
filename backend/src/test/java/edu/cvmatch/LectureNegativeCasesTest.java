package edu.cvmatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.cvmatch.support.ApiTestSupport;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** The eight negative cases of the lecture, one test (or group) each. */
class LectureNegativeCasesTest extends ApiTestSupport {

    // 1 ------------------------------------------------------------------
    @Test
    @DisplayName("1. wrong password: 401 invalid_login, body identical to an unknown user")
    void wrongPasswordLooksLikeUnknownUser() throws Exception {
        JsonNode wrongPassword = body(loginRequest(LEARNER_A, "definitely-not-the-password")
                .andExpect(error(401, "invalid_login")));
        JsonNode unknownUser = body(loginRequest("nobody@example.invalid", "definitely-not-the-password")
                .andExpect(error(401, "invalid_login")));

        // request_id is per request by design; everything else must match exactly.
        assertThat(withoutRequestId(wrongPassword)).isEqualTo(withoutRequestId(unknownUser));
        assertThat(wrongPassword.at("/error/message").stringValue()).isEqualTo("Invalid login");
        assertThat(wrongPassword.at("/error/field").isNull()).isTrue();
    }

    // 2 ------------------------------------------------------------------
    @Test
    @DisplayName("2. no token: 401 unauthorized on every protected method")
    void noTokenIsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(error(401, "unauthorized"));
        mvc.perform(post("/api/v1/auth/logout")).andExpect(error(401, "unauthorized"));
        mvc.perform(get("/api/v1/analyses")).andExpect(error(401, "unauthorized"));
        mvc.perform(get("/api/v1/analyses/1")).andExpect(error(401, "unauthorized"));
        // The upload is refused before its body is looked at.
        createAnalysis(null, "Synthetic resume").andExpect(error(401, "unauthorized"));
        // A forged cookie value is the same as no cookie.
        mvc.perform(get("/api/v1/me").cookie(new Cookie("edu_session", "A".repeat(43))))
                .andExpect(error(401, "unauthorized"));
        assertThat(analyses.rows()).isEmpty();
    }

    // 3 ------------------------------------------------------------------
    @Test
    @DisplayName("3. expired token: 401 token_expired (a distinct reason) and the cookie is cleared")
    void expiredTokenHasItsOwnReason() throws Exception {
        Cookie session = login(LEARNER_A);
        mvc.perform(get("/api/v1/me").cookie(session)).andExpect(status().isOk());

        clock.advance(Duration.ofHours(1).plusSeconds(1));

        var result = mvc.perform(get("/api/v1/me").cookie(session))
                .andExpect(error(401, "token_expired"))
                .andReturn();
        assertThat(result.getResponse().getHeader("Set-Cookie")).contains("edu_session=").contains("Max-Age=0");
        mvc.perform(get("/api/v1/analyses").cookie(session)).andExpect(error(401, "token_expired"));
    }

    @Test
    @DisplayName("3. the cookie outlives the session by the retention period, so a browser still gets token_expired")
    void cookieOutlivesSessionSoBrowserSeesTokenExpired() throws Exception {
        var login = loginRequest(LEARNER_A, PASSWORD).andExpect(status().isOk()).andReturn();
        String setCookie = login.getResponse().getHeader("Set-Cookie");
        // Max-Age = SESSION_TTL (PT1H) + expired-retention (P1D).
        assertThat(setCookie).contains("Max-Age=" + (3600 + 86400)).contains("HttpOnly");
        long maxAge = Long.parseLong(setCookie.replaceAll(".*Max-Age=([0-9]+).*", "$1"));
        Cookie session = login.getResponse().getCookie("edu_session");

        // Just after the session ends the browser still holds the cookie (its Max-Age is far
        // from over) and sends it: the server, not the cookie, decides that it has expired.
        Duration elapsed = Duration.ofHours(1).plusSeconds(1);
        clock.advance(elapsed);
        assertThat(elapsed.toSeconds()).isLessThan(maxAge);
        mvc.perform(get("/api/v1/me").cookie(session)).andExpect(error(401, "token_expired"));
    }

    // 4 ------------------------------------------------------------------
    @Test
    @DisplayName("4. someone else's analysis: 403 forbidden (the reference answers 404)")
    void foreignAnalysisIsForbidden() throws Exception {
        String idOfA = createdId(login(LEARNER_A));
        Cookie sessionB = login(LEARNER_B);

        mvc.perform(get("/api/v1/analyses/" + idOfA).cookie(sessionB)).andExpect(error(403, "forbidden"));
        // ...and it does not show up in B's list.
        mvc.perform(get("/api/v1/analyses").cookie(sessionB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    // 5 ------------------------------------------------------------------
    @Test
    @DisplayName("5. file over the limit: 413 invalid_file, nothing stored, nothing scored")
    void fileOverLimitIs413() throws Exception {
        Cookie session = login(LEARNER_A);
        byte[] atLimit = new byte[128 * 1024];
        Arrays.fill(atLimit, (byte) 'a');
        createAnalysis(session, atLimit, "resume.txt", "Junior").andExpect(status().isCreated());

        byte[] overLimit = new byte[128 * 1024 + 1];
        Arrays.fill(overLimit, (byte) 'a');
        createAnalysis(session, overLimit, "resume.txt", "Junior")
                .andExpect(error(413, "invalid_file"))
                .andExpect(errorField("resume_file"));
        assertThat(analyses.rows()).hasSize(1);
        assertThat(score.calls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("5. declared request body over the limit: 413 payload_too_large before parsing")
    void declaredBodyOverLimitIs413() throws Exception {
        Cookie session = login(LEARNER_A);
        mvc.perform(multipart("/api/v1/analyses").cookie(session).content(new byte[512 * 1024 + 1]))
                .andExpect(error(413, "payload_too_large"));
        assertThat(analyses.rows()).isEmpty();
    }

    // 6 ------------------------------------------------------------------
    @Test
    @DisplayName("6. binary content named .txt: 415 unsupported_file with a user-facing reason")
    void binaryWithTxtExtensionIs415() throws Exception {
        Cookie session = login(LEARNER_A);
        byte[] pdf = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n".getBytes(StandardCharsets.US_ASCII);
        createAnalysis(session, pdf, "resume.txt", "Junior")
                .andExpect(error(415, "unsupported_file"))
                .andExpect(errorField("resume_file"))
                .andExpect(jsonPath("$.error.message").value(org.hamcrest.Matchers.containsString("Загрузите резюме текстовым файлом")));
        assertThat(analyses.rows()).isEmpty();
    }

    @Test
    @DisplayName("6. DOCX (ZIP), PNG, JPEG, UTF-16, NUL and invalid UTF-8 are 415 whatever the name")
    void otherBinaryFormatsAre415() throws Exception {
        Cookie session = login(LEARNER_A);
        byte[][] samples = {
                zip(),
                {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 'x'},
                {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 'J', 'F', 'I', 'F'},
                "﻿резюме".getBytes(StandardCharsets.UTF_16LE),
                {'J', 'a', 'v', 'a', 0, 'x'},
                {'J', 'a', 'v', 'a', (byte) 0xC3, (byte) 0x28},
                {'J', 'a', 'v', 'a', 0x07, 0x1B},
        };
        for (byte[] sample : samples) {
            createAnalysis(session, sample, "resume.txt", "Junior").andExpect(error(415, "unsupported_file"));
        }
        assertThat(analyses.rows()).isEmpty();
    }

    @Test
    @DisplayName("6. the type comes from the content: text named .pdf with Content-Type image/png is accepted")
    void textWithAnyNameIsAccepted() throws Exception {
        Cookie session = login(LEARNER_A);
        var request = multipart("/api/v1/analyses").cookie(session)
                .part(new org.springframework.mock.web.MockPart("resume_file", "resume.pdf",
                        "Резюме: Java, PostgreSQL".getBytes(StandardCharsets.UTF_8),
                        org.springframework.http.MediaType.IMAGE_PNG))
                .part(new org.springframework.mock.web.MockPart("vacancy_text", "Junior".getBytes(StandardCharsets.UTF_8)));
        mvc.perform(request).andExpect(status().isCreated());
    }

    // 7 ------------------------------------------------------------------
    @ParameterizedTest(name = "7. file without text {0}: 422 empty_file")
    @ValueSource(strings = {"", " ", "\n\n\t  \r\n", " \n\t  ", "﻿", "  ​"})
    void fileWithoutTextIs422(String content) throws Exception {
        Cookie session = login(LEARNER_A);
        createAnalysis(session, content.getBytes(StandardCharsets.UTF_8), "resume.txt", "Junior")
                .andExpect(error(422, "empty_file"))
                .andExpect(errorField("resume_file"))
                .andExpect(jsonPath("$.error.message").value(org.hamcrest.Matchers.containsString("нет текста")));
        assertThat(analyses.rows()).isEmpty();
    }

    // 8 ------------------------------------------------------------------
    @Test
    @DisplayName("8. the same analysis sent twice: compatibility mode creates a second record (201, new id)")
    void repeatedAnalysisCreatesNewRecord() throws Exception {
        Cookie session = login(LEARNER_A);
        String first = body(createAnalysis(session, "Same resume").andExpect(status().isCreated()))
                .get("analysis_id").stringValue();
        String second = body(createAnalysis(session, "Same resume").andExpect(status().isCreated()))
                .get("analysis_id").stringValue();

        assertThat(second).isNotEqualTo(first);
        assertThat(analyses.rows()).hasSize(2);
        assertThat(score.calls.get()).isEqualTo(2);
        mvc.perform(get("/api/v1/analyses").cookie(session)).andExpect(jsonPath("$.items.length()").value(2));
    }

    // ---- helpers ----

    private static JsonNode withoutRequestId(JsonNode body) {
        var copy = body.deepCopy();
        ((tools.jackson.databind.node.ObjectNode) copy.get("error")).remove("request_id");
        return copy;
    }

    private static byte[] zip() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write("<w:document/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
    }
}
