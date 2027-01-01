package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What decides which staff members may read the assessment of a submission.
 *
 * @param courseId       the id of the course of the exercise, null if the submission does not belong to an exercise in a course
 * @param teamOwnerLogin the login of the tutor who owns the team, null for an individual participation or a team without an owner
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionStaffAccessDTO(@Nullable Long courseId, @Nullable String teamOwnerLogin) {
}
