package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.dto.ExportedResultRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.ResultWithPointsPerGradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.dto.StoredFeedbackDTO;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.GradingResultRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamMemberRowDTO;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.SubmissionFilterService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;

/**
 * Collects the results of an exercise with their points for the export of the exercise scores.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ExerciseScoresExportService {

    private final StudentParticipationRepository studentParticipationRepository;

    private final TeamRepository teamRepository;

    private final FeedbackRepository feedbackRepository;

    private final SubmissionFilterService submissionFilterService;

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    public ExerciseScoresExportService(StudentParticipationRepository studentParticipationRepository, TeamRepository teamRepository, FeedbackRepository feedbackRepository,
            SubmissionFilterService submissionFilterService, ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService) {
        this.studentParticipationRepository = studentParticipationRepository;
        this.teamRepository = teamRepository;
        this.feedbackRepository = feedbackRepository;
        this.submissionFilterService = submissionFilterService;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * Get the latest grade-relevant results for an exercise with their points, see {@link #calculatePointsPerGradingCriterion}.
     *
     * @param exercise      the exercise
     * @param submittedOnly whether to leave out results of submissions that were not submitted
     * @param course        the course of the exercise
     * @return the results with their feedback and points
     */
    public List<ResultWithPointsPerGradingCriterionDTO> getResultsWithPointsPerGradingCriterion(Exercise exercise, boolean submittedOnly, Course course) {
        Map<Long, List<GradingResultRowDTO>> resultsByParticipation = studentParticipationRepository.findGradingResultRowsByExerciseId(exercise.getId()).stream()
                .collect(Collectors.groupingBy(GradingResultRowDTO::participationId, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        List<Long> resultIds = resultsByParticipation.values().stream().flatMap(results -> submissionFilterService.getLatestResultForExport(results, exercise).stream())
                .filter(result -> !submittedOnly || Boolean.TRUE.equals(result.submitted())).map(GradingResultRowDTO::resultId).toList();
        if (resultIds.isEmpty()) {
            return List.of();
        }

        Map<Long, ExportedResultRowDTO> results = studentParticipationRepository.findExportedResultRowsByResultIds(resultIds).stream()
                .collect(Collectors.toMap(ExportedResultRowDTO::resultId, Function.identity()));
        Map<Long, List<UserNameDTO>> teamMembers = findTeamMembers(results.values().stream().map(result -> result.participation().teamId()).filter(Objects::nonNull).toList());
        Map<Long, List<StoredFeedbackDTO>> storedFeedback = feedbackRepository.findStoredByResultIds(resultIds).stream()
                .collect(Collectors.groupingBy(StoredFeedbackDTO::resultId));
        Map<Long, List<FeedbackItemDTO>> storedItems = StoredFeedbackDTO.itemsByResultId(storedFeedback);
        Map<Long, List<FeedbackItemDTO>> feedbackItems = exercise instanceof ProgrammingExercise
                ? programmingFeedbackSynthesizerService.addAutomaticFeedback(resultIds, storedItems, exercise.getId(), exercise.getMaxPoints(), false)
                : storedItems;

        // a result can disappear between the queries, for example because its assessment is deleted
        return resultIds.stream().map(results::get).filter(Objects::nonNull).map(result -> calculatePointsPerGradingCriterion(result, teamOf(result.participation(), teamMembers),
                storedFeedback.getOrDefault(result.resultId(), List.of()), feedbackItems.getOrDefault(result.resultId(), List.of()), course)).toList();
    }

    private Map<Long, List<UserNameDTO>> findTeamMembers(List<Long> teamIds) {
        return teamIds.isEmpty() ? Map.of()
                : teamRepository.findMembersByTeamIds(teamIds).stream().collect(Collectors.groupingBy(TeamMemberRowDTO::teamId, Collectors
                        .mapping(member -> UserNameDTO.of(member.userId(), member.login(), member.firstName(), member.lastName()), Collectors.toCollection(ArrayList::new))));
    }

    private static @Nullable TeamDTO teamOf(ParticipationRowDTO participation, Map<Long, List<UserNameDTO>> teamMembers) {
        return participation.teamId() == null ? null
                : new TeamDTO(participation.teamId(), participation.teamName(), participation.teamShortName(), teamMembers.getOrDefault(participation.teamId(), List.of()));
    }

    /**
     * Calculates the sum of points of all feedbacks. Additionally, computes the sum of points of feedbacks belonging to the same {@link GradingCriterion}.
     * Points are rounded as defined by the course settings.
     *
     * @param result         for which the points should be summed up.
     * @param team           the team that participates, null for a student
     * @param storedFeedback the stored feedback of the result, which is the only feedback that can be linked to a grading instruction
     * @param feedbackItems  all feedback items of the result, including the automatic feedback of a programming result
     * @param course         with the exercise the result belongs to.
     * @return the result together with the total points and the points per criterion.
     */
    private static ResultWithPointsPerGradingCriterionDTO calculatePointsPerGradingCriterion(ExportedResultRowDTO result, @Nullable TeamDTO team,
            List<StoredFeedbackDTO> storedFeedback, List<FeedbackItemDTO> feedbackItems, Course course) {
        final Map<Long, Double> pointsPerCriterion = new HashMap<>();
        final Map<Long, Integer> gradingInstructionsUseCount = new HashMap<>();

        for (final StoredFeedbackDTO feedback : storedFeedback) {
            var instruction = feedback.item().gradingInstruction();
            if (instruction != null) {
                final double feedbackPoints = Feedback.computeTotalScore(0, gradingInstructionsUseCount, instruction.id(), instruction.credits(), instruction.usageCount(),
                        feedback.item().credits());
                pointsPerCriterion.merge(feedback.gradingCriterionId(), feedbackPoints, Double::sum);
            }
        }
        final double pointsWithoutCriterion = feedbackItems.stream().filter(item -> item.gradingInstruction() == null && item.credits() != null)
                .mapToDouble(FeedbackItemDTO::credits).sum();

        final double totalPoints = RoundingUtil
                .roundScoreSpecifiedByCourseSettings(pointsWithoutCriterion + pointsPerCriterion.values().stream().mapToDouble(points -> points).sum(), course);

        // round the point sums per criterion once at the end
        pointsPerCriterion.replaceAll((_, points) -> RoundingUtil.roundScoreSpecifiedByCourseSettings(points, course));

        return new ResultWithPointsPerGradingCriterionDTO(ResultWithPointsPerGradingCriterionDTO.ResultForExportDTO.of(result, team, feedbackItems), totalPoints,
                pointsPerCriterion);
    }
}
