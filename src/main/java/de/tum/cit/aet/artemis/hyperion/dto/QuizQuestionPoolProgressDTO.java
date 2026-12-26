package de.tum.cit.aet.artemis.hyperion.dto;

import java.time.ZonedDateTime;

import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO describing how far a course's quiz question pool build has come.
 *
 * @param running               whether a build of the course is running anywhere in the cluster
 * @param total                 intended questions in the pool: every item except those given up
 * @param toGenerate            items still to generate, including those claimed for generation
 * @param toJudge               generated items awaiting the filter, including those claimed for filtering
 * @param judged                items generated and judged
 * @param accepted              judged items the filter accepted
 * @param rejected              judged items the filter rejected
 * @param failed                items whose generation or filtering failed permanently
 * @param toRetry               planned items that are not accepted, which the next build works on: generates, judges, or retries after a
 *                                  failure or a rejection; the accepted items and these add up to {@code total}
 * @param givenUp               items given up after their second build without a usable question; they keep their places but are not planned
 * @param lastBuild             the most recent build, or {@code null} before the first
 * @param modelConfigured       whether the pool has a usable model configuration; builds are refused without one
 * @param overnightCoursesAhead how many courses wait before this one in the running overnight run, or {@code null} when it does not wait in one
 * @param nextOvernightBuild    when the next overnight run starts, or {@code null} when the schedule is disabled
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "Progress of a course's quiz question pool build")
public record QuizQuestionPoolProgressDTO(@Schema(description = "Whether a build of the course is running anywhere in the cluster") boolean running,
        @Schema(description = "Intended questions in the pool") int total, @Schema(description = "Items still to generate") int toGenerate,
        @Schema(description = "Generated items awaiting the filter") int toJudge, @Schema(description = "Items generated and judged") int judged,
        @Schema(description = "Judged items the filter accepted") int accepted, @Schema(description = "Judged items the filter rejected") int rejected,
        @Schema(description = "Items whose generation or filtering failed permanently") int failed,
        @Schema(description = "Planned items that are not accepted, which the next build works on; with the accepted items they add up to the total") int toRetry,
        @Schema(description = "Items given up after their second build without a usable question; they keep their places but are not planned") int givenUp,
        @Valid @Schema(description = "The most recent build, absent before the first") @Nullable QuizQuestionPoolBuildDTO lastBuild,
        @Schema(description = "Whether the pool has a usable model configuration; builds are refused without one") boolean modelConfigured,
        @Schema(description = "How many courses wait before this one in the running overnight run; absent when the course does not wait in one") @Nullable Integer overnightCoursesAhead,
        @Schema(description = "When the next overnight run starts, as the schedule configures it; absent when the schedule is disabled") @Nullable ZonedDateTime nextOvernightBuild) {
}
