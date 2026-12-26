package de.tum.cit.aet.artemis.atlas.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import de.tum.cit.aet.artemis.atlas.service.practice.selection.DecayAwareSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeQuestionSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeSelectionSettings;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SignalSource;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.UniformBaselineSelectionStrategy;

class PracticeSelectionConfigurationTest {

    // Artemis initializes beans lazily, so the runner does too; the configuration must still be created at startup
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> context.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor())).withPropertyValues("artemis.atlas.enabled=true")
            .withUserConfiguration(PracticeSelectionConfiguration.class);

    @Test
    void testDefaultsKeepUniformWithMastery() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(PracticeQuestionSelectionStrategy.class)).isInstanceOf(UniformBaselineSelectionStrategy.class);
            assertThat(context.getBean(PracticeSelectionSettings.class)).isEqualTo(new PracticeSelectionSettings(SignalSource.MASTERY, 2, 0.9, 2, 1.0, Duration.ofDays(14)));
        });
    }

    @Test
    void testReadsAllSettings() {
        runner.withPropertyValues("artemis.atlas.practice.selection-strategy=DECAY_AWARE", "artemis.atlas.practice.signal-source=RECENT_SCORE",
                "artemis.atlas.practice.weakest-first.target-competencies=3", "artemis.atlas.practice.threshold.global-threshold=0.8",
                "artemis.atlas.practice.near-mastery.target-competencies=4", "artemis.atlas.practice.proportional.gamma=2.5", "artemis.atlas.practice.decay-aware.half-life-days=7")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PracticeQuestionSelectionStrategy.class)).isInstanceOf(DecayAwareSelectionStrategy.class);
                    assertThat(context.getBean(PracticeSelectionSettings.class))
                            .isEqualTo(new PracticeSelectionSettings(SignalSource.RECENT_SCORE, 3, 0.8, 4, 2.5, Duration.ofDays(7)));
                });
    }

    @ParameterizedTest
    @ValueSource(strings = { "artemis.atlas.practice.threshold.global-threshold=1.5", "artemis.atlas.practice.near-mastery.target-competencies=0",
            "artemis.atlas.practice.weakest-first.target-competencies=0", "artemis.atlas.practice.proportional.gamma=-1", "artemis.atlas.practice.decay-aware.half-life-days=0",
            "artemis.atlas.practice.selection-strategy=WEAKEST", "artemis.atlas.practice.signal-source=SCORE" })
    void testInvalidSettingStopsStartup(String invalidSetting) {
        // The default strategy does not use most of these values, but they are rejected anyway
        runner.withPropertyValues(invalidSetting).run(context -> assertThat(context).hasFailed());
    }

    @Test
    void testCreatesNothingWhenAtlasIsDisabled() {
        runner.withPropertyValues("artemis.atlas.enabled=false", "artemis.atlas.practice.proportional.gamma=-1").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(PracticeSelectionSettings.class).doesNotHaveBean(PracticeQuestionSelectionStrategy.class);
        });
    }
}
