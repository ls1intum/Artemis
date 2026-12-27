package de.tum.cit.aet.artemis.lecture.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A lecture unit label with its parent for placement in the ingestion browser. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitTitleDTO(long id, @Nullable String title, long lectureId) {
}
