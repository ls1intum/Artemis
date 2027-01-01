package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseStudentParticipationDTO;

/**
 * The columns of a student participation and its participant, which is either a student or a team. The members of the team are not selected.
 *
 * @param id                  the participation id
 * @param type                the discriminator of the participation, {@code student} or {@code programming}
 * @param testRun             whether this is a test run or practice participation
 * @param initializationState the state the participation is in
 * @param initializationDate  when the participation started
 * @param individualDueDate   the individual due date, if one was set
 * @param presentationScore   the presentation score, if one was given
 * @param repositoryUri       the repository, for programming participations
 * @param branch              the branch of the repository, for programming participations
 * @param buildPlanId         the build plan, for programming participations
 * @param studentId           the id of the student, null for a team
 * @param studentLogin        the login of the student
 * @param studentFirstName    the first name of the student
 * @param studentLastName     the last name of the student
 * @param studentImageUrl     the stored profile picture of the student
 * @param teamId              the id of the team, null for a student
 * @param teamName            the name of the team
 * @param teamShortName       the short name of the team
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipationRowDTO(long id, String type, boolean testRun, @Nullable InitializationState initializationState, @Nullable ZonedDateTime initializationDate,
        @Nullable ZonedDateTime individualDueDate, @Nullable Double presentationScore, @Nullable String repositoryUri, @Nullable String branch, @Nullable String buildPlanId,
        @Nullable Long studentId, @Nullable String studentLogin, @Nullable String studentFirstName, @Nullable String studentLastName, @Nullable String studentImageUrl,
        @Nullable Long teamId, @Nullable String teamName, @Nullable String teamShortName) {

    /** Used by the queries, which select the entity class of the participation. */
    public ParticipationRowDTO(long id, Class<? extends StudentParticipation> participationClass, @Nullable Boolean testRun, @Nullable InitializationState initializationState,
            @Nullable ZonedDateTime initializationDate, @Nullable ZonedDateTime individualDueDate, @Nullable Double presentationScore, @Nullable String repositoryUri,
            @Nullable String branch, @Nullable String buildPlanId, @Nullable Long studentId, @Nullable String studentLogin, @Nullable String studentFirstName,
            @Nullable String studentLastName, @Nullable String studentImageUrl, @Nullable Long teamId, @Nullable String teamName, @Nullable String teamShortName) {
        this(id, participationClass == ProgrammingExerciseStudentParticipation.class ? ProgrammingExerciseStudentParticipationDTO.TYPE : StudentParticipation.TYPE,
                Boolean.TRUE.equals(testRun), initializationState, initializationDate, individualDueDate, presentationScore, repositoryUri, branch, buildPlanId, studentId,
                studentLogin, studentFirstName, studentLastName, studentImageUrl, teamId, teamName, teamShortName);
    }

    /**
     * @return the display name of the student or the name of the team
     */
    public @Nullable String participantName() {
        return studentId != null ? User.displayName(studentFirstName, studentLastName, studentLogin) : teamName;
    }

    /**
     * @return the login of the student or the short name of the team
     */
    public @Nullable String participantIdentifier() {
        return studentId != null ? studentLogin : teamShortName;
    }

    /**
     * @return the student as the responses report it, null for a team
     */
    public @Nullable UserNameDTO student() {
        return UserNameDTO.of(studentId, studentLogin, studentFirstName, studentLastName);
    }

    /**
     * @return the team without its members, null for a student
     */
    public @Nullable TeamDTO team() {
        return teamId == null ? null : new TeamDTO(teamId, teamName, teamShortName, null);
    }
}
