package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Lecture and course columns used by the import, management and tutorial lists. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureListEntryDTO(Long id, String title, @Nullable String description, @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime endDate,
        boolean isTutorialLecture, Long courseId, String courseTitle, String courseShortName, @Nullable String courseSemester) {
}
