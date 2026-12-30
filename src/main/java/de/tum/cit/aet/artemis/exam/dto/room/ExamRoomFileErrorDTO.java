package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.Map;

import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A reason why a room file does not follow the exam room format.
 * <p>
 * Empty collections are left out of the JSON, so the specification marks them as optional.
 *
 * @param fileName the name of the file, for a file inside a ZIP file prefixed by the name of the ZIP file
 * @param errorKey the key of the message under {@code error.} in the client translations, e.g. {@code room.malformedSeat}
 * @param params   the values the message refers to, e.g. the room number
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomFileErrorDTO(@NotBlank String fileName, @NotBlank String errorKey, Map<String, String> params) {
}
