package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.function.BiFunction;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/** Course or exam context shared by exercise detail responses, retaining their existing nested group projections. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseResponseContextDTO<G>(Long courseId, Double courseAccuracyOfScores, CourseForQuizExerciseDTO course, Long exerciseGroupId, Long examId,
        ZonedDateTime examPublishResultsDate, G exerciseGroup) {

    /**
     * Maps exam context only for exam exercises, and direct course context otherwise.
     *
     * @param <G>          nested group projection type used by the endpoint
     * @param exercise     exercise to map
     * @param athenaConfig the Athena settings of the exercise's course, or null if the response does not report them
     * @param groupMapper  endpoint-specific projection of the exercise group, which reports the same Athena settings
     * @return the mutually exclusive course or exam context
     */
    public static <G> ExerciseResponseContextDTO<G> of(Exercise exercise, @Nullable CourseAthenaConfigDTO athenaConfig,
            BiFunction<ExerciseGroup, @Nullable CourseAthenaConfigDTO, G> groupMapper) {
        if (exercise.isExamExercise()) {
            ExerciseGroup group = exercise.getExerciseGroup();
            Exam exam = exercise.getExam();
            return new ExerciseResponseContextDTO<>(null, null, null, group != null ? group.getId() : null, exam != null ? exam.getId() : null,
                    exam != null ? exam.getPublishResultsDate() : null, groupMapper.apply(group, athenaConfig));
        }
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        return new ExerciseResponseContextDTO<>(course != null ? course.getId() : null,
                course != null && course.getAccuracyOfScores() != null ? course.getAccuracyOfScores().doubleValue() : null, CourseForQuizExerciseDTO.of(course, athenaConfig), null,
                null, null, null);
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
