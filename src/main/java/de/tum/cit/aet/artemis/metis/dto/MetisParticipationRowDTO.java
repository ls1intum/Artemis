package de.tum.cit.aet.artemis.metis.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.metis.domain.MetisCheckStatus;

/**
 * One comprehension check of an exercise together with its participation, the individual due date of that participation (null without one) and the
 * student's login and name, read in one statement for all students. A projection of {@code MetisCheckRepository.findDashboardRows}; no endpoint returns it, the
 * dashboard, the review page and the export map it to {@link MetisCheckDTO}.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MetisParticipationRowDTO(long participationId, long studentId, String studentLogin, @Nullable String firstName, @Nullable String lastName, long checkId,
        MetisCheckStatus status, @Nullable String commitHash, @Nullable String llmModel, @Nullable String promptVersion, @Nullable String failureReason,
        @Nullable ZonedDateTime generatedAt, @Nullable ZonedDateTime startedAt, @Nullable ZonedDateTime completedAt, @Nullable ZonedDateTime individualDueDate) {
}
