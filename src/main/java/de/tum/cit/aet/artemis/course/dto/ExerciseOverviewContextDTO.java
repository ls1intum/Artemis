package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Viewer, access and score settings used by the Exercises tab. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseOverviewContextDTO(long studentId, String login, boolean member, boolean staff, Boolean onlineCourse, int accuracyOfScores, Integer presentationScore) {
}
