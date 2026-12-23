package edu.cvmatch;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.cvmatch.config.CvMatchProperties.Score;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class ScoreConfigurationTest {
    @ParameterizedTest
    @CsvSource({"'',3s", "ftp://ds,3s", "http://ds,0s", "http://ds,-1s", "http://ds,bad", "http://ds,''"})
    void rejectsInvalidSettingsBeforeCreatingClient(String url, String timeout) {
        var source = new MapConfigurationPropertySource(Map.of("score.base-url", url, "score.timeout", timeout));
        assertThatThrownBy(() -> new Binder(source).bind("score", Score.class)).isInstanceOf(BindException.class);
    }
}
