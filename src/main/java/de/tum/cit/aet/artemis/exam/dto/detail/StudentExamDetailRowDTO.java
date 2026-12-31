package de.tum.cit.aet.artemis.exam.dto.detail;

import java.time.Instant;
import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.summary.ExamForSummaryDTO;

/**
 * The stored values of a student exam with its student and its exam, for the instructor detail.
 *
 * @param attemptMode the exam mode stored with the student exam
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentExamDetailRowDTO(long id, ExamMode attemptMode, @Nullable Integer workingTime, @Nullable Boolean started, @Nullable ZonedDateTime startedDate,
        @Nullable Boolean submitted, @Nullable ZonedDateTime submissionDate, boolean testRun, @Nullable Instant createdDate, UserForDetailDTO user, ExamForSummaryDTO exam) {

    /**
     * Used by queries.
     */
    public StudentExamDetailRowDTO(long id, ExamMode attemptMode, Integer workingTime, Boolean started, ZonedDateTime startedDate, Boolean submitted, ZonedDateTime submissionDate,
            boolean testRun, Instant createdDate, Long userId, String login, String firstName, String lastName, String email, String registrationNumber, ExamForSummaryDTO exam) {
        this(id, attemptMode, workingTime, started, startedDate, submitted, submissionDate, testRun, createdDate,
                new UserForDetailDTO(userId, login, User.displayName(firstName, lastName, login), email, registrationNumber), exam);
    }

    /**
     * @return see {@link StudentExam#isEnded()}
     */
    public @Nullable Boolean ended() {
        var details = exam.exam();
        var supervisedSessionEndDate = details.examMode() == ExamMode.PRACTICE_WITH_SUPERVISED_SESSION ? Exam.supervisedSessionEndDate(details.startDate(), details.workingTime())
                : null;
        return StudentExam.isEnded(details.examMode(), details.startDate(), supervisedSessionEndDate, testRun, started, startedDate, workingTime);
    }

    /**
     * @return see {@link StudentExam#shouldRevealQuizSolutions()}
     */
    public boolean shouldRevealQuizSolutions() {
        return StudentExam.shouldRevealQuizSolutions(testRun, exam.exam().examMode(), submitted, exam.publishResultsDate());
    }
}
