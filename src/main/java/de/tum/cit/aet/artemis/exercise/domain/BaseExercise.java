package de.tum.cit.aet.artemis.exercise.domain;

import static de.tum.cit.aet.artemis.core.config.Constants.EXERCISE_DISPLAY_TITLE_PATTERN;
import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundToNDecimalPlaces;

import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.MappedSuperclass;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.util.StringUtil;

@MappedSuperclass
public abstract class BaseExercise extends ExerciseTimeline {

    /** A run of whitespace inside a title, collapsed into a single space. */
    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");

    @Column(name = "title")
    private String title;

    @Column(name = "short_name")
    private String shortName;

    @Column(name = "max_points", nullable = false)
    private Double maxPoints = 1.0;

    @Column(name = "bonus_points", nullable = false)
    private Double bonusPoints = 0.0;

    @Enumerated(EnumType.STRING)
    @Column(name = "assessment_type")
    private AssessmentType assessmentType;

    @Enumerated(EnumType.STRING)
    @Column(name = "difficulty")
    private DifficultyLevel difficulty;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", columnDefinition = "varchar(255) default 'INDIVIDUAL'", nullable = false)
    private ExerciseMode mode = ExerciseMode.INDIVIDUAL;

    public String getTitle() {
        return title;
    }

    /**
     * Sets the title of the exercise
     * all consecutive, trailing or preceding whitespaces are replaced with a single space.
     *
     * @param title the new (non-sanitized) title to be set
     */
    public void setTitle(String title) {
        this.title = title != null ? WHITESPACE_RUN.matcher(title.strip()).replaceAll(" ") : null;
    }

    /**
     * Validate the exercise title.
     * 1. Check presence and length of exercise title
     * 2. Find forbidden patterns in exercise title
     */
    public void validateTitle() {
        // Check if exercise title is set
        if (getTitle() == null || getTitle().isBlank() || getTitle().length() < 3 || getTitle().length() > 255) {
            throw new BadRequestAlertException("The title is not set, too short or too long.", "Exercise", "titleLengthInvalid");
        }
        // Check if the exercise title matches regex
        Matcher titleMatcher = EXERCISE_DISPLAY_TITLE_PATTERN.matcher(getTitle());
        if (!titleMatcher.matches()) {
            throw new BadRequestAlertException("The title is invalid.", "Exercise", "titlePatternInvalid");
        }
    }

    public String getShortName() {
        return shortName;
    }

    public void setShortName(String shortName) {
        this.shortName = shortName;
    }

    public Double getMaxPoints() {
        return maxPoints;
    }

    public void setMaxPoints(Double maxPoints) {
        this.maxPoints = maxPoints;
    }

    public Double getBonusPoints() {
        return bonusPoints;
    }

    public void setBonusPoints(Double bonusPoints) {
        this.bonusPoints = bonusPoints;
    }

    /**
     * Checks that a result score entered for this exercise lies between 0 and {@code (maxPoints + bonusPoints) / maxPoints * 100} percent.
     * This is the same limit the server applies when it calculates a score itself (see {@code ResultRepository#constrainToRange} and
     * {@code Result#calculateTotalPointsForProgrammingExercises}), so a score above 100% stays possible as far as bonus points allow.
     * Score and limit are rounded to four decimal places like in {@code Result#setScore}, so a score exactly at the limit is accepted.
     *
     * @param score the score in percent sent by the client
     * @throws BadRequestAlertException if the score is not a finite number within the limit
     * @throws IllegalStateException    if the stored max points or bonus points of this exercise are invalid
     */
    public void checkScoreWithinBoundsElseThrow(double score) {
        // checked first: a comparison with NaN is always false, and rounding cannot handle NaN or infinity
        checkScoreIsFiniteElseThrow(score);
        Double storedMaxPoints = getMaxPoints();
        double storedBonusPoints = Objects.requireNonNullElse(getBonusPoints(), 0.0);
        if (storedMaxPoints == null || !Double.isFinite(storedMaxPoints) || storedMaxPoints <= 0 || !Double.isFinite(storedBonusPoints) || storedBonusPoints < 0) {
            throw new IllegalStateException("Exercise " + getId() + " has invalid max points or bonus points, so the score cannot be checked");
        }
        double unroundedMaxScore = (storedMaxPoints + storedBonusPoints) / storedMaxPoints * 100.0;
        // both values can be finite while their sum overflows
        if (!Double.isFinite(unroundedMaxScore)) {
            throw new IllegalStateException("Exercise " + getId() + " has max points and bonus points that exceed the representable range");
        }
        double maxScore = roundToNDecimalPlaces(unroundedMaxScore, 4);
        double roundedScore = roundToNDecimalPlaces(score, 4);
        if (roundedScore < 0 || roundedScore > maxScore) {
            throw new BadRequestAlertException("The score must be between 0 and " + maxScore + " percent.", "result", "scoreOutOfRange");
        }
    }

    /**
     * Checks that a score sent by the client is a finite number. Call it before the score reaches {@code Result#setScore}: its rounding cannot handle
     * NaN or infinity, and although JSON has no token for them, a valid number such as {@code 1e400} is parsed as infinity.
     *
     * @param score the score in percent sent by the client
     * @throws BadRequestAlertException if the score is NaN or infinite
     */
    public static void checkScoreIsFiniteElseThrow(double score) {
        if (!Double.isFinite(score)) {
            throw new BadRequestAlertException("The score must be a finite number.", "result", "scoreOutOfRange");
        }
    }

    public AssessmentType getAssessmentType() {
        return assessmentType;
    }

    public void setAssessmentType(AssessmentType assessmentType) {
        this.assessmentType = assessmentType;
    }

    public DifficultyLevel getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(DifficultyLevel difficulty) {
        this.difficulty = difficulty;
    }

    public ExerciseMode getMode() {
        return mode;
    }

    public void setMode(ExerciseMode mode) {
        this.mode = mode;
    }

    public boolean isTeamMode() {
        return mode == ExerciseMode.TEAM;
    }

    /**
     * Check if students are allowed to see this course exercise
     * IMPORTANT: this method won't work for exam exercises: they have a different visibility logic! We return false for exam exercises to avoid confusion!
     * For exam exercises, instead use ExamAccessService and/or ExamDateService
     *
     * @return true, if students are allowed to see this exercise, otherwise false
     */
    public boolean isVisibleToStudents() {
        if (isExamExercise()) {
            return false;
        }
        return isReleased(getReleaseDate());
    }

    /**
     * @param releaseDate the release date of a course exercise
     * @return true if students can see the course exercise, which is also the case without a release date
     */
    public static boolean isReleased(@Nullable ZonedDateTime releaseDate) {
        return releaseDate == null || releaseDate.isBefore(ZonedDateTime.now());
    }

    public abstract boolean isExamExercise();

    /**
     * a helper method to get the exercise title in a sanitized form (i.e. usable in file names)
     * exercise abc?+# -> exercise_abc
     *
     * @return the sanitized exercise title
     **/
    public String getSanitizedExerciseTitle() {
        return sanitizeExerciseTitle(getId(), title);
    }

    /**
     * Derives the title for a filename like {@link #getSanitizedExerciseTitle()}, for a caller that does not hold the exercise.
     *
     * @param exerciseId the id of the exercise, may be null
     * @param title      its title, may be null
     * @return the sanitized exercise title
     */
    public static String sanitizeExerciseTitle(@Nullable Long exerciseId, @Nullable String title) {
        String sanitizedTitle = title == null ? "" : StringUtil.sanitizeStringForFileName(title);
        if (sanitizedTitle.isBlank()) {
            // The title may sanitize to an empty string when it consists only of non-ASCII letters (e.g. "テスト"),
            // because sanitizeStringForFileName reduces the input to ASCII. Fall back to a stable, unique name so that
            // exercise export directories derived from the title cannot collide.
            return exerciseId != null ? "exercise_" + exerciseId : "exercise";
        }
        return sanitizedTitle;
    }

    /**
     * helper method to get an exercise title for use in notifications, i.e. not null or empty
     *
     * @return a non-empty title for the exercise
     **/
    public String getExerciseNotificationTitle() {
        if (title == null || title.isBlank()) {
            return "unnamed exercise";
        }
        return title;
    }
}
