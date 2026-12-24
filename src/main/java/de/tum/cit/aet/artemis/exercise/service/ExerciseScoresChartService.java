package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundScoreSpecifiedByCourseSettings;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.dto.score.OwnExerciseScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.PeerExerciseAverageDTO;
import de.tum.cit.aet.artemis.assessment.repository.ParticipantScoreRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.StudentScoreRepository;
import de.tum.cit.aet.artemis.assessment.repository.TeamScoreRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExercisePeerComparisonDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExercisePeerFilterDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExercisePeerMetadataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExercisePeerScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseScoresAggregatedInformation;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseScoresDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;

/** Computes legacy exercise statistics and similar-student comparisons. */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ExerciseScoresChartService {

    private final ResultRepository resultRepository;

    private final StudentScoreRepository studentScoreRepository;

    private final TeamScoreRepository teamScoreRepository;

    private final ParticipantScoreRepository participantScoreRepository;

    private final ExerciseRepository exerciseRepository;

    private static final int PAGE_SIZE = 5;

    public ExerciseScoresChartService(StudentScoreRepository studentScoreRepository, TeamScoreRepository teamScoreRepository, ParticipantScoreRepository participantScoreRepository,
            ExerciseRepository exerciseRepository, ResultRepository resultRepository) {
        this.resultRepository = resultRepository;
        this.studentScoreRepository = studentScoreRepository;
        this.teamScoreRepository = teamScoreRepository;
        this.participantScoreRepository = participantScoreRepository;
        this.exerciseRepository = exerciseRepository;
    }

    /**
     * Get the score of a user, the best score and the average score in the exercises
     *
     * @param user      the user for whom to get the individual score
     * @param exercises the exercises to consider
     * @return an unmodifiable list of the exercise scores
     */
    public List<ExerciseScoresDTO> getExerciseScores(Set<Exercise> exercises, User user) {
        if (user == null || exercises == null) {
            throw new IllegalArgumentException();
        }
        if (exercises.isEmpty()) {
            return List.of();
        }
        // This chart uses the stored score even when the last rated result reference is missing.
        var byTeamMode = exercises.stream().collect(Collectors.partitioningBy(Exercise::isTeamMode, Collectors.toSet()));
        var individual = byTeamMode.get(false);
        var teams = byTeamMode.get(true);
        var scores = new ArrayList<OwnExerciseScoreDTO>(exercises.size());
        if (!individual.isEmpty()) {
            scores.addAll(studentScoreRepository.findChartScores(individual, user));
        }
        if (!teams.isEmpty()) {
            scores.addAll(teamScoreRepository.findChartScores(teams, user));
        }
        // Reject ambiguous team memberships instead of choosing a score by query order.
        var ownScores = scores.stream().collect(Collectors.toMap(OwnExerciseScoreDTO::exerciseId, OwnExerciseScoreDTO::score));
        // Getting the average and max scores in the exercise
        Map<Long, ExerciseScoresAggregatedInformation> exerciseIdToAggregatedInformation = participantScoreRepository.getAggregatedExerciseScoresInformation(exercises).stream()
                .collect(Collectors.toMap(ExerciseScoresAggregatedInformation::exerciseId, exerciseScoresAggregatedInformation -> exerciseScoresAggregatedInformation));

        return exercises.stream()
                .map(exercise -> createExerciseScoreDTO(exerciseIdToAggregatedInformation.get(exercise.getId()), ownScores.getOrDefault(exercise.getId(), 0D), exercise)).toList();
    }

    /**
     * Select peers from the same recent exercises across all pages and filters.
     * Only load the requesting student's scores and peer aggregates for the exercises returned.
     *
     * @param course the authorized course
     * @param user   the requesting student
     * @param filter chart filters and optional cursor
     * @return own scores and sufficiently populated, anonymous peer aggregates, newest deadline first
     */
    public ExercisePeerComparisonDTO getPeerComparison(Course course, User user, ExercisePeerFilterDTO filter) {
        var now = ZonedDateTime.now();
        var page = exerciseRepository.findMetadataForPeerComparison(course.getId(), now, course.isOnlineCourse(), user.getLogin(), filter.search(), filter.type(),
                filter.excludedIds(), filter.before() == null ? now : filter.before(), filter.beforeId() == null ? 0L : filter.beforeId(), false, PageRequest.of(0, PAGE_SIZE));
        var exercises = page.getContent();
        if (exercises.isEmpty()) {
            return new ExercisePeerComparisonDTO(List.of(), 0, 0, false);
        }
        boolean initialPage = filter.before() == null && filter.search().isEmpty() && filter.type().isEmpty();
        if (initialPage) {
            exercises = preferRecent(exercises, now);
        }
        boolean hasMore = page.hasNext() || exercises.size() < page.getNumberOfElements();
        Set<Long> exerciseIds = exercises.stream().map(ExercisePeerMetadataDTO::id).collect(Collectors.toSet());
        Map<Long, Double> ownScores = new HashMap<>();
        resultRepository.findLatestScoresForStudent(exerciseIds, user.getId(), true).forEach(score -> ownScores.put(score.exerciseId(), score.score()));
        Set<Long> visibleIncluded = exercises.stream().filter(exercise -> exercise.includedInOverallScore() == IncludedInOverallScore.INCLUDED_COMPLETELY)
                .map(ExercisePeerMetadataDTO::id).collect(Collectors.toSet());
        Map<Long, Double> averages = new HashMap<>();
        if (visibleIncluded.stream().filter(ownScores::containsKey).count() >= 2) {
            // Reuse the initial page only if it is exactly the unfiltered reference set.
            boolean isReference = initialPage && filter.excludedIds().isEmpty() && visibleIncluded.size() == exercises.size();
            Set<Long> referenceIds = isReference ? visibleIncluded : findReferenceExercises(course, user, now);
            if (referenceIds.size() >= 2) {
                for (var aggregate : resultRepository.findStudentAveragesForComparison(course.getId(), referenceIds)) {
                    // A single result must not determine the requesting student's comparison group.
                    if (aggregate.studentId() != user.getId() || aggregate.scoreCount() >= 2) {
                        averages.put(aggregate.studentId(), aggregate.scoreSum() / aggregate.scoreCount());
                    }
                }
            }
        }
        var cohort = SimilarStudentCohort.select(averages, user.getId());
        Map<Long, PeerExerciseAverageDTO> peerScores = new HashMap<>();
        if (!cohort.studentIds().isEmpty()) {
            resultRepository.findPeerExerciseAverages(exerciseIds, cohort.studentIds(), user.getId()).forEach(score -> peerScores.put(score.exerciseId(), score));
        }
        var rows = exercises.stream().map(exercise -> {
            Double own = ownScores.get(exercise.id());
            Double ownScore = own != null ? roundScoreSpecifiedByCourseSettings(own, course) : null;
            PeerExerciseAverageDTO peer = peerScores.get(exercise.id());
            boolean sufficient = peer != null && peer.participantCount() >= SimilarStudentCohort.MINIMUM_PEERS;
            return new ExercisePeerScoreDTO(exercise.id(), exercise.title(), exercise.type(), exercise.releaseDate(), exercise.deadline(), ownScore,
                    sufficient ? roundScoreSpecifiedByCourseSettings(peer.average(), course) : null, sufficient ? peer.participantCount() : 0);
        }).toList();
        return new ExercisePeerComparisonDTO(rows, cohort.groupCount(), cohort.studentIds().size(), hasMore);
    }

    private Set<Long> findReferenceExercises(Course course, User user, ZonedDateTime now) {
        // Only the course, visibility rules and time can influence the reference exercises.
        var reference = exerciseRepository.findMetadataForPeerComparison(course.getId(), now, course.isOnlineCourse(), user.getLogin(), "", "", Set.of(), now, 0L, true,
                PageRequest.of(0, PAGE_SIZE));
        return preferRecent(reference.getContent(), now).stream().map(ExercisePeerMetadataDTO::id).collect(Collectors.toSet());
    }

    private static List<ExercisePeerMetadataDTO> preferRecent(List<ExercisePeerMetadataDTO> exercises, ZonedDateTime now) {
        var cutoff = now.minusWeeks(1);
        var recent = exercises.stream().takeWhile(exercise -> !exercise.deadline().isBefore(cutoff)).toList();
        return recent.isEmpty() ? exercises : recent;
    }

    private ExerciseScoresDTO createExerciseScoreDTO(ExerciseScoresAggregatedInformation aggregatedInformation, double ownScore, Exercise exercise) {
        Course course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();

        double averageScoreAchieved = 0D;
        double maxScoreAchieved = 0D;

        if (aggregatedInformation != null && aggregatedInformation.averageScoreAchieved() != null && aggregatedInformation.maxScoreAchieved() != null) {
            averageScoreAchieved = roundScoreSpecifiedByCourseSettings(aggregatedInformation.averageScoreAchieved(), course);
            maxScoreAchieved = roundScoreSpecifiedByCourseSettings(aggregatedInformation.maxScoreAchieved(), course);
        }

        double scoreOfStudent = roundScoreSpecifiedByCourseSettings(ownScore, course);
        return ExerciseScoresDTO.of(exercise, scoreOfStudent, averageScoreAchieved, maxScoreAchieved);
    }
}
