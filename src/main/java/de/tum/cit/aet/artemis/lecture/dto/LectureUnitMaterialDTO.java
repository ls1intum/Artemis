package de.tum.cit.aet.artemis.lecture.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;

/** Material availability in lecture order, without the unit content or transcript. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitMaterialDTO(long id, @Nullable String name, @Nullable String lectureTitle, boolean hasText, boolean hasDescription, boolean hasTranscript,
        @Nullable AttachmentType attachmentType, @Nullable String filename) {
}
