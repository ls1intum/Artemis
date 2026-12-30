package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Summary of a saved import of exam room files.
 *
 * @param uploadedFileName      the names of the uploaded files, separated by commas
 * @param numberOfUploadedRooms the number of rooms that were saved
 * @param numberOfUploadedSeats the number of seats of the saved rooms
 * @param uploadedRoomNames     the names of the saved rooms
 * @param numberOfReplacedRooms the number of saved rooms whose room number already existed and that therefore replace the existing room
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomUploadInformationDTO(@NotNull String uploadedFileName, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int numberOfUploadedRooms,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int numberOfUploadedSeats, @NotNull List<String> uploadedRoomNames,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int numberOfReplacedRooms) {
}
