package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for the Hyperion settings of one course.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "Hyperion settings of one course")
public record HyperionCourseSettingsDTO(
        @Schema(description = "Whether to generate the pool overnight. Omit on update to keep the current preference.") @Nullable Boolean poolGenerationEnabled,
        @Min(HyperionCourseSettings.MIN_QUESTIONS_PER_TEN_SLIDES) @Max(HyperionCourseSettings.MAX_QUESTIONS_PER_TEN_SLIDES) @Schema(description = "Single-choice questions the pool holds per 10 slides of a lecture unit, on average, from 1 to 50; a text unit counts its paragraphs as slides. A unit's target is its slides times this number divided by 10, rounded up to whole generation calls", requiredMode = Schema.RequiredMode.REQUIRED) int singleChoiceQuestionsPerTenSlides,
        @Schema(description = "Whether the pool also holds multiple-choice questions", requiredMode = Schema.RequiredMode.REQUIRED) boolean multipleChoiceEnabled,
        @Min(HyperionCourseSettings.MIN_QUESTIONS_PER_TEN_SLIDES) @Max(HyperionCourseSettings.MAX_QUESTIONS_PER_TEN_SLIDES) @Schema(description = "Multiple-choice questions the pool holds per 10 slides of a lecture unit, on average, from 1 to 50, while they are enabled; a text unit counts its paragraphs as slides. A unit's target is its slides times this number divided by 10, rounded up to whole generation calls", requiredMode = Schema.RequiredMode.REQUIRED) int multipleChoiceQuestionsPerTenSlides,
        @Min(HyperionCourseSettings.MIN_CORRECT_OPTIONS) @Max(HyperionCourseSettings.MAX_CORRECT_OPTIONS) @Schema(description = "The fewest answer options a multiple-choice question marks correct", requiredMode = Schema.RequiredMode.REQUIRED) int multipleChoiceMinCorrectOptions,
        @Min(HyperionCourseSettings.MIN_CORRECT_OPTIONS) @Max(HyperionCourseSettings.MAX_CORRECT_OPTIONS) @Schema(description = "The most answer options a multiple-choice question marks correct; not below the fewest", requiredMode = Schema.RequiredMode.REQUIRED) int multipleChoiceMaxCorrectOptions,
        @Min(0) @Max(100) @Schema(description = "Share of each lecture unit's questions generated at the easy difficulty, in percent", requiredMode = Schema.RequiredMode.REQUIRED) int easyPercent,
        @Min(0) @Max(100) @Schema(description = "Share of each lecture unit's questions generated at the medium difficulty, in percent", requiredMode = Schema.RequiredMode.REQUIRED) int mediumPercent,
        @Min(0) @Max(100) @Schema(description = "Share of each lecture unit's questions generated at the hard difficulty, in percent; the three shares add up to 100", requiredMode = Schema.RequiredMode.REQUIRED) int hardPercent,
        @Schema(description = "Whether students see the explanations of the question and of every option in quizzes and practice; the explanations are always generated. Omit on update to keep the current value.") @Nullable Boolean explanationsEnabled,
        @Schema(description = "Whether the material of a lecture unit with slides and a completed transcription also holds what the lecturer said, about one line per minute of speech attached to the slide page it is most similar to. Applies to material numbered from then on and keeps the existing questions. Omit on update to keep the current value.") @Nullable Boolean transcriptsEnabled,
        @Schema(description = "Whether the material of a lecture unit with slides also holds what the figure on each slide page shows beyond the page's text, as the pool's generator model describes it from the rendered page. A description is now and then wrong, so instructors should check questions built on one against the slide. Applies to material numbered from then on and keeps the existing questions. Omit on update to keep the current value.") @Nullable Boolean visualAnalysisEnabled,
        @Schema(description = "Whether students get only the questions an instructor marked as reviewed, in practice and in quizzes created from the pool; unreviewed questions are held back while it is on. Omit on update to keep the current value.") @Nullable Boolean onlyReviewedQuestions,
        @Schema(description = "Whether students may use Smart Quizzes in this course; ignored on update.", accessMode = Schema.AccessMode.READ_ONLY) @Nullable Boolean studentPracticeEnabled,
        @Schema(description = "Whether student practice opens on its own once the course's first pool is complete, as setup asks; ignored on update.", accessMode = Schema.AccessMode.READ_ONLY) @Nullable Boolean openStudentPracticeWhenComplete) {

    /**
     * Converts the persisted settings to their DTO.
     *
     * @param settings                        the persisted settings
     * @param onlyReviewedQuestions           whether the course uses only the questions an instructor marked as reviewed
     * @param studentPracticeEnabled          whether students may use Smart Quizzes in the course
     * @param openStudentPracticeWhenComplete whether student practice opens on its own once the course's first pool is complete
     * @return the DTO
     */
    public static HyperionCourseSettingsDTO of(HyperionCourseSettings settings, boolean onlyReviewedQuestions, boolean studentPracticeEnabled,
            boolean openStudentPracticeWhenComplete) {
        return new HyperionCourseSettingsDTO(settings.poolGenerationEnabled(), settings.singleChoiceQuestionsPerTenSlides(), settings.multipleChoiceEnabled(),
                settings.multipleChoiceQuestionsPerTenSlides(), settings.multipleChoiceMinCorrectOptions(), settings.multipleChoiceMaxCorrectOptions(), settings.easyPercent(),
                settings.mediumPercent(), settings.hardPercent(), settings.explanationsEnabled(), settings.transcriptsEnabled(), settings.visualAnalysisEnabled(),
                onlyReviewedQuestions, studentPracticeEnabled, openStudentPracticeWhenComplete);
    }

    /**
     * Converts this DTO to the settings to persist.
     *
     * @param current the stored settings, retaining their overnight preference, explanation visibility, transcript use and visual analysis when the request
     *                    omitted them
     * @return the settings
     */
    public HyperionCourseSettings toSettings(HyperionCourseSettings current) {
        return new HyperionCourseSettings(poolGenerationEnabled != null ? poolGenerationEnabled : current.poolGenerationEnabled(), singleChoiceQuestionsPerTenSlides,
                multipleChoiceEnabled, multipleChoiceQuestionsPerTenSlides, multipleChoiceMinCorrectOptions, multipleChoiceMaxCorrectOptions, easyPercent, mediumPercent,
                hardPercent, explanationsEnabled != null ? explanationsEnabled : current.explanationsEnabled(),
                transcriptsEnabled != null ? transcriptsEnabled : current.transcriptsEnabled(),
                visualAnalysisEnabled != null ? visualAnalysisEnabled : current.visualAnalysisEnabled());
    }

    /**
     * Tells whether the fewest correct options do not exceed the most.
     *
     * @return whether the correct-option range is in order
     */
    public boolean hasOrderedCorrectOptionRange() {
        return multipleChoiceMinCorrectOptions <= multipleChoiceMaxCorrectOptions;
    }

    /**
     * Tells whether the difficulty shares add up to 100 percent.
     *
     * @return whether the shares are complete
     */
    public boolean hasCompleteDifficultyMix() {
        return easyPercent + mediumPercent + hardPercent == 100;
    }
}
