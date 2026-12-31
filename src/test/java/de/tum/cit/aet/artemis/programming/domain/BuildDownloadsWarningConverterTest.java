package de.tum.cit.aet.artemis.programming.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class BuildDownloadsWarningConverterTest {

    private final BuildDownloadsWarningConverter converter = new BuildDownloadsWarningConverter();

    private final BuildDownloadsWarning warning = new BuildDownloadsWarning("image:1", 178, List.of("GRADLE_DISTRIBUTION"), "Gradle 9.8.1");

    @Test
    void storesTheWarningAsJsonAndReadsItBack() {
        String json = converter.convertToDatabaseColumn(warning);

        assertThat(json).isEqualTo("{\"dockerImage\":\"image:1\",\"megabytes\":178,\"kinds\":[\"GRADLE_DISTRIBUTION\"],\"details\":\"Gradle 9.8.1\"}");
        assertThat(converter.convertToEntityAttribute(json)).isEqualTo(warning);
    }

    @Test
    void storesNothingForNoWarning() {
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute(null)).isNull();
        assertThat(converter.convertToEntityAttribute("")).isNull();
    }

    @Test
    void readsAValueThatANewerVersionWroteAndIgnoresOneThatIsNotAWarning() {
        assertThat(converter.convertToEntityAttribute("{\"dockerImage\":\"image:1\",\"megabytes\":1,\"details\":\"x\",\"somethingNew\":true}"))
                .isEqualTo(new BuildDownloadsWarning("image:1", 1, null, "x"));
        assertThat(converter.convertToEntityAttribute("[not json")).isNull();
    }
}
