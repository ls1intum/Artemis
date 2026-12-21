package de.tum.cit.aet.artemis.iris.dto.export;

import java.time.ZonedDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * An Iris chat session in a user's personal data export.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisChatSessionExportDTO(Long sessionId, Long userId, ZonedDateTime creationDate, List<IrisMessageExportDTO> messages) {
}
