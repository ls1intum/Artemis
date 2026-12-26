package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Shared response projection of a {@link StudentExam}, used by the management/test-run endpoints in
 * {@code StudentExamResource} (student-exams list, working-time update, practice-exams-per-user, test-runs list,
 * create-test-run, toggle-to-submitted/-unsubmitted).
 * <p>
 * The test-run list projects its owner directly. For responses built from entities, {@link #withUser} and {@link #withExam}
 * include the corresponding nested DTO, while {@link #of} leaves both absent.
 * <p>
 * Never touches {@code exercises}, {@code examSessions}, or {@code studentParticipations}: those are lazy
 * associations that are not guaranteed to be fetched by every query backing these endpoints (OSIV is off), and none
 * of the seven in-scope endpoints serialize them today.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentExamDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, Integer workingTime, Boolean started, ZonedDateTime startedDate, Boolean submitted,
        ZonedDateTime submissionDate, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean testRun, UserNameDTO user, ExamForStudentExamDTO exam) {

    /** Constructs a management list entry. Both false and legacy null test-run flags denote regular exams. */
    public StudentExamDTO(long id, Integer workingTime, Boolean started, ZonedDateTime startedDate, Boolean submitted, ZonedDateTime submissionDate) {
        this(id, workingTime, started, startedDate, submitted, submissionDate, false, null, null);
    }

    /**
     * Constructs a test-run list entry from the selected run and owner columns.
     */
    public StudentExamDTO(long id, Integer workingTime, Boolean started, ZonedDateTime startedDate, Boolean submitted, ZonedDateTime submissionDate, Long userId, String login,
            String firstName, String lastName) {
        this(id, workingTime, started, startedDate, submitted, submissionDate, true,
                userId == null ? null : new UserNameDTO(userId, login, User.displayName(firstName, lastName, login)), null);
    }

    /**
     * Converts a StudentExam into a StudentExamDTO without the nested user or exam.
     *
     * @param studentExam the student exam to convert
     * @return the converted DTO, or null if the student exam is null
     */
    public static StudentExamDTO of(StudentExam studentExam) {
        return of(studentExam, false, false);
    }

    /**
     * Converts a StudentExam into a StudentExamDTO including the nested user (e.g. for the test-run list/creation
     * endpoints, whose client template reads {@code user.name}/{@code user.id}).
     *
     * @param studentExam the student exam to convert
     * @return the converted DTO, or null if the student exam is null
     */
    public static StudentExamDTO withUser(StudentExam studentExam) {
        return of(studentExam, true, false);
    }

    /**
     * Converts a StudentExam into a StudentExamDTO including the nested exam (and its course), e.g. for endpoints
     * whose client needs {@code exam.course} to compute course-level access rights.
     *
     * @param studentExam the student exam to convert
     * @return the converted DTO, or null if the student exam is null
     */
    public static StudentExamDTO withExam(StudentExam studentExam) {
        return of(studentExam, false, true);
    }

    private static StudentExamDTO of(StudentExam studentExam, boolean includeUser, boolean includeExam) {
        if (studentExam == null) {
            return null;
        }
        return new StudentExamDTO(studentExam.getId(), studentExam.getWorkingTime(), studentExam.isStarted(), studentExam.getStartedDate(), studentExam.isSubmitted(),
                studentExam.getSubmissionDate(), studentExam.isTestRun(), includeUser ? UserNameDTO.of(studentExam.getUser()) : null,
                includeExam ? ExamForStudentExamDTO.of(studentExam.getExam()) : null);
    }

    /** All attempts in a practice history share the course already loaded for authorization. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record PracticeAttemptDTO(long id, Integer workingTime, Boolean started, ZonedDateTime startedDate, Boolean submitted, ZonedDateTime submissionDate, long examId,
            String title, ExamMode examMode, int examWorkingTime) {

        /**
         * @param course the authorized course shared by the practice exams
         * @return the attempt with the exam and course details shown to the student
         */
        public StudentExamDTO withCourse(CourseForStudentExamDTO course) {
            return new StudentExamDTO(id, workingTime, started, startedDate, submitted, submissionDate, false, null,
                    new ExamForStudentExamDTO(examId, title, examMode, examWorkingTime, course));
        }
    }
}
