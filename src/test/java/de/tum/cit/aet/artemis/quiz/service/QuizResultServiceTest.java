package de.tum.cit.aet.artemis.quiz.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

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
        var quiz = new QuizExercise();
        quiz.setId(42L);
        when(exercises.findByIdWithQuestionsElseThrow(42L)).thenReturn(quiz);
        var ids = List.of(1L, 2L, 3L, 4L);
        when(submissions.findEvaluationCandidates(42L)).thenReturn(ids);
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
        var quiz = new QuizExercise();
        quiz.setId(42L);
        var ids = List.of(1L, 2L);
        when(exercises.findByIdWithQuestionsElseThrow(42L)).thenReturn(quiz);
        when(submissions.findEvaluationCandidates(42L)).thenReturn(ids);
        var failure = new DataAccessResourceFailureException("Database unavailable");
        when(submissions.evaluateBatch(quiz, ids)).thenThrow(failure);

        assertThatThrownBy(() -> service.evaluateQuiz(42L)).isSameAs(failure);
        verify(submissions).findEvaluationCandidates(42L);
        verify(submissions).evaluateBatch(quiz, ids);
        verifyNoMoreInteractions(submissions);
        verifyNoInteractions(statistics);
    }

    @Test
    void skipsStatisticsIfAnotherEvaluationAlreadyFinished() {
        var quiz = new QuizExercise();
        quiz.setId(42L);
        when(exercises.findByIdWithQuestionsElseThrow(42L)).thenReturn(quiz);
        when(submissions.findEvaluationCandidates(42L)).thenReturn(List.of(1L));
        when(submissions.evaluateBatch(quiz, List.of(1L))).thenReturn(0);

        service.evaluateQuiz(42L);

        verifyNoInteractions(statistics);
    }
}
