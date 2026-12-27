package de.tum.cit.aet.artemis.atlas.dto.export;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.science.ScienceEventType;

/** One recorded event. Older events may have no course and consent decisions have no resource. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScienceEventExportDTO(ZonedDateTime timestamp, ScienceEventType type, @Nullable Long courseId, @Nullable Long resourceId) {
}
