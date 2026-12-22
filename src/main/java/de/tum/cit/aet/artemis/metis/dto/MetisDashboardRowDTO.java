package de.tum.cit.aet.artemis.metis.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One row of the results dashboard of an exercise: a student, the student's tutorial group, the comprehension check, the ratings of its main questions in their
 * order and the number of its follow-up questions. A row carries no text; the questions and answers are read when the row is opened. The list of ratings is
 * always sent, also when it is empty.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MetisDashboardRowDTO(@NotNull long participationId, @NotNull String studentName, @NotNull String studentLogin, @Nullable String tutorialGroupTitle,
        @NotNull MetisCheckDTO check, @JsonInclude @NotNull List<MetisRatingDTO> ratings, @NotNull int followUps) {
}
