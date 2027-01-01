package de.tum.cit.aet.artemis.quiz.dto.submittedanswer;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswerSelection;

/**
 * The stored values of a submitted answer of any type.
 *
 * @param id            the id of the submitted answer
 * @param scoreInPoints the points this answer scored
 * @param questionId    the id of the answered question
 * @param selection     what the student submitted, null if the student submitted nothing for the question
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmittedAnswerRowDTO(long id, @Nullable Double scoreInPoints, long questionId, @Nullable SubmittedAnswerSelection selection) {
}
