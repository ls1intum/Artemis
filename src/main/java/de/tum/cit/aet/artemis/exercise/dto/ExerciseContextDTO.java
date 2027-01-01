package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/**
 * An exercise with its course or exam, as shown next to a submission.
 *
 * @param exercise  the exercise
 * @param solution  the grading instructions and the example solution
 * @param course    the course of the exercise or of its exam, null if the view leaves it out
 * @param examGroup the group of an exam exercise, null for a course exercise
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseContextDTO(ExerciseRowDTO exercise, ExerciseSolutionRowDTO solution, @Nullable CourseForQuizExerciseDTO course, @Nullable ExamGroupRowDTO examGroup) {

    /** The query creates the group even for course exercises. */
    public ExerciseContextDTO {
        examGroup = examGroup == null || examGroup.id() == null ? null : examGroup;
    }

    public long id() {
        return exercise.id();
    }

    public ExerciseType exerciseType() {
        return exercise.exerciseType();
    }

    public boolean isExamExercise() {
        return examGroup != null;
    }

    /**
     * Leaves out what {@link Exercise#filterSensitiveInformation()} removes: the grading instructions, and the example solution until it is published.
     *
     * @return the exercise for students
     */
    public ExerciseContextDTO withoutSensitiveInformation() {
        ZonedDateTime publicationDate = examGroup != null ? examGroup.exampleSolutionPublicationDate() : exercise.exampleSolutionPublicationDate();
        var visibleSolution = Exercise.isExampleSolutionPublished(publicationDate)
                ? new ExerciseSolutionRowDTO(null, solution.exampleSolution(), solution.exampleSolutionModel(), solution.exampleSolutionExplanation())
                : new ExerciseSolutionRowDTO(null, null, null, null);
        return new ExerciseContextDTO(exercise, visibleSolution, course, examGroup);
    }

    /**
     * @return an exam exercise without its exam and course, a course exercise unchanged
     */
    public ExerciseContextDTO withoutExam() {
        return examGroup == null ? this : new ExerciseContextDTO(exercise, solution, null, examGroup.withoutExam());
    }

    /**
     * @return an exam exercise without the course of its exam, a course exercise unchanged
     */
    public ExerciseContextDTO withoutExamCourse() {
        return examGroup == null ? this : new ExerciseContextDTO(exercise, solution, null, examGroup);
    }
}
