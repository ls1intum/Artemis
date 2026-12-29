package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The result of checking exam room files without saving them. The import saves the rooms only if there are no errors.
 * <p>
 * Empty collections are left out of the JSON, so the specification marks them as optional.
 *
 * @param rooms  the rooms that were read successfully
 * @param errors the reasons why files do not follow the exam room format; empty if all files are valid
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomImportPreviewDTO(List<ExamRoomImportPreviewRoomDTO> rooms, List<ExamRoomFileErrorDTO> errors) {
}
