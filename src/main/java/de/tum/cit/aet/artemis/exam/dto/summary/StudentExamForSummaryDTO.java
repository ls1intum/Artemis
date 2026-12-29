package de.tum.cit.aet.artemis.exam.dto.summary;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseForConductionDTO;

/**
 * Response projection of a {@link StudentExam} for the exam summary endpoint
 * ({@code .../student-exams/{id}/summary}), shown to a student after they have submitted their exam.
 * <p>
 * The summary wire is byte-compatible with the conduction wire for the student-facing masked graph the endpoint used
 * to return directly, so it reuses the conduction leaf projections ({@link ExamExerciseForConductionDTO} for the
 * exercises with their masked/assessed participations, submissions and results; {@link UserNameDTO} for the student).
 * Three shapes differ from conduction: the summary carries no exam sessions; the nested exam additionally carries
 * {@code publishResultsDate} ({@link ExamForSummaryDTO}) because the summary client reads it to gate result /
 * example-solution visibility; and, once the student exam's results are
 * published ({@link StudentExam#areResultsPublishedYet}), the exercise-level quiz questions are projected <em>with</em>
 * their solutions (mirroring the pre-DTO wire, which stopped masking quizzes after the publish date) so the post-publish
 * quiz summary UI can show which answers were correct. That publish flag is threaded through
 * {@link ExamExerciseForConductionDTO#of(de.tum.cit.aet.artemis.exercise.domain.Exercise, boolean)} down to the
 * quiz-question projection; before publish the quiz questions stay solution-hidden exactly as in conduction.
 * <p>
 * As with conduction, the {@code fetchParticipationsSubmissionsAndResultsForExam} masking runs on the entity before
 * this factory, so the factory only copies fields and re-adds nothing that was stripped; the (unchanged) client keeps
 * typing the response as its full {@code StudentExam} model, and the summary-semantics oracle tests deserialize the
 * wire back into {@link StudentExam} unchanged.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentExamForSummaryDTO(long id, Integer workingTime, Boolean started, ZonedDateTime startedDate, Boolean submitted, ZonedDateTime submissionDate, boolean testRun,
        Boolean ended, boolean finished, Instant createdDate, UserNameDTO user, ExamForSummaryDTO exam, List<ExamExerciseForConductionDTO> exercises) {

    /**
     * Converts a (masked, summary-prepared) StudentExam into a StudentExamForSummaryDTO.
     *
     * @param studentExam                    the student exam to convert
     * @param athenaFormativeFeedbackEnabled whether Athena formative feedback is enabled in the course of the exam, or null if the page does not offer AI feedback
     * @return the converted DTO, or null if the student exam is null
     */
    public static StudentExamForSummaryDTO of(StudentExam studentExam, @Nullable Boolean athenaFormativeFeedbackEnabled) {
        if (studentExam == null) {
            return null;
        }
        // Single publish gate for quiz solutions: see StudentExam#shouldRevealQuizSolutions.
        boolean includeQuizSolutions = studentExam.shouldRevealQuizSolutions();
        var entityExercises = studentExam.getExercises();
        List<ExamExerciseForConductionDTO> exercises = (entityExercises == null || !Hibernate.isInitialized(entityExercises)) ? null
                : entityExercises.stream().filter(Objects::nonNull).map(exercise -> ExamExerciseForConductionDTO.of(exercise, includeQuizSolutions, Map.of(), null)).toList();
        return new StudentExamForSummaryDTO(studentExam.getId(), studentExam.getWorkingTime(), studentExam.isStarted(), studentExam.getStartedDate(), studentExam.isSubmitted(),
                studentExam.getSubmissionDate(), studentExam.isTestRun(), studentExam.isEnded(), studentExam.isFinished(), studentExam.getCreatedDate(),
                UserNameDTO.of(studentExam.getUser()), ExamForSummaryDTO.of(studentExam.getExam(), athenaFormativeFeedbackEnabled), exercises);
    }
}
