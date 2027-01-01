package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;

/**
 * The columns of an exercise that its editors show.
 *
 * @param id                                     the id
 * @param exerciseType                           the type
 * @param title                                  the title
 * @param shortName                              the short name
 * @param difficulty                             the difficulty
 * @param mode                                   whether students work alone or in teams
 * @param maxPoints                              the maximum points
 * @param bonusPoints                            the bonus points
 * @param includedInOverallScore                 how the exercise counts for the course score
 * @param releaseDate                            the release date
 * @param startDate                              the start date
 * @param dueDate                                the due date
 * @param assessmentDueDate                      the assessment due date
 * @param exampleSolutionPublicationDate         when the example solution of a course exercise is published
 * @param assessmentType                         the assessment type
 * @param secondCorrectionEnabled                whether a second correction is enabled
 * @param presentationScoreEnabled               whether presentations are graded
 * @param problemStatement                       the problem statement
 * @param diagramType                            the diagram type of a modeling exercise
 * @param filePattern                            the allowed file endings of a file upload exercise
 * @param allowComplaintsForAutomaticAssessments whether students may complain about automatic assessments
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseRowDTO(long id, ExerciseType exerciseType, @Nullable String title, @Nullable String shortName, @Nullable DifficultyLevel difficulty,
        @Nullable ExerciseMode mode, @Nullable Double maxPoints, @Nullable Double bonusPoints, @Nullable IncludedInOverallScore includedInOverallScore,
        @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate,
        @Nullable ZonedDateTime exampleSolutionPublicationDate, @Nullable AssessmentType assessmentType, boolean secondCorrectionEnabled,
        @Nullable Boolean presentationScoreEnabled, @Nullable String problemStatement, @Nullable DiagramType diagramType, @Nullable String filePattern,
        boolean allowComplaintsForAutomaticAssessments) {

    /** Used by the queries, which select the entity class of the exercise. */
    public ExerciseRowDTO(long id, Class<? extends Exercise> exerciseClass, @Nullable String title, @Nullable String shortName, @Nullable DifficultyLevel difficulty,
            @Nullable ExerciseMode mode, @Nullable Double maxPoints, @Nullable Double bonusPoints, @Nullable IncludedInOverallScore includedInOverallScore,
            @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate,
            @Nullable ZonedDateTime exampleSolutionPublicationDate, @Nullable AssessmentType assessmentType, @Nullable Boolean secondCorrectionEnabled,
            @Nullable Boolean presentationScoreEnabled, @Nullable String problemStatement, @Nullable DiagramType diagramType, @Nullable String filePattern,
            boolean allowComplaintsForAutomaticAssessments) {
        this(id, ExerciseType.getExerciseTypeFromClass(exerciseClass), title, shortName, difficulty, mode, maxPoints, bonusPoints, includedInOverallScore, releaseDate, startDate,
                dueDate, assessmentDueDate, exampleSolutionPublicationDate, assessmentType, Boolean.TRUE.equals(secondCorrectionEnabled), presentationScoreEnabled,
                problemStatement, diagramType, filePattern, allowComplaintsForAutomaticAssessments);
    }

    /**
     * @return the type as the exercise responses name it
     */
    public String type() {
        return exerciseType.getValue();
    }
}
