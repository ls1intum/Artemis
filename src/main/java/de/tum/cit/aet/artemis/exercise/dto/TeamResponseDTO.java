package de.tum.cit.aet.artemis.exercise.dto;

import java.io.Serializable;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;

import org.hibernate.Hibernate;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A team as the team management pages render it.
 * <p>
 * The auditing fields are part of the contract: the team detail header renders them.
 *
 * @param id               the id of the team
 * @param name             the team name
 * @param shortName        the team short name, which identifies the team across the exercises of a course; absent when an import stored an empty one
 * @param image            the team image, when one was set
 * @param createdBy        the login of the user who created the team
 * @param createdDate      when the team was created
 * @param lastModifiedBy   the login of the user who last changed the team
 * @param lastModifiedDate when the team was last changed
 * @param owner            the tutor owning the team, when one was assigned
 * @param students         the team members; absent when the team has none
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TeamResponseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String name, String shortName, String image,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String createdBy, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdDate, String lastModifiedBy,
        Instant lastModifiedDate, TeamMemberDTO owner, List<TeamMemberDTO> students) implements Serializable {

    /** Maps a row of the query for the teams of an exercise, whose members are read separately. The owner fields are {@code null} for a team without an owner. */
    public TeamResponseDTO(Long id, String name, String shortName, String image, String createdBy, Instant createdDate, String lastModifiedBy, Instant lastModifiedDate,
            Long ownerId, String ownerLogin, String ownerFirstName, String ownerLastName, String ownerEmail) {
        this(id, name, shortName, image, createdBy, createdDate, lastModifiedBy, lastModifiedDate,
                ownerId == null ? null
                        : new TeamMemberDTO(ownerId, ownerLogin, User.displayName(ownerFirstName, ownerLastName, ownerLogin), ownerFirstName, ownerLastName, ownerEmail, null),
                null);
    }

    /**
     * Adds the members to the team.
     *
     * @param students the members of the team
     * @return the team with the members
     */
    public TeamResponseDTO withStudents(List<TeamMemberDTO> students) {
        return new TeamResponseDTO(id, name, shortName, image, createdBy, createdDate, lastModifiedBy, lastModifiedDate, owner, students);
    }

    /**
     * Converts a {@link Team} into a {@link TeamResponseDTO} without the registration numbers of the members. The members
     * are only mapped when the {@code students} collection is already initialized; this never triggers a lazy load.
     *
     * @param team the team to convert
     * @return the converted DTO
     */
    public static TeamResponseDTO of(Team team) {
        return of(team, TeamMemberDTO::of);
    }

    /**
     * Converts a {@link Team} like {@link #of(Team)}, but with the registration numbers of the members, which only course staff may see.
     *
     * @param team the team to convert
     * @return the converted DTO
     */
    public static TeamResponseDTO ofWithRegistrationNumbers(Team team) {
        return of(team, TeamMemberDTO::ofWithRegistrationNumber);
    }

    private static TeamResponseDTO of(Team team, Function<User, TeamMemberDTO> toMember) {
        List<TeamMemberDTO> students = null;
        if (Hibernate.isInitialized(team.getStudents()) && team.getStudents() != null) {
            students = team.getStudents().stream().map(toMember).toList();
        }
        return new TeamResponseDTO(team.getId(), team.getName(), team.getShortName(), team.getImage(), team.getCreatedBy(), team.getCreatedDate(), team.getLastModifiedBy(),
                team.getLastModifiedDate(), TeamMemberDTO.of(team.getOwner()), students);
    }

    /**
     * Converts a list of {@link Team}s like {@link #ofWithRegistrationNumbers(Team)}.
     *
     * @param teams the teams to convert
     * @return the converted DTOs
     */
    public static List<TeamResponseDTO> ofWithRegistrationNumbers(List<Team> teams) {
        return teams.stream().map(TeamResponseDTO::ofWithRegistrationNumbers).toList();
    }
}
