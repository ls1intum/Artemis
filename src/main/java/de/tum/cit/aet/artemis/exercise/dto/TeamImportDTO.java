package de.tum.cit.aet.artemis.exercise.dto;

import java.util.HashSet;
import java.util.Set;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for importing teams from a list.
 * Students are identified by login or registration number (not database IDs).
 *
 * @param name      the name of the team
 * @param shortName the short name of the team
 * @param image     the image URL of the team
 * @param students  the set of student identifiers (login or registration number)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TeamImportDTO(@Nullable @Schema(maxLength = 255) String name, @NotNull @Schema(maxLength = 255) String shortName, @Nullable @Schema(maxLength = 255) String image,
        @Nullable Set<StudentIdentifierDTO> students) {

    /**
     * Returns the students, defaulting to an empty set if null.
     */
    public Set<StudentIdentifierDTO> studentsOrEmpty() {
        return students != null ? students : new HashSet<>();
    }

    /**
     * DTO for identifying a student by login or registration number.
     *
     * @param login                     the login of the student, converted to the form in which logins are stored
     * @param visibleRegistrationNumber the registration number of the student
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StudentIdentifierDTO(@Nullable String login, @Nullable String visibleRegistrationNumber) {

        public StudentIdentifierDTO {
            login = User.canonicalLogin(login);
        }
    }

    /**
     * Converts this DTO to a Team entity.
     *
     * @param students the users that belong to the student identifiers
     * @return a new Team entity
     */
    public Team toTeam(Set<User> students) {
        Team team = new Team();
        team.setName(name);
        team.setShortName(shortName);
        team.setImage(image);
        team.setStudents(students);
        return team;
    }
}
