package de.tum.cit.aet.artemis.course.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One course and quiz reference for the existing-question selector. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseQuizRowDTO(long courseId, String courseTitle, long exerciseId, String exerciseTitle, @Nullable String shortName) {
}
