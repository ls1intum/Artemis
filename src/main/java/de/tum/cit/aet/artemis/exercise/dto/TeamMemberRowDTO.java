package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A member of a team.
 *
 * @param teamId    the team
 * @param userId    the id of the member
 * @param login     the login of the member
 * @param firstName the first name of the member
 * @param lastName  the last name of the member
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TeamMemberRowDTO(long teamId, long userId, String login, @Nullable String firstName, @Nullable String lastName) {
}
