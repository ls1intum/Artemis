package de.tum.cit.aet.artemis.quiz.dto.submission;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.quiz.dto.result.ResultAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerAfterEvaluationDTO;

/**
 * The stored values of a quiz submission without its submitted answers.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record EvaluatedQuizSubmissionRowDTO(long id, boolean submitted, @Nullable SubmissionType type, @Nullable ZonedDateTime submissionDate, @Nullable Double scoreInPoints) {

    /**
     * @param result           the result to show with the submission
     * @param submittedAnswers the evaluated answers of the submission
     * @return the submission as the client receives it after the evaluation
     */
    public QuizSubmissionAfterEvaluationDTO toSubmission(ResultAfterEvaluationDTO result, Set<SubmittedAnswerAfterEvaluationDTO> submittedAnswers) {
        return new QuizSubmissionAfterEvaluationDTO(id, "quiz", submitted, type, submissionDate, scoreInPoints, submittedAnswers, List.of(result));
    }
}
