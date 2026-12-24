package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;

/**
 * One row per team member in a participation name export. The left join supplies a row without a member for an empty team.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TeamParticipationNameRowDTO(long participationId, String teamName, String teamShortName, @Nullable String firstName, @Nullable String lastName,
        @Nullable String login) {

    /** @return the member's display name, or null for an empty team */
    public @Nullable String studentName() {
        return User.displayName(firstName, lastName, login);
    }
}
