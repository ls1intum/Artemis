package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.function.BiFunction;
import java.util.function.Function;


import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;

/** Course or exam context shared by exercise detail responses, retaining their existing nested group projections. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseResponseContextDTO<G>(Long courseId, Double courseAccuracyOfScores, CourseForQuizExerciseDTO course, Long exerciseGroupId, Long examId,
        ZonedDateTime examPublishResultsDate, G exerciseGroup) {

    /**
     * Maps exam context only for exam exercises, and direct course context otherwise.
     *
     * @param <G>         nested group projection type used by the endpoint
     * @param exercise    exercise to map
     * @param groupMapper endpoint-specific projection of the exercise group
     * @return the mutually exclusive course or exam context
     */
    public static <G> ExerciseResponseContextDTO<G> of(ExerciseDataDTO exercise, Function<ExerciseGroupContextDTO, G> groupMapper) {
        ExerciseGroupContextDTO group = exercise.exerciseGroup();
        if (group != null) {
            ExerciseGroupContextDTO.ExamContextDTO exam = group.exam();
            return new ExerciseResponseContextDTO<>(null, null, null, group.id(), exam != null ? exam.id() : null, exam != null ? exam.publishResultsDate() : null,
                    groupMapper.apply(group));
        }
        ExerciseCourseDTO course = exercise.course();
        return new ExerciseResponseContextDTO<>(course != null ? course.id() : null,
                course != null && course.accuracyOfScores() != null ? course.accuracyOfScores().doubleValue() : null, CourseForQuizExerciseDTO.of(course), null, null, null, null);
    }

    /**
     * Form of {@link #of(Exercise, CourseAthenaConfigDTO, BiFunction)} for an exercise that was read as a projection.
     *
     * @param <G>         nested group projection type used by the endpoint
     * @param exercise    exercise to map
     * @param groupMapper endpoint-specific projection of the exercise group
     * @return the mutually exclusive course or exam context
     */
    public static <G> ExerciseResponseContextDTO<G> of(ExerciseContextDTO exercise, Function<ExerciseContextDTO, G> groupMapper) {
        ExamGroupRowDTO group = exercise.examGroup();
        if (group != null) {
            return new ExerciseResponseContextDTO<>(null, null, null, group.id(), group.examId(), group.publishResultsDate(), groupMapper.apply(exercise));
        }
        CourseForQuizExerciseDTO course = exercise.course();
        return new ExerciseResponseContextDTO<>(course.id(), course.accuracyOfScores() != null ? course.accuracyOfScores().doubleValue() : null, course, null, null, null, null);
    }
}
