package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.ParticipationInterface;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/**
 * What decides which results and which feedback of a participation a student may see. Callers that hold the participation create it with {@link #of}, so that there is only one
 * implementation of these decisions.
 *
 * @param participation         the owner and the individual due date
 * @param exerciseId            the id of the exercise
 * @param courseId              the id of the course of the exercise, also for an exam exercise
 * @param programmingExercise   whether it is a programming exercise
 * @param showsTestNames        whether students see the names of the test cases
 * @param dueDate               the due date of the exercise
 * @param assessmentDueDate     the assessment due date of the exercise
 * @param examId                the id of the exam, null for a course exercise. All other exam values are null then as well.
 * @param examMode              the mode of the exam
 * @param examStartDate         the start of the exam
 * @param examWorkingTime       the working time of the exam in seconds
 * @param examPublishResultDate the date on which the results of the exam are published
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipationVisibilityDTO(ParticipationAccessDTO participation, Long exerciseId, @Nullable Long courseId, boolean programmingExercise, boolean showsTestNames,
        @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate, @Nullable Long examId, @Nullable ExamMode examMode, @Nullable ZonedDateTime examStartDate,
        @Nullable Integer examWorkingTime, @Nullable ZonedDateTime examPublishResultDate) {

    /**
     * @param participation a loaded participation with its exercise, and with the exam of an exam exercise
     * @return the values that decide about the visibility
     */
    public static ParticipationVisibilityDTO of(ParticipationInterface participation) {
        Exercise exercise = participation.getExercise();
        Exam exam = exercise.getExam();
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        return new ParticipationVisibilityDTO(ParticipationAccessDTO.of(participation), exercise.getId(), course == null ? null : course.getId(),
                exercise instanceof ProgrammingExercise,
                exercise instanceof ProgrammingExercise programmingExercise && Boolean.TRUE.equals(programmingExercise.getShowTestNamesToStudents()), exercise.getDueDate(),
                exercise.getAssessmentDueDate(), exam == null ? null : exam.getId(), exam == null ? null : exam.getExamMode(), exam == null ? null : exam.getStartDate(),
                exam == null ? null : exam.getWorkingTime(), exam == null ? null : exam.getPublishResultsDate());
    }

    /**
     * @return whether the exercise belongs to an exam rather than directly to a course
     */
    public boolean isExamExercise() {
        return examId != null;
    }

    /**
     * @return whether the exercise belongs to a practice exam
     */
    public boolean isPracticeExamExercise() {
        return isExamExercise() && !examMode.isReal();
    }

    /**
     * @return whether a programming exercise hides the names of its test cases from students
     */
    public boolean hidesTestNames() {
        return programmingExercise && !showsTestNames;
    }
}
