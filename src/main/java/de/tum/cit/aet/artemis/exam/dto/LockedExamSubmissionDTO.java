package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.dto.LockedSubmissionRowDTO;

/**
 * Minimal projection of a submission whose assessment is currently locked by a tutor, used by the exam assessment-locks
 * table ({@code assessment-locks.component}). It carries exactly what that table renders and what the cancel action needs:
 * the submission id/date and its polymorphic type discriminator, the participation id, the exercise id/type/title (for the
 * icon and the "open assessment" routing, including the exam exercise group), and the latest result's score/completion date/correction round (the client derives
 * {@code latestResult} from {@code results} via {@code reconnectSubmissions}, so the results are carried as a list).
 * <p>
 * The wire shape deliberately mirrors the subset of the entity {@link Submission} that the table reads.
 *
 * @param id                     the id of the submission
 * @param submissionDate         when the submission was submitted
 * @param submissionExerciseType the polymorphic submission-type discriminator ("programming", "text", ...) the cancel action switches on
 * @param participation          the participation (id + its exercise) the submission belongs to
 * @param results                the results of the submission; the client uses the last one as the latest (in-progress) result
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LockedExamSubmissionDTO(Long id, ZonedDateTime submissionDate, String submissionExerciseType, LockedSubmissionParticipationDTO participation,
        List<LockedSubmissionResultDTO> results) {

    /**
     * Slim participation of a locked submission: the id, the exercise, and the submission count the assessment-locks
     * table reads.
     *
     * @param id              the id of the participation (used when cancelling a text assessment)
     * @param exercise        the exercise the participation belongs to
     * @param submissionCount the number of submissions of this participation, rendered by the table's submissions column
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LockedSubmissionParticipationDTO(Long id, LockedSubmissionExerciseDTO exercise, Integer submissionCount) {
    }

    /**
     * Slim exercise of a locked submission: the id/type/title the assessment-locks table renders and routes on.
     *
     * @param id            the id of the exercise
     * @param type          the exercise type; serializes to the discriminator ("programming", "text", ...) via {@code @JsonValue},
     *                          which the client uses for the icon and the assessment route
     * @param title         the title of the exercise
     * @param exerciseGroup the exercise group, needed to resume the assessment within its exam
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LockedSubmissionExerciseDTO(Long id, ExerciseType type, String title, LockedSubmissionExerciseGroupDTO exerciseGroup) {
    }

    /**
     * Exam exercise group required by the assessment route.
     *
     * @param id the id of the exercise group
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LockedSubmissionExerciseGroupDTO(Long id) {
    }

    /**
     * Slim result of a locked submission: the score and completion date the table reads, and the correction round to resume.
     *
     * @param id              the id of the result
     * @param score           the achieved score
     * @param completionDate  the completion date (null while the assessment is still locked/in progress)
     * @param correctionRound the correction round of this assessment
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LockedSubmissionResultDTO(Long id, Double score, ZonedDateTime completionDate, Integer correctionRound) {
    }

    /**
     * Groups the unfinished assessments by the submission they lock.
     *
     * @param rows the unfinished assessments, ordered by submission
     * @return one entry per locked submission, in the same order
     */
    public static List<LockedExamSubmissionDTO> of(List<LockedSubmissionRowDTO> rows) {
        return rows.stream().collect(Collectors.groupingBy(LockedSubmissionRowDTO::submissionId, LinkedHashMap::new, Collectors.toCollection(ArrayList::new))).values().stream()
                .map(LockedExamSubmissionDTO::ofSubmission).toList();
    }

    private static LockedExamSubmissionDTO ofSubmission(List<LockedSubmissionRowDTO> assessments) {
        LockedSubmissionRowDTO submission = assessments.getFirst();
        var exercise = new LockedSubmissionExerciseDTO(submission.exerciseId(), submission.exerciseType(), submission.exerciseTitle(),
                new LockedSubmissionExerciseGroupDTO(submission.exerciseGroupId()));
        var participation = new LockedSubmissionParticipationDTO(submission.participationId(), exercise, Math.toIntExact(submission.submissionCount()));
        List<LockedSubmissionResultDTO> results = assessments.stream()
                .map(assessment -> new LockedSubmissionResultDTO(assessment.resultId(), assessment.score(), assessment.completionDate(), assessment.correctionRound())).toList();
        return new LockedExamSubmissionDTO(submission.submissionId(), submission.submissionDate(), submission.exerciseType().getValue(), participation, results);
    }
}
