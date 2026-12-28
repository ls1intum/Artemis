package de.tum.cit.aet.artemis.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A single leaderboard candidate, even if they hold multiple course roles. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LeaderboardStaffDTO(long id, String firstName, String lastName, String login, boolean tutor) {
}
