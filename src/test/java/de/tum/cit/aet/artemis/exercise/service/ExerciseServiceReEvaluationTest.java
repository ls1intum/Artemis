package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

@ExtendWith(MockitoExtension.class)
class ExerciseServiceReEvaluationTest {

    @Mock
    private AuthorizationCheckService authCheckService;

    @Mock
    private ResultTestRepository resultRepository;

    @Mock
    private FeedbackRepository feedbackRepository;

    @Mock
    private GradingCriterionRepository gradingCriterionRepository;

    @InjectMocks
    private ExerciseService exerciseService;

    @Test
    void theRemainingResultsAreReEvaluatedWhenOneFails() {
        var exercise = new TextExercise();
        exercise.setId(1L);
        var first = result(1L);
        var broken = result(2L);
        var last = result(3L);
        when(resultRepository.findWithEagerSubmissionAndFeedbackByExerciseId(1L)).thenReturn(List.of(first, broken, last));
        when(resultRepository.saveAssessmentWithFeedback(first)).thenReturn(first);
        when(resultRepository.saveAssessmentWithFeedback(broken)).thenThrow(new IllegalStateException("cannot be saved"));
        when(resultRepository.saveAssessmentWithFeedback(last)).thenReturn(last);

        List<Result> failedResults = exerciseService.reEvaluateExercise(exercise, false);

        verify(resultRepository).saveAssessmentWithFeedback(last);
        assertThat(failedResults).containsExactly(broken);
    }

    @Test
    void feedbackOfADeletedInstructionIsDeletedBeforeTheScoresAreCalculated() {
        var exercise = new TextExercise();
        exercise.setId(1L);
        var criterion = new GradingCriterion();
        var deletedInstruction = new GradingInstruction();
        deletedInstruction.setId(5L);
        criterion.setStructuredGradingInstructions(Set.of(deletedInstruction));
        var feedback = new Feedback();
        feedback.setId(7L);
        when(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(1L)).thenReturn(Set.of(criterion));
        when(feedbackRepository.findFeedbackByGradingInstructionIds(List.of(5L))).thenReturn(List.of(feedback));

        exerciseService.reEvaluateExercise(exercise, true);

        // a result that fails now must get the right score when its assessment is submitted again
        InOrder order = inOrder(feedbackRepository, resultRepository);
        order.verify(feedbackRepository).deleteAllByIdInBatch(List.of(7L));
        order.verify(resultRepository).findWithEagerSubmissionAndFeedbackByExerciseId(1L);
    }

    @ParameterizedTest
    @CsvSource({ "true, 'Ada Lovelace (ada1), ID 43'", "false, 'ID 42, ID 43'" })
    void theMessageNamesTheStudentsOnlyForInstructors(boolean isInstructor, String expectedParticipants) {
        var exercise = new TextExercise();
        when(authCheckService.isAtLeastInstructorForExercise(exercise)).thenReturn(isInstructor);
        var student = new User();
        student.setLogin("ada1");
        student.setFirstName("Ada");
        student.setLastName("Lovelace");
        var participation = new StudentParticipation();
        participation.setId(42L);
        participation.setParticipant(student);
        var submission = new TextSubmission();
        submission.setParticipation(participation);
        // both correction rounds of the same student
        var first = result(1L);
        first.setSubmission(submission);
        var second = result(2L);
        second.setSubmission(submission);
        var example = new ExampleParticipation();
        example.setId(43L);
        var exampleSubmission = new TextSubmission();
        exampleSubmission.setParticipation(example);
        var failedExample = result(3L);
        failedExample.setSubmission(exampleSubmission);
        var failedResults = List.of(first, second, failedExample);

        assertThatThrownBy(() -> exerciseService.throwIfReEvaluationIncomplete(failedResults, exercise)).isInstanceOfSatisfying(InternalServerErrorAlertException.class,
                exception -> assertThat(exception.getBody().getProperties()).containsEntry("message", "error.reEvaluationIncomplete").containsEntry("params",
                        Map.of("count", 3, "participants", expectedParticipants)));
    }

    private static Result result(long id) {
        var result = new Result();
        result.setId(id);
        return result;
    }
}
