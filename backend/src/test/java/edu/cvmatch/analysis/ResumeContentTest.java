package edu.cvmatch.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.cvmatch.web.ApiException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ResumeContentTest {

    @Test
    void plainUtf8TextIsAccepted() {
        assertThat(ResumeContent.extractText("Java\tPostgreSQL\r\nДокер\f".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("Java\tPostgreSQL\r\nДокер\f");
    }

    @Test
    void wordsThatLookLikeSignaturesInsideTextAreFine() {
        assertThat(ResumeContent.extractText("Skills: WEBP, PDF, ZIP, PK".getBytes(StandardCharsets.UTF_8))).isNotBlank();
    }

    /** Reference TestScoreOnlyInputRejectsWhitespaceResume, now 422 instead of 400. */
    @Test
    void whitespaceOnlyResumeIsRejected() {
        assertThatThrownBy(() -> ResumeContent.extractText(" \n\t  ".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("empty_file"));
    }

    @Test
    void rtfAndOleAreNotPlainText() {
        assertCode("{\\rtf1\\ansi Резюме}".getBytes(StandardCharsets.UTF_8), "unsupported_file");
        assertCode(new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1},
                "unsupported_file");
    }

    private static void assertCode(byte[] bytes, String code) {
        assertThatThrownBy(() -> ResumeContent.extractText(bytes))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
