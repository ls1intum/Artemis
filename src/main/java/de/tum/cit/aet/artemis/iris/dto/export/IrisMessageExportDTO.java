package de.tum.cit.aet.artemis.iris.dto.export;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * An Iris message in a user's personal data export.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisMessageExportDTO(Long id, ZonedDateTime sentAt, String sender, String content, Boolean helpful) {
}
