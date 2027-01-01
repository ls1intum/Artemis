package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;

/**
 * The latest submission of a participation, as the participation management needs it.
 *
 * @param participationId  the participation the submission belongs to
 * @param id               the submission with the highest id
 * @param buildFailed      whether the build failed, only meaningful for programming exercises
 * @param latestResultType the type of the newest result of the submission, without the result of a running build
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LatestSubmissionRowDTO(long participationId, long id, @Nullable Boolean buildFailed, @Nullable AssessmentType latestResultType) {
}
