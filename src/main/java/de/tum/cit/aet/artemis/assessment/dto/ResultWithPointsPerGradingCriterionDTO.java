package de.tum.cit.aet.artemis.assessment.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamDTO;

/**
 * One row of the exercise scores export: a result, its total points and the points per grading criterion.
 *
 * @param result             the result projected to what the CSV export reads
 * @param totalPoints        the total points of the result
 * @param pointsPerCriterion Map of {@link GradingCriterion#getId()} to the result points in that category.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ResultWithPointsPerGradingCriterionDTO(ResultForExportDTO result, Double totalPoints, Map<Long, Double> pointsPerCriterion) {

    /**
     * The result as read by the exercise scores export: the score, the participant behind the submission and the
     * feedback (for the per-test-case columns of programming exercises).
     *
     * @param id             the result id
     * @param score          the score in percent
     * @param completionDate the completion date
     * @param submission     the submission the result belongs to
     * @param feedbacks      the feedback of the result
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ResultForExportDTO(Long id, Double score, ZonedDateTime completionDate, SubmissionForExportDTO submission, List<FeedbackDTO> feedbacks) implements Serializable {

        /**
         * @param row           the result with its participation
         * @param team          the team with its members, null for a student
         * @param feedbackItems all feedback items of the result
         * @return the result as the export reports it
         */
        public static ResultForExportDTO of(ExportedResultRowDTO row, @Nullable TeamDTO team, List<FeedbackItemDTO> feedbackItems) {
            ParticipationRowDTO participation = row.participation();
            var participationDTO = new ParticipationForExportDTO(participation.id(), participation.participantName(), participation.participantIdentifier(),
                    participation.repositoryUri(), team);
            return new ResultForExportDTO(row.resultId(), row.score(), row.completionDate(), new SubmissionForExportDTO(row.submissionId(), participationDTO),
                    feedbackItems.stream().map(FeedbackDTO::of).toList());
        }
    }

    /**
     * @param id            the submission id
     * @param participation the participation the submission belongs to
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record SubmissionForExportDTO(Long id, ParticipationForExportDTO participation) implements Serializable {
    }

    /**
     * The participant columns of the export: name and identifier of the student or team, the team members and, for
     * programming exercises, the repository link.
     *
     * @param id                    the participation id
     * @param participantName       the name of the student or team
     * @param participantIdentifier the login of the student or the short name of the team
     * @param repositoryUri         the repository URI of a programming participation, null otherwise
     * @param team                  the team of a team participation, null for individual participations
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ParticipationForExportDTO(Long id, String participantName, String participantIdentifier, String repositoryUri, TeamDTO team) implements Serializable {
    }
}
