package de.tum.cit.aet.artemis.iris.domain.message;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;

/**
 * Typed JSON payload of a {@link IrisMessageSender#CTXSWAP} marker message. The field names and the
 * {@link #transition} values are a contract shared with the Iris client and the Pyris pipeline; keep them in sync.
 * <p>
 * ADDED and CHANGED markers describe the newly selected entity. A REMOVED marker has no target entity, so
 * {@link #entityMode}, {@link #entityId} and {@link #name} stay empty and are dropped from the JSON via {@link JsonInclude}.
 *
 * @param previousExerciseId the exercise being left, so the first segment of a chat can still be attributed after a switch
 * @param transition         the kind of transition
 * @param entityMode         the target entity's chat mode (for the client icon); empty for REMOVED
 * @param entityId           the target entity's id; empty for REMOVED
 * @param name               the target entity's title; empty for REMOVED or when it cannot be resolved
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisContextSwitchMarker(IrisContextSwitchTransition transition, @Nullable IrisChatMode entityMode, @Nullable Long entityId, String name,
        @Nullable Long previousExerciseId) {

    /**
     * Builds the marker for a context switch. A switch away from a programming exercise identifies the initial chat segment for study exports.
     */
    public static IrisContextSwitchMarker forSwitch(IrisChatMode previousMode, long previousEntityId, IrisChatMode newMode, long newEntityId, String newEntityName) {
        Long previousExerciseId = previousMode == IrisChatMode.PROGRAMMING_EXERCISE_CHAT ? previousEntityId : null;
        if (newMode == IrisChatMode.COURSE_CHAT) {
            return new IrisContextSwitchMarker(IrisContextSwitchTransition.REMOVED, null, null, "", previousExerciseId);
        }
        if (previousMode == IrisChatMode.COURSE_CHAT) {
            return new IrisContextSwitchMarker(IrisContextSwitchTransition.ADDED, newMode, newEntityId, newEntityName, previousExerciseId);
        }
        return new IrisContextSwitchMarker(IrisContextSwitchTransition.CHANGED, newMode, newEntityId, newEntityName, previousExerciseId);
    }
}
