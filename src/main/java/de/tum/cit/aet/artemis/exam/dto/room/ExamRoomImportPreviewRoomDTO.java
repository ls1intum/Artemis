package de.tum.cit.aet.artemis.exam.dto.room;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A room that an import would save.
 *
 * @param fileName             the file the room was read from
 * @param room                 the room as the overview would list it after the import
 * @param replacesExistingRoom whether a room with this room number exists already and would be replaced
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomImportPreviewRoomDTO(@NotBlank String fileName, @NotNull ExamRoomDTO room,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean replacesExistingRoom) {
}
