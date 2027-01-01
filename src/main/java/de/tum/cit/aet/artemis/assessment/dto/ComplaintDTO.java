package de.tum.cit.aet.artemis.assessment.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.hibernate.Hibernate;
import org.jspecify.annotations.NonNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.core.dto.UserPublicInfoDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationWithExerciseDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithParticipationDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for transferring complaint data to the client.
 *
 * <p>
 * This DTO represents a reduced view of the {@link Complaint} entity and is intended
 * to be used for serialization over the API.
 * </p>
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ComplaintDTO(Long id, String complaintText, ZonedDateTime submittedTime, ComplaintType complaintType, Boolean complaintIsAccepted,
        ComplaintResponseDTO complaintResponse, ResultSimpleDTO result, ParticipantDTO participant, String assessorKey, String assessorLabel) {

    /**
     * DTO containing the minimal information of the participant needed in the complaint.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ParticipantDTO(Long id, String name, String login, Boolean isStudent) {
    }

    /**
     * DTO containing the minimal information of {@link Result} needed in complaint.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ResultSimpleDTO(Long id, ZonedDateTime completionDate, Double score, Boolean rated, Boolean successful, AssessmentType assessmentType,
            SubmissionWithParticipationDTO submission, UserPublicInfoDTO assessor, List<FeedbackDTO> feedbacks, String exerciseTitle) {

        /**
         * DTO containing the {@link Feedback} information needed in the result. Named apart from {@link de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO} in the
         * OpenAPI specification, which would otherwise describe this record with the other one's fields.
         */
        @Schema(name = "ComplaintFeedbackDTO")
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        public record FeedbackDTO(Long id, String text, String detailText, Boolean hasLongFeedbackText, String reference, Double credits, Boolean positive, FeedbackType type,
                Visibility visibility, GradingInstructionDTO gradingInstruction) {

            /**
             * Creates a {@link FeedbackDTO} from a {@link Feedback} entity.
             *
             * @param feedback the feedback entity to convert
             * @return the corresponding DTO
             */
            public static FeedbackDTO of(@NonNull Feedback feedback) {
                GradingInstructionDTO gradingInstructionDTO = null;
                if (feedback.getGradingInstruction() != null && Hibernate.isInitialized(feedback.getGradingInstruction())) {
                    gradingInstructionDTO = GradingInstructionDTO.of(feedback.getGradingInstruction());
                }
                return new FeedbackDTO(feedback.getId(), feedback.getText(), feedback.getDetailText(), feedback.getHasLongFeedbackText(), feedback.getReference(),
                        feedback.getCredits(), feedback.isPositive(), feedback.getType(), feedback.getVisibility(), gradingInstructionDTO);
            }
        }

        /**
         * Creates a {@link ResultSimpleDTO} from a {@link Result} entity.
         *
         * @param result the result entity to convert
         * @return the corresponding DTO
         */
        public static ResultSimpleDTO of(@NonNull Result result) {
            UserPublicInfoDTO assessor = null;
            if (result.getAssessor() != null && Hibernate.isInitialized(result.getAssessor())) {
                assessor = new UserPublicInfoDTO(result.getAssessor());
            }
            List<FeedbackDTO> feedbackDTOs = null;
            if (result.getFeedbacks() != null && Hibernate.isInitialized(result.getFeedbacks())) {
                feedbackDTOs = result.getFeedbacks().stream().filter(Objects::nonNull).map(FeedbackDTO::of).toList();
            }
            String exerciseTitle = null;
            if (result.getSubmission() != null && Hibernate.isInitialized(result.getSubmission()) && result.getSubmission().getParticipation() != null
                    && Hibernate.isInitialized(result.getSubmission().getParticipation()) && result.getSubmission().getParticipation().getExercise() != null
                    && Hibernate.isInitialized(result.getSubmission().getParticipation().getExercise())) {

                exerciseTitle = result.getSubmission().getParticipation().getExercise().getTitle();
            }
            // successful is what the client turns into the icon and the result string of an Athena result; it is not
            // recoverable from the listed submission, which has its Athena results stripped
            return new ResultSimpleDTO(result.getId(), result.getCompletionDate(), result.getScore(), result.isRated(), result.isSuccessful(), result.getAssessmentType(),
                    result.getSubmission() != null ? SubmissionWithParticipationDTO.of(result.getSubmission()) : null, assessor, feedbackDTOs, exerciseTitle);
        }

        /**
         * Returns a copy of this result DTO without the assessor public-info payload.
         * Used when tutors may see colleague assessments but not their full identity fields.
         *
         * @return a copy with {@code assessor} set to {@code null}
         */
        public ResultSimpleDTO withoutAssessor() {
            return new ResultSimpleDTO(id, completionDate, score, rated, successful, assessmentType, submission, null, feedbacks, exerciseTitle);
        }
    }

    /**
     * Creates a {@link ComplaintDTO} from a {@link Complaint} entity.
     *
     * <p>
     * Always copies a privacy-safe {@code assessorKey}/{@code assessorLabel} from the result assessor when present,
     * so tutor overview responses can still group and filter by colleague after redacting {@link ResultSimpleDTO#assessor()}.
     * The label uses first/last name only (no login fallback).
     * </p>
     *
     * @param complaint the complaint entity to convert
     * @return the corresponding DTO
     * @throws NullPointerException if required fields are missing
     */
    public static ComplaintDTO of(@NonNull Complaint complaint) {

        ResultSimpleDTO resultDTO = ResultSimpleDTO.of(complaint.getResult());
        ComplaintResponseDTO complaintResponseDTO = complaint.getComplaintResponse() != null ? ComplaintResponseDTO.of(complaint.getComplaintResponse()) : null;

        ParticipantDTO participantDTO = null;
        if (complaint.getParticipant() != null) {
            boolean isStudent = complaint.getParticipant() instanceof User;
            participantDTO = new ParticipantDTO(complaint.getParticipant().getId(), complaint.getParticipant().getName(), complaint.getParticipant().getParticipantIdentifier(),
                    isStudent);
        }

        String assessorKey = null;
        String assessorLabel = null;
        User assessor = complaint.getResult().getAssessor();
        if (assessor != null && Hibernate.isInitialized(assessor)) {
            assessorKey = String.valueOf(assessor.getId());
            // First/last name only — no login fallback, so the All overview cannot leak colleague logins.
            assessorLabel = User.displayName(assessor.getFirstName(), assessor.getLastName(), null);
        }

        return new ComplaintDTO(complaint.getId(), complaint.getComplaintText(), complaint.getSubmittedTime(), complaint.getComplaintType(), complaint.isAccepted(),
                complaintResponseDTO, resultDTO, participantDTO, assessorKey, assessorLabel);
    }

    /**
     * Returns a copy of this complaint DTO with the result assessor public-info cleared, while keeping
     * {@link #assessorKey()} and {@link #assessorLabel()} for filtering and display.
     *
     * @return a copy without {@code result.assessor}
     */
    public ComplaintDTO withoutResultAssessor() {
        return new ComplaintDTO(id, complaintText, submittedTime, complaintType, complaintIsAccepted, complaintResponse, result != null ? result.withoutAssessor() : null,
                participant, assessorKey, assessorLabel);
    }

    /**
     * Returns a copy without the student or team who complained.
     *
     * @return a copy without {@code participant}
     */
    public ComplaintDTO withoutParticipant() {
        return new ComplaintDTO(id, complaintText, submittedTime, complaintType, complaintIsAccepted, complaintResponse, result, null, assessorKey, assessorLabel);
    }

    /**
     * Returns a copy that shows neither who assessed the result nor who answered the complaint.
     *
     * @return a copy without the assessor and the reviewer
     */
    public ComplaintDTO withoutStaff() {
        var response = complaintResponse == null ? null
                : new ComplaintResponseDTO(complaintResponse.id(), complaintResponse.responseText(), complaintResponse.submittedTime(), complaintResponse.isCurrentlyLocked(),
                        complaintResponse.lockEndDate(), complaintResponse.complaintIsAccepted(), complaintResponse.complaintId(), null);
        return new ComplaintDTO(id, complaintText, submittedTime, complaintType, complaintIsAccepted, response, result.withoutAssessor(), participant, null, null);
    }

    /**
     * Returns a copy whose participation does not tell the exercise.
     *
     * @return a copy without the exercise
     */
    public ComplaintDTO withoutExercise() {
        var submission = result.submission();
        var participation = submission.participation() == null ? null : new ParticipationWithExerciseDTO(submission.participation().id(), null);
        return withSubmission(new SubmissionWithParticipationDTO(submission.id(), participation));
    }

    /**
     * Returns a copy whose submission tells neither the participation nor the exercise.
     *
     * @return a copy without the participation
     */
    public ComplaintDTO withoutParticipation() {
        return withSubmission(new SubmissionWithParticipationDTO(result.submission().id(), null));
    }

    /** The title of the exercise is only known together with the exercise. */
    private ComplaintDTO withSubmission(SubmissionWithParticipationDTO submission) {
        var reducedResult = new ResultSimpleDTO(result.id(), result.completionDate(), result.score(), result.rated(), result.successful(), result.assessmentType(), submission,
                result.assessor(), result.feedbacks(), null);
        return new ComplaintDTO(id, complaintText, submittedTime, complaintType, complaintIsAccepted, complaintResponse, reducedResult, participant, assessorKey, assessorLabel);
    }
}
