package de.tum.cit.aet.artemis.atlas.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitForCompetencyDTO(Long id, @Nullable LectureReferenceDTO lecture, String name, @Nullable ZonedDateTime releaseDate, Boolean completed,
        Boolean visibleToStudents, String type, @Nullable String description, @Nullable String source, @Nullable String content, @Nullable AttachmentForCompetencyDTO attachment,
        @Nullable String videoSource) {
}
