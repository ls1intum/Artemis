package de.tum.cit.aet.artemis.exam.api;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.service.ExamAccessService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;

@Conditional(ExamEnabled.class)
@Controller
@Lazy
public class ExamAccessApi extends AbstractExamApi {

    private final ExamAccessService examAccessService;

    public ExamAccessApi(ExamAccessService examAccessService) {
        this.examAccessService = examAccessService;
    }

    /**
     * Checks if the current user is allowed to access the course as a student and the exam.
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     */
    public void checkCourseAndExamAccessForStudentElseThrow(Long courseId, Long examId) {
        examAccessService.checkCourseAndExamAccessForStudentElseThrow(courseId, examId);
    }

    /**
     * Checks if the current user is allowed to access the course as an editor and the exam.
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     */
    public void checkCourseAndExamAccessForEditorElseThrow(Long courseId, Long examId) {
        examAccessService.checkCourseAndExamAccessForEditorElseThrow(courseId, examId);
    }

    /**
     * Checks if the current user is allowed to access the course as an instructor and the exam.
     *
     * @param courseId The id of the course
     * @param examId   The id of the exam
     */
    public void checkCourseAndExamAccessForInstructorElseThrow(Long courseId, Long examId) {
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
    }

    /**
     * Checks if the current user is allowed to access example solutions for the given exam exercise.
     *
     * @param examExercise The exam exercise to check access for
     */
    public void checkExamExerciseForExampleSolutionAccessElseThrow(Exercise examExercise) {
        examAccessService.checkExamExerciseForExampleSolutionAccessElseThrow(examExercise);
    }

    /**
     * Checks that the current user may read exam exercise content such as quiz pictures: teaching assistants and above always,
     * students only with a student exam of this exam once the exam content is available.
     *
     * @param exerciseId the id of the exam exercise
     * @param user       the current user, loaded with its course roles
     */
    public void checkExamContentAvailableForStudentElseThrow(long exerciseId, User user) {
        examAccessService.checkExamContentAvailableForStudentElseThrow(exerciseId, user);
    }

    /**
     * Checks actual student-exam enrollment and publication for the fixed student snapshot operation.
     *
     * @param exercise the exam exercise
     */
    public void checkStudentExampleSolutionAccessElseThrow(Exercise exercise) {
        examAccessService.checkStudentExampleSolutionAccessElseThrow(exercise);
    }

    /**
     * Checks if the user is allowed to see the exam result.
     * Otherwise, throws a {@link AccessForbiddenException}.
     *
     * @param examExercise         - Exam Exercise that the result is requested for
     * @param studentParticipation - used to retrieve the individual exam working time
     * @param user                 - User that requests the result
     * @throws ConflictException if examExercise does not belong to an exam
     */
    public void checkIfAllowedToGetExamResult(Exercise examExercise, StudentParticipation studentParticipation, User user) {
        examAccessService.checkIfAllowedToGetExamResult(examExercise, studentParticipation, user);
    }

    /**
     * Checks that the content of an exam exercise is already available to the owner of a participation.
     *
     * @param examExercise         the owning exam exercise
     * @param studentParticipation the participation of the owner
     */
    public void checkExamContentReleasedToOwnerElseThrow(Exercise examExercise, StudentParticipation studentParticipation) {
        examAccessService.checkExamContentReleasedToOwnerElseThrow(examExercise, studentParticipation);
    }

    /**
     * Checks exam result timing for the fixed owner projection.
     *
     * @param examExercise         the owning exam exercise
     * @param studentParticipation the participation used for individual working time
     */
    public void checkIfOwnerAllowedToGetExamResult(Exercise examExercise, StudentParticipation studentParticipation) {
        examAccessService.checkIfOwnerAllowedToGetExamResult(examExercise, studentParticipation);
    }

}
