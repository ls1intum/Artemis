package de.tum.cit.aet.artemis.exam.domain.supervision;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Exam rooms that share toilets, so their signs always show the same state.
 *
 * @param roomIds          the ids of the rooms, in ascending order
 * @param status           the state all signs of the group show
 * @param lockHolderRoomId the room that set the toilets to occupied and is the only one that may free them, set only while occupied
 */
public record ToiletSignGroup(List<Long> roomIds, ToiletSignStatus status, @Nullable Long lockHolderRoomId) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
