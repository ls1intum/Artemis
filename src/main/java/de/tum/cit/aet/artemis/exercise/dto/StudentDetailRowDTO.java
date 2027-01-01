package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A participation of a student with one of its submissions, as the participation details report it. A participation has one row per submission, or a single row without one.
 *
 * @param row          the participation
 * @param viewer       the student whose participations are selected
 * @param team         the team of the participation, null for an individual participation
 * @param teamOwner    the owner of the team, if there is one
 * @param submissionId the id of the submission, null if the participation has none
 * @param submission   the submission, null if the participation has none
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentDetailRowDTO(ExerciseParticipationRowDTO row, ParticipantUserDTO viewer, @Nullable ParticipantTeamRowDTO team, @Nullable ParticipantUserDTO teamOwner,
        @Nullable Long submissionId, @Nullable SubmissionDetailRowDTO submission) {

    /** The queries create the joined parts even if they do not exist. */
    public StudentDetailRowDTO {
        team = row.participation().teamId() == null ? null : team;
        teamOwner = team == null || team.ownerId() == null ? null : teamOwner;
        submission = submissionId == null ? null : submission;
    }
}
