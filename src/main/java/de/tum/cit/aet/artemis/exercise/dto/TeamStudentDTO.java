package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;

/** One member of one of several teams, with the registration number, which only course staff may see. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TeamStudentDTO(long teamId, TeamMemberDTO student) {

    /** Maps a row of the query for the members of the teams of an exercise. */
    public TeamStudentDTO(long teamId, Long id, String login, String firstName, String lastName, String email, String registrationNumber) {
        this(teamId, new TeamMemberDTO(id, login, User.displayName(firstName, lastName, login), firstName, lastName, email, registrationNumber));
    }
}
