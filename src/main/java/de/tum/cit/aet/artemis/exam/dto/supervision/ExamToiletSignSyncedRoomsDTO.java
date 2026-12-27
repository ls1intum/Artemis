package de.tum.cit.aet.artemis.exam.dto.supervision;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The rooms that share toilets with a room. No rooms take the room out of its group.
 *
 * @param roomIds    the ids of the other rooms of the group; a missing list counts as empty, because empty lists are left out of the JSON
 * @param generation the generation of the board the rooms were chosen on
 * @param revision   the revision of the board the rooms were chosen on; the change is refused if the board has changed since
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamToiletSignSyncedRoomsDTO(@Nullable List<@NotNull Long> roomIds, @NotNull Long generation, @NotNull Long revision) {

    /**
     * @return the ids of the other rooms of the group, empty if none were sent
     */
    public List<Long> roomIdsOrEmpty() {
        return roomIds != null ? roomIds : List.of();
    }
}
