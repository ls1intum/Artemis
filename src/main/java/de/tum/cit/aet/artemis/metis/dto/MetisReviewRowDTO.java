package de.tum.cit.aet.artemis.metis.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One student on the review page of an exercise: the student's tutorial group, the comprehension check and its main questions in their order, without the
 * answers and their ratings. The question list is always sent, also when it is empty.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MetisReviewRowDTO(@NotNull long participationId, @NotNull String studentName, @Nullable String tutorialGroupTitle, @NotNull MetisCheckDTO check,
        @JsonInclude @NotNull List<MetisQuestionDTO> questions) {
}
