package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Only sent from server to client
 *
 * @param newestUniqueExamRooms             never {@code null} on the server side, but left out of the JSON when empty because of the
 *                                              {@code JsonInclude.Include.NON_EMPTY}, so the specification marks it as optional
 * @param numberOfOutdatedAndUnusedVersions the number of older room versions that no exam uses, which the cleanup would delete
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomOverviewDTO(Set<ExamRoomDTO> newestUniqueExamRooms, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int numberOfOutdatedAndUnusedVersions) {
}
