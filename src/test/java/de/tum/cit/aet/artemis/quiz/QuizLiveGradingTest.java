package de.tum.cit.aet.artemis.quiz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.repository.QuizSubmissionRepository;

class QuizLiveGradingTest {

    @Test
    void gradesEachAnswerOnceAndRoundsTheTotalIncludingUnansweredQuestions() {
        var question = mock(MultipleChoiceQuestion.class);
        when(question.getPoints()).thenReturn(2.0);
        var unanswered = new MultipleChoiceQuestion();
        unanswered.setPoints(1.0);
        var quiz = new QuizExercise();
        quiz.setCourse(new Course());
        quiz.setQuizQuestions(List.of(question, unanswered));
        quiz.setId(1L);

        var answer = new MultipleChoiceSubmittedAnswer();
        answer.setQuizQuestion(question);
        when(question.scoreForAnswer(answer)).thenReturn(1.0);
        var submission = new QuizSubmission();
        submission.addSubmittedAnswers(answer);
        submission.setParticipation(new StudentParticipation());
        submission.setSubmitted(true);
        var repository = mock(QuizSubmissionRepository.class, CALLS_REAL_METHODS);
        when(repository.findLiveSubmissionsForGrading(quiz.getId(), List.of(2L))).thenReturn(List.of(submission));

        var results = repository.gradeLiveBatch(quiz, List.of(2L));

        verify(question).scoreForAnswer(answer);
        assertThat(answer.getScoreInPoints()).isEqualTo(1.0);
        assertThat(submission.getScoreInPoints()).isEqualTo(1.0);
        assertThat(results).singleElement().satisfies(result -> assertThat(result.getScore()).isEqualTo(33.3));
    }
}
