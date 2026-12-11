package de.tum.cit.aet.artemis.atlas.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeQuestionSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeSelectionSettings;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeSelectionStrategyType;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SignalSource;

/**
 * Reads the settings under {@code artemis.atlas.practice} and creates the strategy that selects the questions of practice quizzes.
 * <p>
 * Unlike most beans, these are created at startup, so that a wrong setting stops the server when it starts instead of failing the first
 * Smart Quiz of a student.
 */
@Configuration
@Conditional(AtlasEnabled.class)
@Lazy(false)
public class PracticeSelectionConfiguration {

    /**
     * Validates all settings, also those the selected strategy does not use.
     *
     * @param signalSource                   the data the signals are calculated from
     * @param weakestFirstTargetCompetencies the number of competencies a Weakest-first quiz focuses on
     * @param globalThreshold                the threshold of Threshold and Near-mastery for signal sources other than mastery
     * @param nearMasteryTargetCompetencies  the number of competencies a Near-mastery quiz focuses on
     * @param gamma                          the exponent of the weights of Proportional and Decay-aware
     * @param halfLifeDays                   the number of days after which Decay-aware halves a signal
     * @return the validated settings
     */
    @Bean
    @Lazy(false)
    public PracticeSelectionSettings practiceSelectionSettings(@Value("${artemis.atlas.practice.signal-source:MASTERY}") SignalSource signalSource,
            @Value("${artemis.atlas.practice.weakest-first.target-competencies:2}") int weakestFirstTargetCompetencies,
            @Value("${artemis.atlas.practice.threshold.global-threshold:0.9}") double globalThreshold,
            @Value("${artemis.atlas.practice.near-mastery.target-competencies:2}") int nearMasteryTargetCompetencies,
            @Value("${artemis.atlas.practice.proportional.gamma:1.0}") double gamma, @Value("${artemis.atlas.practice.decay-aware.half-life-days:14}") int halfLifeDays) {
        return new PracticeSelectionSettings(signalSource, weakestFirstTargetCompetencies, globalThreshold, nearMasteryTargetCompetencies, gamma, Duration.ofDays(halfLifeDays));
    }

    /**
     * The one place that decides which strategy selects the questions of a new practice quiz.
     *
     * @param selectionStrategyType the configured strategy
     * @param settings              the validated settings
     * @return the strategy
     */
    @Bean
    @Lazy(false)
    public PracticeQuestionSelectionStrategy practiceQuestionSelectionStrategy(
            @Value("${artemis.atlas.practice.selection-strategy:UNIFORM}") PracticeSelectionStrategyType selectionStrategyType, PracticeSelectionSettings settings) {
        return selectionStrategyType.createStrategy(settings);
    }
}
