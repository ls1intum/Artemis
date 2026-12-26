package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Parent identifiers and the effective release date for marking a lecture unit complete. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitAccessDTO(long userId, @Nullable Long lectureId, @Nullable Long courseId, @Nullable ZonedDateTime releaseDate, boolean examExercise) {
}
