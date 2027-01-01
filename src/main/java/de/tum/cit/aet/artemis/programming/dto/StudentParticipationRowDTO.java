package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationAccessDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamDTO;

/**
 * The stored fields of a student participation in a programming exercise that the responses show.
 *
 * @param access  the id, the owner and the individual due date
 * @param student the student, null if a team participates
 * @param team    the team without its members, null if a single student participates
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentParticipationRowDTO(ParticipationAccessDTO access, @Nullable InitializationState initializationState, @Nullable ZonedDateTime initializationDate,
        @Nullable String repositoryUri, @Nullable String branch, @Nullable String buildPlanId, @Nullable UserNameDTO student, @Nullable TeamDTO team) {

    /**
     * Constructor for queries. Either the student or the team is given.
     */
    public StudentParticipationRowDTO(ParticipationAccessDTO access, InitializationState initializationState, ZonedDateTime initializationDate, String repositoryUri, String branch,
            String buildPlanId, String firstName, String lastName, String teamName, String teamShortName) {
        this(access, initializationState, initializationDate, repositoryUri, branch, buildPlanId, UserNameDTO.of(access.studentId(), access.studentLogin(), firstName, lastName),
                access.teamId() == null ? null : new TeamDTO(access.teamId(), teamName, teamShortName, null));
    }

    /**
     * @param teamMembers the members of the team, ignored if a single student participates
     * @param exercise    the exercise to nest
     * @param submissions the submissions to nest
     * @return the participation as the responses show it
     */
    public ProgrammingExerciseStudentParticipationDTO toDto(List<UserNameDTO> teamMembers, ProgrammingExerciseResponseDTO exercise,
            List<ProgrammingSubmissionWithResultsDTO> submissions) {
        String participantName = null;
        String participantIdentifier = null;
        if (student != null) {
            participantName = student.name();
            participantIdentifier = student.login();
        }
        else if (team != null) {
            participantName = team.name();
            participantIdentifier = team.shortName();
        }
        return new ProgrammingExerciseStudentParticipationDTO(access.participationId(), ProgrammingExerciseStudentParticipationDTO.TYPE, initializationState, initializationDate,
                access.individualDueDate(), access.practiceMode(), repositoryUri, branch, buildPlanId, participantName, participantIdentifier, student,
                team == null ? null : new TeamDTO(team.id(), team.name(), team.shortName(), teamMembers), null, exercise, submissions);
    }
}
