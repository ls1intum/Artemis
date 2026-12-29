package de.tum.cit.aet.artemis.hyperion.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO carrying one page of the questions of a course's quiz question pool: those the filter accepted, in use or excluded.
 *
 * @param items        the questions of the requested page, in pool order; absent when the page is empty
 * @param totalCount   how many questions match the request across all pages
 * @param competencies every competency that questions of the pool assess, for filtering; absent when the pool is empty
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "One page of a course's quiz question pool")
public record QuizQuestionPoolPageDTO(@Nullable @Schema(description = "The questions of the requested page, absent when the page is empty") List<QuizQuestionPoolItemDTO> items,
        @Schema(description = "How many questions match the request across all pages", requiredMode = Schema.RequiredMode.REQUIRED) long totalCount,
        @Nullable @Schema(description = "Every competency that questions of the pool assess, absent when the pool is empty") List<QuizQuestionPoolCompetencyDTO> competencies) {
}
