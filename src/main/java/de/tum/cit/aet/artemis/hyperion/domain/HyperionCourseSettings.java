package de.tum.cit.aet.artemis.hyperion.domain;

import java.io.Serializable;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * JSON object persisted for the Hyperion settings of one course.
 *
 * @param poolGenerationEnabled               whether the quiz question pool is generated automatically for new lecture material
 * @param singleChoiceQuestionsPerTenSlides   single-choice questions the pool holds per 10 slides of a lecture unit, on average, from 1 to 50;
 *                                                a text unit counts its paragraphs as slides; a unit's target is its slides times this number
 *                                                divided by 10, rounded up to whole generation calls
 * @param multipleChoiceEnabled               whether the pool also holds multiple-choice questions
 * @param multipleChoiceQuestionsPerTenSlides multiple-choice questions the pool holds per 10 slides of a lecture unit, on average, from 1 to 50,
 *                                                while they are enabled
 * @param multipleChoiceMinCorrectOptions     the fewest answer options a multiple-choice question marks correct
 * @param multipleChoiceMaxCorrectOptions     the most answer options a multiple-choice question marks correct; not below the fewest
 * @param easyPercent                         share of each lecture unit's questions generated at the easy difficulty, in percent
 * @param mediumPercent                       share of each lecture unit's questions generated at the medium difficulty, in percent
 * @param hardPercent                         share of each lecture unit's questions generated at the hard difficulty, in percent; the three shares add up to 100
 * @param explanationsEnabled                 whether students see the explanations of the question and of every option, in quizzes created from the pool and
 *                                                in practice; the explanations are always generated, so instructors see them while reviewing; off by
 *                                                default, since a wrong explanation teaches students something false
 * @param transcriptsEnabled                  whether the material of a lecture unit with slides and a completed transcription also holds what the lecturer
 *                                                said: about one line per minute of speech, attached to the slide page it is most similar to; applies
 *                                                to material numbered from then on and leaves the fingerprint of the unit's material as it is, so
 *                                                switching it keeps the course's questions; off by default, since the speech doubles the
 *                                                material of a prompt without making more questions usable
 * @param visualAnalysisEnabled               whether the material of a lecture unit with slides also holds what the figure on each slide page shows beyond
 *                                                the page's text, as the pool's generator model describes it from the rendered page; applies to
 *                                                material numbered from then on and leaves the fingerprint of the unit's material as it is, so
 *                                                switching it keeps the course's questions; off by default, since a description is now and
 *                                                then wrong and questions built on it need a closer review
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record HyperionCourseSettings(boolean poolGenerationEnabled, int singleChoiceQuestionsPerTenSlides, boolean multipleChoiceEnabled, int multipleChoiceQuestionsPerTenSlides,
        int multipleChoiceMinCorrectOptions, int multipleChoiceMaxCorrectOptions, int easyPercent, int mediumPercent, int hardPercent, boolean explanationsEnabled,
        boolean transcriptsEnabled, boolean visualAnalysisEnabled) implements Serializable {

    /** The questions of one type the pool holds per 10 slides unless the course sets another number: one per slide. */
    public static final int DEFAULT_QUESTIONS_PER_TEN_SLIDES = 10;

    /** The fewest questions of one type per 10 slides a course can set. */
    public static final int MIN_QUESTIONS_PER_TEN_SLIDES = 1;

    /** The most questions of one type per 10 slides a course can set. */
    public static final int MAX_QUESTIONS_PER_TEN_SLIDES = 50;

    /** The fewest answer options a multiple-choice question can mark correct. */
    public static final int MIN_CORRECT_OPTIONS = 1;

    /** The most answer options a multiple-choice question can mark correct: all of its options. */
    public static final int MAX_CORRECT_OPTIONS = 4;

    public static final int DEFAULT_EASY_PERCENT = 20;

    public static final int DEFAULT_MEDIUM_PERCENT = 50;

    public static final int DEFAULT_HARD_PERCENT = 30;

    private static final HyperionCourseSettings DEFAULT = new HyperionCourseSettings(false, DEFAULT_QUESTIONS_PER_TEN_SLIDES, false, DEFAULT_QUESTIONS_PER_TEN_SLIDES,
            MIN_CORRECT_OPTIONS, MAX_CORRECT_OPTIONS, DEFAULT_EASY_PERCENT, DEFAULT_MEDIUM_PERCENT, DEFAULT_HARD_PERCENT, false, false, false);

    /**
     * Creates settings from a persisted payload, substituting the defaults for fields the payload does not carry, such as the questions per
     * 10 slides of a payload that predates them. The difficulty shares are read only when the payload carries all three, and the correct-option
     * range only when the payload carries both bounds within 1 to 4 and in order; explanations stay hidden from students and transcripts and
     * figure descriptions out of the material unless the payload enables them.
     *
     * @param poolGenerationEnabled               the stored flag, or {@code null} when the payload predates it
     * @param singleChoiceQuestionsPerTenSlides   the stored single-choice questions per 10 slides, or {@code null} when the payload predates them
     * @param multipleChoiceEnabled               the stored flag, or {@code null} when the payload predates it
     * @param multipleChoiceQuestionsPerTenSlides the stored multiple-choice questions per 10 slides, or {@code null} when the payload predates them
     * @param multipleChoiceMinCorrectOptions     the stored lower bound, or {@code null} when the payload predates it
     * @param multipleChoiceMaxCorrectOptions     the stored upper bound, or {@code null} when the payload predates it
     * @param easyPercent                         the stored share, or {@code null} when the payload predates it
     * @param mediumPercent                       the stored share, or {@code null} when the payload predates it
     * @param hardPercent                         the stored share, or {@code null} when the payload predates it
     * @param explanationsEnabled                 the stored flag, or {@code null} when the payload predates it
     * @param transcriptsEnabled                  the stored flag, or {@code null} when the payload predates it
     * @param visualAnalysisEnabled               the stored flag, or {@code null} when the payload predates it
     */
    @JsonCreator
    public HyperionCourseSettings(@JsonProperty("poolGenerationEnabled") @Nullable Boolean poolGenerationEnabled,
            @JsonProperty("singleChoiceQuestionsPerTenSlides") @Nullable Integer singleChoiceQuestionsPerTenSlides,
            @JsonProperty("multipleChoiceEnabled") @Nullable Boolean multipleChoiceEnabled,
            @JsonProperty("multipleChoiceQuestionsPerTenSlides") @Nullable Integer multipleChoiceQuestionsPerTenSlides,
            @JsonProperty("multipleChoiceMinCorrectOptions") @Nullable Integer multipleChoiceMinCorrectOptions,
            @JsonProperty("multipleChoiceMaxCorrectOptions") @Nullable Integer multipleChoiceMaxCorrectOptions, @JsonProperty("easyPercent") @Nullable Integer easyPercent,
            @JsonProperty("mediumPercent") @Nullable Integer mediumPercent, @JsonProperty("hardPercent") @Nullable Integer hardPercent,
            @JsonProperty("explanationsEnabled") @Nullable Boolean explanationsEnabled, @JsonProperty("transcriptsEnabled") @Nullable Boolean transcriptsEnabled,
            @JsonProperty("visualAnalysisEnabled") @Nullable Boolean visualAnalysisEnabled) {
        this(Boolean.TRUE.equals(poolGenerationEnabled), orDefault(singleChoiceQuestionsPerTenSlides), Boolean.TRUE.equals(multipleChoiceEnabled),
                orDefault(multipleChoiceQuestionsPerTenSlides),
                hasCorrectOptionRange(multipleChoiceMinCorrectOptions, multipleChoiceMaxCorrectOptions) ? multipleChoiceMinCorrectOptions : MIN_CORRECT_OPTIONS,
                hasCorrectOptionRange(multipleChoiceMinCorrectOptions, multipleChoiceMaxCorrectOptions) ? multipleChoiceMaxCorrectOptions : MAX_CORRECT_OPTIONS,
                hasMix(easyPercent, mediumPercent, hardPercent) ? easyPercent : DEFAULT_EASY_PERCENT,
                hasMix(easyPercent, mediumPercent, hardPercent) ? mediumPercent : DEFAULT_MEDIUM_PERCENT,
                hasMix(easyPercent, mediumPercent, hardPercent) ? hardPercent : DEFAULT_HARD_PERCENT, Boolean.TRUE.equals(explanationsEnabled),
                Boolean.TRUE.equals(transcriptsEnabled), Boolean.TRUE.equals(visualAnalysisEnabled));
    }

    public static HyperionCourseSettings defaultSettings() {
        return DEFAULT;
    }

    /**
     * @param enabled whether the scheduler should build this pool
     * @return these settings with the requested overnight generation preference
     */
    public HyperionCourseSettings withPoolGenerationEnabled(boolean enabled) {
        return new HyperionCourseSettings(enabled, singleChoiceQuestionsPerTenSlides, multipleChoiceEnabled, multipleChoiceQuestionsPerTenSlides, multipleChoiceMinCorrectOptions,
                multipleChoiceMaxCorrectOptions, easyPercent, mediumPercent, hardPercent, explanationsEnabled, transcriptsEnabled, visualAnalysisEnabled);
    }

    /**
     * Returns the share of each lecture unit's questions generated at a difficulty.
     *
     * @param difficulty the difficulty
     * @return the share in percent
     */
    public int percentOf(QuizQuestionDifficulty difficulty) {
        return switch (difficulty) {
            case EASY -> easyPercent;
            case MEDIUM -> mediumPercent;
            case HARD -> hardPercent;
        };
    }

    private static int orDefault(@Nullable Integer questionsPerTenSlides) {
        return questionsPerTenSlides == null ? DEFAULT_QUESTIONS_PER_TEN_SLIDES : questionsPerTenSlides;
    }

    private static boolean hasMix(@Nullable Integer easyPercent, @Nullable Integer mediumPercent, @Nullable Integer hardPercent) {
        return easyPercent != null && mediumPercent != null && hardPercent != null;
    }

    private static boolean hasCorrectOptionRange(@Nullable Integer min, @Nullable Integer max) {
        return min != null && max != null && min >= MIN_CORRECT_OPTIONS && min <= max && max <= MAX_CORRECT_OPTIONS;
    }
}
