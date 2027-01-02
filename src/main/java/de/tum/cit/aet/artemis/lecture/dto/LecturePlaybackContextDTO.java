package de.tum.cit.aet.artemis.lecture.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The course of the requested lecture and its next regular, dated lecture, if any. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LecturePlaybackContextDTO(long courseId, boolean onlineCourse, @Nullable Long nextLectureId, @Nullable String nextTitle) {
}
