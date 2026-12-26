package de.tum.cit.aet.artemis.quiz.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.exception.QuizEvaluationException;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizExerciseTestRepository;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizSubmissionTestRepository;

class QuizResultServiceTest {

    private final QuizExerciseTestRepository exercises = mock(QuizExerciseTestRepository.class);

    private final QuizSubmissionTestRepository submissions = mock(QuizSubmissionTestRepository.class);

    private final QuizStatisticsService statistics = mock(QuizStatisticsService.class);

    private final QuizResultService service = new QuizResultService(exercises, statistics, submissions);

    @Test
    void retriesRolledBackGroupsAndNotifiesOnceForTheSuccessfulSubmissions() {
        var ids = List.of(1L, 2L, 3L, 4L);
        var quiz = quizWithCandidates(ids);
        var failure = new QuizEvaluationException(1L, new IllegalArgumentException("Invalid answer"));
        when(submissions.evaluateBatch(quiz, ids)).thenThrow(failure);
        when(submissions.evaluateBatch(quiz, List.of(1L, 2L))).thenThrow(failure);
        when(submissions.evaluateBatch(quiz, List.of(1L))).thenThrow(failure);
        when(submissions.evaluateBatch(quiz, List.of(2L))).thenReturn(1);
        when(submissions.evaluateBatch(quiz, List.of(3L, 4L))).thenReturn(2);

        service.evaluateQuiz(42L);

        verify(submissions).evaluateBatch(quiz, List.of(1L));
        verify(submissions).evaluateBatch(quiz, List.of(2L));
        verify(submissions).evaluateBatch(quiz, List.of(3L, 4L));
        verify(statistics).notifyStatisticsChanged(42L);
    }

    @Test
    void doesNotRetryEverySubmissionWhenTheDatabaseIsUnavailable() {
        var ids = List.of(1L, 2L);
        var quiz = quizWithCandidates(ids);
        var failure = new DataAccessResourceFailureException("Database unavailable");
        when(submissions.evaluateBatch(quiz, ids)).thenThrow(failure);

        assertThatThrownBy(() -> service.evaluateQuiz(42L)).isSameAs(failure);
        verify(submissions).findEvaluationCandidates(42L);
        verify(submissions).evaluateBatch(quiz, ids);
        verifyNoMoreInteractions(submissions);
        verifyNoInteractions(statistics);
    }

    @Test
    void notifiesOnceWhenALaterBatchFailsAfterTwoCommits() {
        var ids = LongStream.rangeClosed(1, 201).boxed().toList();
        var quiz = quizWithCandidates(ids);
        var failure = new DataAccessResourceFailureException("Database unavailable");
        when(submissions.evaluateBatch(quiz, ids.subList(0, 100))).thenReturn(100);
        when(submissions.evaluateBatch(quiz, ids.subList(100, 200))).thenReturn(100);
        when(submissions.evaluateBatch(quiz, List.of(201L))).thenThrow(failure);

        assertThatThrownBy(() -> service.evaluateQuiz(42L)).isSameAs(failure);

        verify(statistics).notifyStatisticsChanged(42L);
    }

    @Test
    void notifiesForCommittedHalfWhenTheOtherHalfFails() {
        var ids = List.of(1L, 2L);
        var quiz = quizWithCandidates(ids);
        var failure = new DataAccessResourceFailureException("Database unavailable");
        when(submissions.evaluateBatch(quiz, ids)).thenThrow(new QuizEvaluationException(2L, new IllegalArgumentException("Invalid answer")));
        when(submissions.evaluateBatch(quiz, List.of(1L))).thenReturn(1);
        when(submissions.evaluateBatch(quiz, List.of(2L))).thenThrow(failure);

        assertThatThrownBy(() -> service.evaluateQuiz(42L)).isSameAs(failure);

        verify(statistics).notifyStatisticsChanged(42L);
    }

    @Test
    void notificationFailureDoesNotMaskTheDatabaseFailure() {
        var ids = LongStream.rangeClosed(1, 101).boxed().toList();
        var quiz = quizWithCandidates(ids);
        var failure = new DataAccessResourceFailureException("Database unavailable");
        var notificationFailure = new IllegalStateException("Scheduler unavailable");
        when(submissions.evaluateBatch(quiz, ids.subList(0, 100))).thenReturn(100);
        when(submissions.evaluateBatch(quiz, List.of(101L))).thenThrow(failure);
        doThrow(notificationFailure).when(statistics).notifyStatisticsChanged(42L);

        assertThatThrownBy(() -> service.evaluateQuiz(42L)).isSameAs(failure).hasSuppressedException(notificationFailure);
    }

    @Test
    void skipsStatisticsIfAnotherEvaluationAlreadyFinished() {
        var quiz = quizWithCandidates(List.of(1L));
        when(submissions.evaluateBatch(quiz, List.of(1L))).thenReturn(0);

        service.evaluateQuiz(42L);

        verifyNoInteractions(statistics);
    }

    private QuizExercise quizWithCandidates(List<Long> ids) {
        var quiz = new QuizExercise();
        quiz.setId(42L);
        when(exercises.findByIdWithQuestionsElseThrow(42L)).thenReturn(quiz);
        when(submissions.findEvaluationCandidates(42L)).thenReturn(ids);
        return quiz;
    }
}
