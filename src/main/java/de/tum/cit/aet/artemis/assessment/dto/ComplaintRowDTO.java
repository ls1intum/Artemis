package de.tum.cit.aet.artemis.assessment.dto;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.dto.ComplaintDTO.ParticipantDTO;
import de.tum.cit.aet.artemis.assessment.dto.ComplaintDTO.ResultSimpleDTO;
import de.tum.cit.aet.artemis.core.dto.UserPublicInfoDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationWithExerciseDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithParticipationDTO;

/**
 * A complaint with the values of its result, its response and its participant that the complaint endpoints return. Values of missing associations are null.
 * The access rules of the endpoints decide which of them reach the client, see {@link ComplaintDTO}.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ComplaintRowDTO(long id, @Nullable String complaintText, @Nullable ZonedDateTime submittedTime, ComplaintType complaintType, @Nullable Boolean accepted,
        long resultId, @Nullable ZonedDateTime completionDate, @Nullable Double score, @Nullable Boolean rated, @Nullable Boolean successful,
        @Nullable AssessmentType assessmentType, long submissionId, long participationId, ExerciseDTO exercise, @Nullable String exerciseTitle, @Nullable Long assessorId,
        @Nullable String assessorLogin, @Nullable String assessorFirstName, @Nullable String assessorLastName, @Nullable String assessorImageUrl, @Nullable Long responseId,
        @Nullable String responseText, @Nullable ZonedDateTime responseSubmittedTime, @Nullable Instant responseCreatedDate, @Nullable Long reviewerId,
        @Nullable String reviewerLogin, @Nullable String reviewerFirstName, @Nullable String reviewerLastName, @Nullable String reviewerImageUrl, @Nullable Long studentId,
        @Nullable String studentLogin, @Nullable String studentFirstName, @Nullable String studentLastName, @Nullable Long teamId, @Nullable String teamName,
        @Nullable String teamShortName) {

    /**
     * @return whether the student who complained also assessed the result, as in an exam test run
     */
    public boolean isAssessedByStudent() {
        return studentId != null && Objects.equals(studentId, assessorId);
    }

    /**
     * Builds the complaint with all values, like {@link ComplaintDTO#of} does for an entity. The caller removes what the requesting user may not see.
     *
     * @return the complaint
     */
    public ComplaintDTO toComplaint() {
        var assessor = assessorId == null ? null : new UserPublicInfoDTO(assessorId, assessorLogin, assessorFirstName, assessorLastName, assessorImageUrl);
        var result = new ResultSimpleDTO(resultId, completionDate, score, Boolean.TRUE.equals(rated), successful, assessmentType,
                new SubmissionWithParticipationDTO(submissionId, new ParticipationWithExerciseDTO(participationId, exercise)), assessor, null, exerciseTitle);
        // First and last name only, without the login as a fallback, so that the overview cannot leak the logins of colleagues.
        String assessorLabel = assessorId == null ? null : User.displayName(assessorFirstName, assessorLastName, null);
        return new ComplaintDTO(id, complaintText, submittedTime, complaintType, accepted, toResponse(), result, toParticipant(),
                assessorId == null ? null : String.valueOf(assessorId), assessorLabel);
    }

    private @Nullable ComplaintResponseDTO toResponse() {
        if (responseId == null) {
            return null;
        }
        var reviewer = reviewerId == null ? null : new UserPublicInfoDTO(reviewerId, reviewerLogin, reviewerFirstName, reviewerLastName, reviewerImageUrl);
        return new ComplaintResponseDTO(responseId, responseText, responseSubmittedTime, ComplaintResponse.isCurrentlyLocked(responseCreatedDate),
                ComplaintResponse.lockEndDate(responseCreatedDate), accepted, id, reviewer);
    }

    private @Nullable ParticipantDTO toParticipant() {
        if (studentId != null) {
            return new ParticipantDTO(studentId, User.displayName(studentFirstName, studentLastName, studentLogin), studentLogin, true);
        }
        return teamId == null ? null : new ParticipantDTO(teamId, teamName, teamShortName, false);
    }
}
