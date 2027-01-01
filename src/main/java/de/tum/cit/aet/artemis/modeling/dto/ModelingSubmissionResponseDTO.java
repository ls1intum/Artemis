package de.tum.cit.aet.artemis.modeling.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithResultsRowDTO;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Read DTO for a {@link ModelingSubmission} returned to the client.
 * <p>
 * The submission stays at the top level of the response (the modeling client reads {@code submission.model},
 * {@code submission.results} and {@code submission.participation} directly and rebuilds
 * {@code participation.submissions = [submission]} itself). Lazy associations (results, participation) are guarded with
 * {@link Hibernate#isInitialized} so uninitialized proxies map to {@code null} rather than triggering a lazy load. The
 * caller is expected to have masked/filtered the entity (result filtering, {@code hideDetails},
 * {@code filterSensitiveInformation}, anonymization) before invoking the factory.
 *
 * @param id                     the submission id
 * @param submissionExerciseType the submission exercise type marker ({@code "modeling"})
 * @param model                  the UML model JSON
 * @param explanationText        the explanation text
 * @param submitted              whether the submission was submitted
 * @param submissionDate         the submission date (nulled for the anonymized student branch)
 * @param type                   the submission type (MANUAL, ...)
 * @param participation          the owning participation (nulled for the anonymized student branch)
 * @param results                the (already filtered, ordered) results
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ModelingSubmissionResponseDTO(Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String submissionExerciseType, String model, String explanationText,
        Boolean submitted, ZonedDateTime submissionDate, SubmissionType type, ModelingParticipationDTO participation, List<ResultDTO> results) implements Serializable {

    /**
     * Converts a {@link ModelingSubmission} into a {@link ModelingSubmissionResponseDTO} without the participation owner.
     *
     * @param submission the submission to convert (may be {@code null})
     * @return the converted DTO, or {@code null} if the submission is {@code null}
     */
    public static ModelingSubmissionResponseDTO of(ModelingSubmission submission) {
        return of(submission, false);
    }

    /**
     * Converts a {@link ModelingSubmission} into a {@link ModelingSubmissionResponseDTO}.
     *
     * @param submission     the submission to convert (may be {@code null})
     * @param includeStudent whether the participation owner (student/team) should be included
     * @return the converted DTO, or {@code null} if the submission is {@code null}
     */
    /**
     * Converts a submission whose participation was resolved as a projection rather than loaded.
     * <p>
     * The submit path never reads the participation back off the submission - there it is only a foreign key - so the
     * participation it reports is mapped by the caller and passed in.
     *
     * @param submission    the saved submission
     * @param participation the participation the response should report
     * @return the converted DTO
     */
    public static ModelingSubmissionResponseDTO of(ModelingSubmission submission, ModelingParticipationDTO participation) {
        ModelingSubmissionResponseDTO mapped = of(submission, false);
        return new ModelingSubmissionResponseDTO(mapped.id(), mapped.submissionExerciseType(), mapped.model(), mapped.explanationText(), mapped.submitted(),
                mapped.submissionDate(), mapped.type(), participation, mapped.results());
    }

    /**
     * Converts a {@link ModelingSubmission} into a {@link ModelingSubmissionResponseDTO}.
     *
     * @param submission     the submission to convert (may be {@code null})
     * @param includeStudent whether the participation owner should be included
     * @return the converted DTO, or {@code null} if the submission is {@code null}
     */
    public static ModelingSubmissionResponseDTO of(ModelingSubmission submission, boolean includeStudent) {
        return of(submission, includeStudent, null);
    }

    /**
     * Converts a {@link ModelingSubmission} for the assessment editor, which offers feedback suggestions depending on the Athena settings of the course.
     *
     * @param submission     the submission to convert (may be {@code null})
     * @param includeStudent whether the participation owner should be included
     * @param athenaConfig   the Athena settings of the course the exercise belongs to, or {@code null} if the response does not report them
     * @return the converted DTO, or {@code null} if the submission is {@code null}
     */
    public static ModelingSubmissionResponseDTO of(ModelingSubmission submission, boolean includeStudent, @Nullable CourseAthenaConfigDTO athenaConfig) {
        if (submission == null) {
            return null;
        }

        List<ResultDTO> results = null;
        if (submission.getResults() != null && Hibernate.isInitialized(submission.getResults())) {
            // No null slots: the results used to be an ordered list padded with nulls so that the client could read
            // results[correctionRound], and the round now lives on the result itself, so the client matches on it.
            results = submission.getResults().stream().filter(Objects::nonNull).map(ResultDTO::of).toList();
        }

        ModelingParticipationDTO participation = null;
        if (Hibernate.isInitialized(submission.getParticipation()) && submission.getParticipation() instanceof StudentParticipation studentParticipation) {
            participation = ModelingParticipationDTO.of(studentParticipation, includeStudent, athenaConfig);
        }

        return new ModelingSubmissionResponseDTO(submission.getId(), submission.getSubmissionExerciseType(), submission.getModel(), submission.getExplanationText(),
                submission.isSubmitted(), submission.getSubmissionDate(), submission.getType(), participation, results);
    }

    /**
     * Maps a submission of a submission list. The list does not report the exercise.
     *
     * @param row                the submission with its participation and results
     * @param includeParticipant whether the student or team should be included
     * @param assessedByMe       whether the list shows only the assessments of the requesting user
     * @return the submission as the list reports it
     */
    public static ModelingSubmissionResponseDTO ofForList(SubmissionWithResultsRowDTO row, boolean includeParticipant, boolean assessedByMe) {
        SubmissionRowDTO submission = row.submission();
        ParticipationRowDTO participation = row.participation();
        var participationDTO = new ModelingParticipationDTO(participation.id(), participation.type(), participation.testRun(), participation.initializationState(),
                participation.initializationDate(), participation.individualDueDate(), includeParticipant ? participation.student() : null,
                includeParticipant ? participation.team() : null, null);
        return new ModelingSubmissionResponseDTO(submission.id(), submission.exerciseType().getValue(), submission.model(), submission.explanationText(), submission.submitted(),
                submission.submissionDate(), submission.type(), participationDTO, ResultDTO.of(row, assessedByMe));
    }

    /**
     * Maps a submission of the modeling editor.
     *
     * @param submission     the submission with the results the viewer may see, or {@code null} if there is none yet
     * @param context        the participation with its exercise as the viewer may see it
     * @param includeStudent whether the participation owner should be included
     * @return the submission with its participation
     */
    public static ModelingSubmissionResponseDTO ofForEditor(@Nullable SubmissionWithFeedbackDTO submission, ParticipationContextDTO context, boolean includeStudent) {
        var participation = ModelingParticipationDTO.of(context, includeStudent);
        if (submission == null) {
            return new ModelingSubmissionResponseDTO(null, ExerciseType.MODELING.getValue(), null, null, false, null, null, participation, null);
        }
        SubmissionRowDTO row = submission.submission();
        return new ModelingSubmissionResponseDTO(row.id(), row.exerciseType().getValue(), row.model(), row.explanationText(), row.submitted(), row.submissionDate(), row.type(),
                participation, submission.toResultDTOs(context.toParticipationDTO()));
    }
}
