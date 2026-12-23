package de.tum.cit.aet.artemis.lecture.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Lecture and unit labels and identifiers for a citation. No lecture content is needed. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitCitationDTO(long unitId, @Nullable String lectureTitle, @Nullable String unitTitle, long lectureId, @Nullable Long courseId) {
}
