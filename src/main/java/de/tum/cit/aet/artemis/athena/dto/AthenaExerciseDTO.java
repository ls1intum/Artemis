package de.tum.cit.aet.artemis.athena.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;

/**
 * The part of an exercise that the Athena services need to schedule and to send requests.
 *
 * @param courseId the id of the course of the exercise, directly or through its exam
 * @param modeling the content sent for a modeling exercise, {@code null} for the other types, whose content is read when it is sent
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AthenaExerciseDTO(long id, String title, ExerciseType type, @Nullable AssessmentType assessmentType, @Nullable ZonedDateTime dueDate, @Nullable Long courseId,
        @Nullable ModelingContentDTO modeling) {

    /** The content of a modeling exercise that is sent to Athena. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ModelingContentDTO(double maxPoints, double bonusPoints, @Nullable String gradingInstructions, @Nullable String problemStatement,
            @Nullable String exampleSolutionModel) {
    }

    /** Maps a row of the query for the exercises to schedule. The modeling fields are {@code null} for the other types. */
    public AthenaExerciseDTO(long id, String title, Class<?> type, AssessmentType assessmentType, ZonedDateTime dueDate, Long courseId, Double maxPoints, Double bonusPoints,
            String gradingInstructions, String problemStatement, String exampleSolutionModel) {
        this(id, title, ExerciseType.getExerciseTypeFromClass(type), assessmentType, dueDate, courseId,
                ModelingExercise.class.isAssignableFrom(type) ? new ModelingContentDTO(maxPoints, bonusPoints, gradingInstructions, problemStatement, exampleSolutionModel) : null);
    }

    /**
     * Reads the fields from a loaded exercise.
     *
     * @param exercise the exercise
     * @return the fields that the Athena services need
     */
    public static AthenaExerciseDTO of(Exercise exercise) {
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        ModelingContentDTO modeling = exercise instanceof ModelingExercise modelingExercise
                ? new ModelingContentDTO(modelingExercise.getMaxPoints(), modelingExercise.getBonusPoints(), modelingExercise.getGradingInstructions(),
                        modelingExercise.getProblemStatement(), modelingExercise.getExampleSolutionModel())
                : null;
        return new AthenaExerciseDTO(exercise.getId(), exercise.getTitle(), exercise.getExerciseType(), exercise.getAssessmentType(), exercise.getDueDate(),
                course == null ? null : course.getId(), modeling);
    }
}
