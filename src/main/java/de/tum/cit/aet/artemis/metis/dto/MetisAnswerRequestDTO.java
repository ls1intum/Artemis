package de.tum.cit.aet.artemis.metis.dto;

import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.metis.domain.MetisQuestion;

/**
 * A student's answer to the open question of their comprehension check. The text may be empty or missing: when the timer of a question expires, the client sends
 * whatever the student has typed so far. An answer longer than the configured maximum is cut, not rejected, so that a student never loses it; only a text of more
 * than {@value #MAX_REQUEST_LENGTH} characters, far beyond what the client lets a student type, is refused.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MetisAnswerRequestDTO(@Nullable @Size(max = MAX_REQUEST_LENGTH) String answerText) {

    /** The longest text a request may carry, four times what is stored at most. */
    public static final int MAX_REQUEST_LENGTH = 4 * MetisQuestion.MAX_ANSWER_TEXT_LENGTH;
}
