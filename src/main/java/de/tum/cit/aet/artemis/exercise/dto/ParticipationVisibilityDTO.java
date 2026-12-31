package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;

/**
 * What decides who may open a participation and when its results are released.
 *
 * @param id                   the id of the participation
 * @param studentParticipation whether it belongs to a student or a team, false for the template, the solution and example participations
 * @param programming          whether it is a participation in a programming exercise
 * @param testRun              whether it is an exam test run or used for practice
 * @param individualDueDate    the individual due date
 * @param studentId            the id of the student, null for a team
 * @param exerciseId           the id of the exercise
 * @param courseId             the id of the course of the exercise, also for an exam exercise
 * @param dueDate              the due date of the exercise
 * @param assessmentDueDate    the assessment due date of the exercise
 * @param examExercise         whether the exercise belongs to an exam
 * @param examMode             the mode of the exam, null for a course exercise
 * @param examStartDate        the start of the exam
 * @param publishResultsDate   when the results of the exam are published
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipationVisibilityDTO(Long id, boolean studentParticipation, boolean programming, boolean testRun, @Nullable ZonedDateTime individualDueDate,
        @Nullable Long studentId, long exerciseId, @Nullable Long courseId, @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate, boolean examExercise,
        @Nullable ExamMode examMode, @Nullable ZonedDateTime examStartDate, @Nullable ZonedDateTime publishResultsDate) {

    /**
     * @param participation a participation whose exercise, and exam if it has one, are loaded
     * @return the values of the participation
     */
    public static ParticipationVisibilityDTO of(Participation participation) {
        var exercise = participation.getExercise();
        var exam = exercise.getExam();
        var course = exercise.getCourseViaExerciseGroupOrCourseMember();
        Long studentId = participation instanceof StudentParticipation studentParticipation ? studentParticipation.getStudent().map(student -> student.getId()).orElse(null) : null;
        return new ParticipationVisibilityDTO(participation.getId(), participation instanceof StudentParticipation, participation instanceof ProgrammingExerciseParticipation,
                participation.isTestRun(), participation.getIndividualDueDate(), studentId, exercise.getId(), course == null ? null : course.getId(), exercise.getDueDate(),
                exercise.getAssessmentDueDate(), exercise.isExamExercise(), exam == null ? null : exam.getExamMode(), exam == null ? null : exam.getStartDate(),
                exam == null ? null : exam.getPublishResultsDate());
    }
}
