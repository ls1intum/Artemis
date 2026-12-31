package de.tum.cit.aet.artemis.text.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.hibernate.Hibernate;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithResultsRowDTO;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Read DTO for a {@link TextSubmission} returned to the client.
 * <p>
 * Lazy associations (results, blocks, participation) are guarded with {@link Hibernate#isInitialized} so uninitialized
 * proxies map to {@code null}/empty rather than triggering a lazy load. Null result entries are preserved because they
 * encode correction-round positions for assessor-filtered exam submissions.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TextSubmissionResponseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String submissionExerciseType, String text, Language language, Boolean submitted, ZonedDateTime submissionDate,
        SubmissionType type, StudentParticipationDTO participation, List<ResultDTO> results, List<TextBlockDTO> blocks) implements Serializable {

    /**
     * Converts a {@link TextSubmission} into a {@link TextSubmissionResponseDTO} without the participation's student.
     *
     * @param submission to convert
     * @return the converted DTO, or {@code null} if the submission is {@code null}
     */
    public static TextSubmissionResponseDTO of(TextSubmission submission) {
        return of(submission, false);
    }

    /**
     * Converts a {@link TextSubmission} into a {@link TextSubmissionResponseDTO}.
     *
     * @param submission     to convert
     * @param includeStudent whether the participation's student should be included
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
    public static TextSubmissionResponseDTO of(TextSubmission submission, StudentParticipationDTO participation) {
        TextSubmissionResponseDTO mapped = of(submission, false);
        return new TextSubmissionResponseDTO(mapped.id(), mapped.submissionExerciseType(), mapped.text(), mapped.language(), mapped.submitted(), mapped.submissionDate(),
                mapped.type(), participation, mapped.results(), mapped.blocks());
    }

    /**
     * Converts a {@link TextSubmission} into a {@link TextSubmissionResponseDTO}.
     *
     * @param submission     the submission to convert (may be {@code null})
     * @param includeStudent whether the participation's student should be included
     * @return the converted DTO, or {@code null} if the submission is {@code null}
     */
    public static TextSubmissionResponseDTO of(TextSubmission submission, boolean includeStudent) {
        if (submission == null) {
            return null;
        }

        List<ResultDTO> results = null;
        if (Hibernate.isInitialized(submission.getResults()) && submission.getResults() != null) {
            results = submission.getResults().stream().filter(Objects::nonNull).map(ResultDTO::of).toList();
        }

        List<TextBlockDTO> blocks = null;
        if (Hibernate.isInitialized(submission.getBlocks()) && submission.getBlocks() != null) {
            blocks = submission.getBlocks().stream().filter(java.util.Objects::nonNull).map(TextBlockDTO::of).toList();
        }

        StudentParticipationDTO participation = null;
        if (Hibernate.isInitialized(submission.getParticipation()) && submission.getParticipation() instanceof StudentParticipation studentParticipation) {
            participation = StudentParticipationDTO.of(studentParticipation, includeStudent);
        }

        return new TextSubmissionResponseDTO(submission.getId(), submission.getSubmissionExerciseType(), submission.getText(), submission.getLanguage(), submission.isSubmitted(),
                submission.getSubmissionDate(), submission.getType(), participation, results, blocks);
    }

    /**
     * Maps a submission of a submission list. The list reports neither the exercise nor the text blocks.
     *
     * @param row                the submission with its participation and results
     * @param includeParticipant whether the student or team should be included
     * @param assessedByMe       whether the list shows only the assessments of the requesting user
     * @return the submission as the list reports it
     */
    public static TextSubmissionResponseDTO ofForList(SubmissionWithResultsRowDTO row, boolean includeParticipant, boolean assessedByMe) {
        SubmissionRowDTO submission = row.submission();
        return new TextSubmissionResponseDTO(submission.id(), submission.exerciseType().getValue(), submission.text(), submission.language(), submission.submitted(),
                submission.submissionDate(), submission.type(), StudentParticipationDTO.of(row.participation(), includeParticipant), ResultDTO.of(row, assessedByMe), null);
    }

    /**
     * Maps a submission for a student who looks at a plagiarism case. It reports neither the participation nor the results or the submission date.
     *
     * @param submission the submission
     * @return the anonymous submission
     */
    public static TextSubmissionResponseDTO ofAnonymous(TextSubmissionRowDTO submission) {
        return new TextSubmissionResponseDTO(submission.id(), ExerciseType.TEXT.getValue(), submission.text(), submission.language(), submission.submitted(), null,
                submission.type(), null, null, null);
    }

    /**
     * Maps a submission with its participation and results. Each result repeats the submission and the participation without their content.
     *
     * @param submission    the submission
     * @param participation the participation as the viewer may see it, with its exercise
     * @param results       the results of the submission
     * @return the submission
     */
    public static TextSubmissionResponseDTO of(TextSubmissionRowDTO submission, StudentParticipationDTO participation, List<SubmissionResultRowDTO> results) {
        var resultParticipation = new ParticipationDTO(participation.id(), participation.testRun(), participation.type(), participation.initializationState(), null,
                participation.exercise());
        var resultSubmission = new SubmissionDTO(submission.id(), submission.submitted(), submission.type(), submission.submissionDate(), null, null, resultParticipation,
                ExerciseType.TEXT.getValue(), false, null, null);
        List<ResultDTO> resultDTOs = results
                .stream().map(result -> new ResultDTO(result.id(), result.completionDate(), result.successful(), result.score(), result.rated(), resultSubmission,
                        resultParticipation, null, result.assessmentType(), result.correctionRound(), result.hasComplaint(), result.assessor(), null, result.exerciseId()))
                .toList();
        return new TextSubmissionResponseDTO(submission.id(), ExerciseType.TEXT.getValue(), submission.text(), submission.language(), submission.submitted(),
                submission.submissionDate(), submission.type(), participation, resultDTOs, null);
    }
}
