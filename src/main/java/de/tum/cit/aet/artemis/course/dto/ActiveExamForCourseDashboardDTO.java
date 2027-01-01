package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/** Active exam shown above the course dashboard. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ActiveExamForCourseDashboardDTO(long id, String title, ZonedDateTime startDate, ZonedDateTime endDate, ExamMode examMode, @Nullable Integer examMaxPoints,
        ActiveExamCourseReferenceDTO course) {

    /** Course identity used by the active-exam navigation link. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ActiveExamCourseReferenceDTO(long id, String title) {
    }
}
