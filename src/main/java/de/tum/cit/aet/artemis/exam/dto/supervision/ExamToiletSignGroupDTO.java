package de.tum.cit.aet.artemis.exam.dto.supervision;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.supervision.ToiletSignGroup;
import de.tum.cit.aet.artemis.exam.domain.supervision.ToiletSignStatus;

/**
 * Exam rooms whose toilet signs show the same state.
 *
 * @param roomIds          the ids of the rooms, in ascending order
 * @param status           the state the signs show
 * @param lockHolderRoomId the room that set the toilets to occupied, set only while occupied
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamToiletSignGroupDTO(@NotEmpty List<Long> roomIds, @NotNull ToiletSignStatus status, @Nullable Long lockHolderRoomId) {

    public static ExamToiletSignGroupDTO from(ToiletSignGroup group) {
        return new ExamToiletSignGroupDTO(group.roomIds(), group.status(), group.lockHolderRoomId());
    }
}
