package de.tum.cit.aet.artemis.core.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Administrator-provided defaults for the text fields of a new exam.
 *
 * @param startText             the exam start text
 * @param endText               the exam end text
 * @param confirmationStartText the exam start confirmation text
 * @param confirmationEndText   the exam end confirmation text
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamTextTemplatesDTO(@Nullable String startText, @Nullable String endText, @Nullable String confirmationStartText, @Nullable String confirmationEndText) {
}
