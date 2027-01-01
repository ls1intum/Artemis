package de.tum.cit.aet.artemis.exercise.dto;

import java.io.Serial;
import java.io.Serializable;
import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.EntityDeletionStatus;
import de.tum.cit.aet.artemis.exercise.domain.EntityDeletionType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The progress of an asynchronous deletion of an exercise, an exam or an exercise group, sent over a websocket and kept for clients that connect later.
 * Serializable because the latest status is shared between server nodes.
 *
 * @param entityType              the kind of entity that is deleted
 * @param entityId                the id of the entity that is deleted
 * @param status                  whether the deletion is running, completed or failed
 * @param currentStep             stable key of the current step, which the client translates (for example {@code participations}); absent once the deletion ended
 * @param stepsCompleted          the number of steps that are completely done
 * @param totalSteps              the number of steps of this deletion
 * @param itemsProcessed          the items of the current step that are done, for example the exercises of an exam that are deleted
 * @param totalItems              the items of the current step
 * @param currentItemTitle        the title of the exercise that is currently deleted as part of an exam or an exercise group
 * @param weightedProgressPercent the progress between 0 and 100, weighted by the expected effort of the steps
 * @param startedAt               when the deletion started
 * @param updatedAt               when the server last reported progress, a running deletion whose update is older than a few minutes is stuck
 * @param errorMessage            why the deletion failed, a single short line
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record EntityDeletionProgressDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) EntityDeletionType entityType,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long entityId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) EntityDeletionStatus status,
        @Nullable String currentStep, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int stepsCompleted, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int totalSteps,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int itemsProcessed, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int totalItems,
        @Nullable String currentItemTitle, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double weightedProgressPercent, ZonedDateTime startedAt, ZonedDateTime updatedAt,
        @Nullable String errorMessage) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
