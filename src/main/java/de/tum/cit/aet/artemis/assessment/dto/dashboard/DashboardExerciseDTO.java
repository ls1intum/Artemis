package de.tum.cit.aet.artemis.assessment.dto.dashboard;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.dto.DueDateStat;

/**
 * What the assessment dashboard shows about one exercise in addition to the exercise itself.
 *
 * @param tutor      the state of the requesting tutor
 * @param statistics the progress of the assessment
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DashboardExerciseDTO(DashboardTutorDTO tutor, StatisticsDTO statistics) {

    /**
     * The progress of the assessment of one exercise.
     *
     * @param submissions              the submissions, in time and late
     * @param assessments              the finished assessments of the first correction round, or null for a practice exam, which has no correction round
     * @param assessmentsByRound       the finished assessments of each correction round
     * @param complaints               all complaints
     * @param openComplaints           the complaints without a response
     * @param moreFeedbackRequests     all requests for more feedback
     * @param openMoreFeedbackRequests the requests for more feedback without a response
     * @param averageRating            the average rating of the assessments, or null without a rating
     * @param ratings                  the number of ratings, or null without a finished assessment
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record StatisticsDTO(DueDateStat submissions, @Nullable DueDateStat assessments, List<DueDateStat> assessmentsByRound, long complaints, long openComplaints,
            long moreFeedbackRequests, long openMoreFeedbackRequests, @Nullable Double averageRating, @Nullable Long ratings) {
    }
}
