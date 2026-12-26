package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.service.QuizResultService;

@ExtendWith(MockitoExtension.class)
class ExamQuizEvaluationTest {

    @Mock
    private QuizResultService quizResultService;

    @InjectMocks
    private ExamService examService;

    @Test
    void attemptsEveryQuizOnceAndReportsFailuresToTheInstructor() {
        var exam = new Exam();
        var group = new ExerciseGroup();
        exam.setExerciseGroups(List.of(group));
        var one = new QuizExercise();
        one.setId(1L);
        var two = new QuizExercise();
        two.setId(2L);
        var three = new QuizExercise();
        three.setId(3L);
        group.setExercises(Set.of(one, two, three));
        var firstFailure = new DataAccessResourceFailureException("First failed write");
        var laterFailure = new IllegalStateException("Another failed quiz");
        doThrow(firstFailure).doNothing().doThrow(laterFailure).when(quizResultService).evaluateQuiz(anyLong());

        assertThatThrownBy(() -> examService.evaluateQuizExercises(exam)).isSameAs(firstFailure);
        assertThat(firstFailure.getSuppressed()).containsExactly(laterFailure);
        verify(quizResultService).evaluateQuiz(1L);
        verify(quizResultService).evaluateQuiz(2L);
        verify(quizResultService).evaluateQuiz(3L);
        verifyNoMoreInteractions(quizResultService);
    }
}
