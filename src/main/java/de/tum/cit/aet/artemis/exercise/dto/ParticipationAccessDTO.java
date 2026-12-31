package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.ParticipationInterface;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;

/**
 * What the access and visibility checks read from a participation: who owns it and when it is due.
 *
 * @param participationId      the id of the participation
 * @param studentParticipation whether a student or a team participates, false for the template and the solution participation
 * @param practiceMode         whether the participation is used for practice or is an exam test run
 * @param individualDueDate    the due date of this participation if it differs from the one of the exercise
 * @param studentId            the id of the student, null if a team participates
 * @param studentLogin         the login of the student, null if a team participates
 * @param teamId               the id of the team, null if a single student participates
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipationAccessDTO(Long participationId, boolean studentParticipation, boolean practiceMode, @Nullable ZonedDateTime individualDueDate, @Nullable Long studentId,
        @Nullable String studentLogin, @Nullable Long teamId) {

    /**
     * Constructor for queries that read the participation of a student or a team.
     */
    public ParticipationAccessDTO(Long participationId, Boolean practiceMode, ZonedDateTime individualDueDate, Long studentId, String studentLogin, Long teamId) {
        this(participationId, true, Boolean.TRUE.equals(practiceMode), individualDueDate, studentId, studentLogin, teamId);
    }

    /**
     * @param participationId the id of the template or the solution participation of an exercise
     * @return the participation, which has no owner
     */
    public static ParticipationAccessDTO ofExerciseRepository(Long participationId) {
        return new ParticipationAccessDTO(participationId, false, false, null, null, null, null);
    }

    /**
     * @param participation a loaded participation
     * @return the same values the queries read
     */
    public static ParticipationAccessDTO of(ParticipationInterface participation) {
        if (!(participation instanceof StudentParticipation studentParticipation)) {
            return ofExerciseRepository(participation.getId());
        }
        User student = studentParticipation.getStudent().orElse(null);
        Team team = studentParticipation.getTeam().orElse(null);
        return new ParticipationAccessDTO(studentParticipation.getId(), true, studentParticipation.isTestRun(), studentParticipation.getIndividualDueDate(),
                student == null ? null : student.getId(), student == null ? null : student.getLogin(), team == null ? null : team.getId());
    }

    /**
     * @return the id of the student or the team that participates, null if nobody does
     */
    @Nullable
    public Long participantId() {
        return studentId != null ? studentId : teamId;
    }
}
