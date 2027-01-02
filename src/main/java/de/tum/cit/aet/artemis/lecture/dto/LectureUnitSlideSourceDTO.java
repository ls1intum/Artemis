package de.tum.cit.aet.artemis.lecture.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;

/** Source lecture and attachment metadata for a reference to a slide. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitSlideSourceDTO(long id, @Nullable String name, Long lectureId, @Nullable String lectureTitle, @Nullable AttachmentType attachmentType,
        @Nullable String filename, @Nullable Integer version) {
}
