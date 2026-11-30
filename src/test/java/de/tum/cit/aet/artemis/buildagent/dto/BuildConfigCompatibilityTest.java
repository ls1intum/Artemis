package de.tum.cit.aet.artemis.buildagent.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;

class BuildConfigCompatibilityTest {

    @Test
    void jobFromAnOlderCoreDefaultsToAColdBuild() {
        var mapper = JsonObjectMapper.get();
        var old = mapper.readValue("""
                { "dockerImage": "image:test", "programmingLanguage": "JAVA", "projectType": "PLAIN_GRADLE" }
                """, BuildConfig.class);
        assertThat(old.gradlePrewarmEligible()).isFalse();
        var eligible = mapper.readValue("""
                { "dockerImage": "image:test", "gradlePrewarmEligible": true }
                """, BuildConfig.class);
        assertThat(mapper.readValue(mapper.writeValueAsString(eligible), BuildConfig.class).gradlePrewarmEligible()).isTrue();
    }
}
