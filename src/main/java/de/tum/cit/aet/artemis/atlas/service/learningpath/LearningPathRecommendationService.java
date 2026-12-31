package de.tum.cit.aet.artemis.atlas.service.learningpath;

import static de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore.INCLUDED_AS_BONUS;
import static de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore.INCLUDED_COMPLETELY;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import de.tum.cit.aet.artemis.atlas.domain.profile.PreferenceScale;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO.RecommendableExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO.RecommendableUnitDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyMasteryDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPreferencesDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyExerciseLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRelationRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseLearnerProfileRepository;
import de.tum.cit.aet.artemis.atlas.service.LearningObjectService;
import de.tum.cit.aet.artemis.atlas.service.LearningObjectService.ExerciseProgress;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

/**
 * Service Implementation for the recommendation of competencies and learning objects in learning paths.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class LearningPathRecommendationService {

    private final CompetencyRelationRepository competencyRelationRepository;

    private final LearningObjectService learningObjectService;

    private final CompetencyProgressRepository competencyProgressRepository;

    private final CourseCompetencyRepository courseCompetencyRepository;

    private final CourseLearnerProfileRepository courseLearnerProfileRepository;

    private final CompetencyExerciseLinkRepository competencyExerciseLinkRepository;

    private final CompetencyLectureUnitLinkRepository competencyLectureUnitLinkRepository;

    /**
     * Base utility that is used to calculate a competencies' utility with respect to the earliest due date of the competency.
     */
    private static final double DUE_DATE_UTILITY = 10;

    /**
     * Base utility that is used to calculate a competencies' utility with respect to the number of mastered prior competencies.
     */
    private static final double PRIOR_UTILITY = 150;

    /**
     * Base utility and ratios that are used to calculate a competencies' utility with respect to the number of competencies that this competency extends or assumes.
     * <p>
     * Ratios donate the importance of the relation compared to the other.
     * Important: EXTENDS_UTILITY_RATIO should be smaller than ASSUMES_UTILITY_RATIO to prefer extends-relation to assumes-relations.
     */
    private static final double EXTENDS_UTILITY_RATIO = 1;

    private static final double ASSUMES_UTILITY_RATIO = 2;

    private static final double EXTENDS_OR_ASSUMES_UTILITY = 100;

    /**
     * Base utility that is used to calculate a competencies' utility with respect to the mastery level.
     */
    private static final double MASTERY_PROGRESS_UTILITY = 1;

    private static final double PREREQUISITE_UTILITY = 200;

    /**
     * Lookup table containing the distribution of exercises by difficulty level that should be recommended.
     * <p>
     * Values can be reproduced by computing the cumulative normal distribution function (cdf) for the general normal distribution f(x|mean=[0.00...1.00], std_dev=0.35): {easy:
     * cdf(0.40), medium: cdf(0.85) - cdf(0.40), hard: 1 - cdf(0.85)}.
     * Each array corresponds to the mean=idx/#distributions.
     */
    private static final double[][] EXERCISE_DIFFICULTY_DISTRIBUTION_LUT = new double[][] { { 0.87, 0.12, 0.01 }, { 0.80, 0.18, 0.02 }, { 0.72, 0.25, 0.03 }, { 0.61, 0.33, 0.06 },
            { 0.50, 0.40, 0.10 }, { 0.39, 0.45, 0.16 }, { 0.28, 0.48, 0.24 }, { 0.20, 0.47, 0.33 }, { 0.13, 0.43, 0.44 }, { 0.08, 0.37, 0.55 }, { 0.04, 0.29, 0.67 }, };

    private static final double COMPETENCY_LINK_WEIGHT_TO_GRADE_AIM_RATIO = 2;

    private static final int MIN_DAYS_BETWEEN_REPETITION = 7;

    protected LearningPathRecommendationService(CompetencyRelationRepository competencyRelationRepository, LearningObjectService learningObjectService,
            CompetencyProgressRepository competencyProgressRepository, CourseCompetencyRepository courseCompetencyRepository,
            CourseLearnerProfileRepository courseLearnerProfileRepository, CompetencyExerciseLinkRepository competencyExerciseLinkRepository,
            CompetencyLectureUnitLinkRepository competencyLectureUnitLinkRepository) {
        this.competencyRelationRepository = competencyRelationRepository;
        this.learningObjectService = learningObjectService;
        this.competencyProgressRepository = competencyProgressRepository;
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.courseLearnerProfileRepository = courseLearnerProfileRepository;
        this.competencyExerciseLinkRepository = competencyExerciseLinkRepository;
        this.competencyLectureUnitLinkRepository = competencyLectureUnitLinkRepository;
    }

    /**
     * Analyzes the current progress within the learning path and generates a recommended ordering of the not yet mastered competencies.
     *
     * @param competencies the competencies of the learning path with the progress of its user
     * @return the state of the simulation including the recommended ordering of competencies
     */
    public RecommendationState getRecommendedOrderOfNotMasteredCompetencies(Set<CourseCompetency> competencies) {
        RecommendationState state = generateInitialRecommendationState(competencies, loadClusters(competencies));
        var pendingCompetencies = getPendingCompetencies(competencies, state);
        simulateProgression(pendingCompetencies, state);
        return state;
    }

    /**
     * Analyzes the current progress within the learning path and generates a recommended ordering of all competencies. The mastered competencies are at the start of the list.
     *
     * @param competencies the competencies of the learning path with the progress of its user
     * @return the state of the simulation including the recommended ordering of competencies
     */
    public RecommendationState getRecommendedOrderOfAllCompetencies(Set<CourseCompetency> competencies) {
        return getRecommendedOrderOfAllCompetencies(competencies, loadClusters(competencies));
    }

    private RecommendationState getRecommendedOrderOfAllCompetencies(Set<CourseCompetency> competencies, Map<Long, CompetencyCluster> clusters) {
        RecommendationState state = generateInitialRecommendationState(competencies, clusters);
        var masteredCompetencies = state.masteredCompetencies.stream().map(state.competencyIdMap::get).collect(Collectors.toSet());
        simulateProgression(masteredCompetencies, state);
        var pendingCompetencies = getPendingCompetencies(competencies, state);
        simulateProgression(pendingCompetencies, state);
        return state;
    }

    /**
     * Determines the competencies that should be repeated by the user based on the course learner profile.
     *
     * @param recommendationState  the current state of the recommendation system
     * @param courseLearnerProfile the course learner profile of the user
     * @return the competencies that should be repeated
     */
    public List<CourseCompetency> determineCompetenciesForRepeatedTests(RecommendationState recommendationState, LearningPreferencesDTO courseLearnerProfile) {
        return recommendationState.competencyIdMap.values().stream().filter(competency -> {
            Optional<CompetencyProgress> progress = competency.getUserProgress().stream().findAny();
            if (progress.isEmpty()) {
                return false;
            }

            int repetitionThresholdDays;
            if (competency.getSoftDueDate() != null) {
                int daysSinceSoftDueDate = (int) ((ZonedDateTime.now().toEpochSecond() - competency.getSoftDueDate().toEpochSecond()) / (24 * 60 * 60));
                repetitionThresholdDays = Math.max(MIN_DAYS_BETWEEN_REPETITION, daysSinceSoftDueDate / (courseLearnerProfile.timeInvestment() + 1));
            }
            else {
                repetitionThresholdDays = MIN_DAYS_BETWEEN_REPETITION;
            }
            Instant repetitionThreshold = Instant.now().minus(repetitionThresholdDays, ChronoUnit.DAYS);

            return progress.get().getLastModifiedDate().isBefore(repetitionThreshold);
        }).sorted(Comparator.comparing(competency -> competency.getUserProgress().stream().findAny().orElseThrow().getLastModifiedDate())).toList();
    }

    /**
     * Finds the next learning object in the learning path. If a current learning object is present, the next learning object must come after it.
     *
     * @param user                         the user that should get the recommendation
     * @param competencies                 the competencies of the learning path with the progress of its user
     * @param courseLearnerProfile         the profile the user keeps for the course, read once for the whole navigation
     * @param recommendationState          the current state of the recommendation system
     * @param competenciesForRepeatedTests the competencies that should be repeated
     * @param currentLearningObject        the current learning object or null if the first learning object should be recommended
     * @return the recommended learning object
     */
    public LearningPathNavigationObjectDTO findLearningObject(User user, Set<CourseCompetency> competencies, LearningPreferencesDTO courseLearnerProfile,
            RecommendationState recommendationState, List<CourseCompetency> competenciesForRepeatedTests, LearningPathNavigationObjectDTO currentLearningObject) {
        List<Long> notMasteredCompetencies = recommendationState.recommendedOrderOfCompetencies();

        // We only need the completed learning objects if we look for the next learning object after a completed learning object
        Function<CourseCompetency, List<RecommendedObject>> getLearningObjects;
        if (currentLearningObject == null || !currentLearningObject.completed()) {
            getLearningObjects = competency -> getRecommendedOrderOfLearningObjects(user, courseLearnerProfile, competency, recommendationState, false);
        }
        else {
            getLearningObjects = competency -> getOrderOfLearningObjectsForCompetency(competency, user, courseLearnerProfile, currentLearningObject.repeatedTest(),
                    recommendationState);
        }

        // Went back to a mastered competency -> continue from there in the order of all competencies, which the way back uses as well
        if (currentLearningObject != null && !currentLearningObject.repeatedTest() && !notMasteredCompetencies.contains(currentLearningObject.competencyId())) {
            RecommendationState stateWithAllCompetencies = getRecommendedOrderOfAllCompetencies(competencies, recommendationState.clusters());
            List<CourseCompetency> remainingCompetencies = stateWithAllCompetencies.recommendedOrderOfCompetencies().stream()
                    .dropWhile(competencyId -> competencyId != currentLearningObject.competencyId()).map(recommendationState.competencyIdMap()::get).toList();
            return findLearningObjectInCompetencies(remainingCompetencies, false, currentLearningObject, getLearningObjects);
        }

        // Finished learning path or finished last competency -> try to find a competency for repetition
        if (notMasteredCompetencies.isEmpty()) {
            return findLearningObjectInCompetencies(competenciesForRepeatedTests, true, currentLearningObject, getLearningObjects);
        }
        else if (recommendationState.competencyMastery().get(notMasteredCompetencies.getFirst()) == 0) {
            var learningObject = findLearningObjectInCompetencies(competenciesForRepeatedTests, true, currentLearningObject, getLearningObjects);
            if (learningObject != null) {
                return learningObject;
            }
        }

        List<CourseCompetency> pendingCompetencies = notMasteredCompetencies.stream().map(recommendationState.competencyIdMap()::get).toList();
        return findLearningObjectInCompetencies(pendingCompetencies, false, currentLearningObject, getLearningObjects);
    }

    /**
     * Finds the next learning object in the provided competencies. If the current learning object is provided, next learning object must come after it.
     *
     * @param competencies          the competencies that should be considered
     * @param repeatedTest          whether the learning object should be repeated
     * @param currentLearningObject the current learning object or null if the first learning object should be recommended
     * @param getLearningObjects    function to get the learning objects of a competency
     * @return the recommended learning object
     */
    private LearningPathNavigationObjectDTO findLearningObjectInCompetencies(List<CourseCompetency> competencies, boolean repeatedTest,
            LearningPathNavigationObjectDTO currentLearningObject, Function<CourseCompetency, List<RecommendedObject>> getLearningObjects) {
        boolean foundCurrentLearningObject = currentLearningObject == null;
        for (CourseCompetency competency : competencies) {
            var learningObjects = getLearningObjects.apply(competency);
            for (var learningObject : learningObjects) {
                if (currentLearningObject != null && currentLearningObject.equalsLearningObject(learningObject.object(), competency.getId())) {
                    foundCurrentLearningObject = true;
                    continue;
                }
                else if (!foundCurrentLearningObject) {
                    continue;
                }

                return learningObject.toNavigationObject(repeatedTest, competency.getId());
            }
        }
        return null;
    }

    /**
     * Finds the previous learning object.
     *
     * @param user                  the user of the learning path
     * @param competencies          the competencies of the learning path with the progress of its user
     * @param courseLearnerProfile  the profile the user keeps for the course, read once for the whole navigation
     * @param recommendationState   the current state of the recommendation system
     * @param currentLearningObject the current learning object the navigation should be relative to
     * @return the previously recommended learning object
     */
    public LearningPathNavigationObjectDTO findPreviousLearningObject(User user, Set<CourseCompetency> competencies, LearningPreferencesDTO courseLearnerProfile,
            RecommendationState recommendationState, LearningPathNavigationObjectDTO currentLearningObject) {
        if (currentLearningObject != null && !currentLearningObject.repeatedTest()) {
            CourseCompetency currentCompetency = recommendationState.competencyIdMap().get(currentLearningObject.competencyId());
            var learnObjectsOfCurrentCompetency = getOrderOfLearningObjectsForCompetency(currentCompetency, user, courseLearnerProfile, false, recommendationState);
            LearningPathNavigationObjectDTO previousLearningObject = getPreviousLearningObjectInCompetency(currentLearningObject, currentCompetency,
                    learnObjectsOfCurrentCompetency);
            if (previousLearningObject != null) {
                return previousLearningObject;
            }
        }

        // Both simulations use the same graph, but each must start with the learner's actual mastery.
        RecommendationState recommendationStateWithAllCompetencies = getRecommendedOrderOfAllCompetencies(competencies, recommendationState.clusters());
        int indexToSearch = getCompetencyIndexOfCurrentLearningObject(recommendationState, currentLearningObject, recommendationStateWithAllCompetencies);

        for (int i = indexToSearch; i >= 0; i--) {
            CourseCompetency competency = recommendationStateWithAllCompetencies.competencyIdMap()
                    .get(recommendationStateWithAllCompetencies.recommendedOrderOfCompetencies().get(i));

            boolean repeatedTests = currentLearningObject != null && currentLearningObject.repeatedTest();
            var learningObjects = getOrderOfLearningObjectsForCompetency(competency, user, courseLearnerProfile, repeatedTests, recommendationState);
            if (learningObjects.isEmpty()) {
                continue;
            }

            // If we have a current learning object and it is not a repeated test, we need to find the previous learning object in the same competency
            if (i == indexToSearch && currentLearningObject != null && !currentLearningObject.repeatedTest()) {
                LearningPathNavigationObjectDTO previousLearningObject = getPreviousLearningObjectInCompetency(currentLearningObject, competency, learningObjects);
                if (previousLearningObject != null) {
                    return previousLearningObject;
                }
            }
            // Otherwise get the last learning object of the competency
            else {
                return learningObjects.getLast().toNavigationObject(false, competency.getId());
            }
        }
        return null;
    }

    private int getCompetencyIndexOfCurrentLearningObject(RecommendationState recommendationState, LearningPathNavigationObjectDTO currentLearningObject,
            RecommendationState recommendationStateWithAllCompetencies) {
        if (currentLearningObject == null || currentLearningObject.repeatedTest()) {
            // Finished learning path -> the last competency comes before the current position
            if (recommendationState.recommendedOrderOfCompetencies().isEmpty()) {
                return recommendationStateWithAllCompetencies.recommendedOrderOfCompetencies().size() - 1;
            }
            Optional<CourseCompetency> firstNonMasteredCompetency = recommendationStateWithAllCompetencies.recommendedOrderOfCompetencies().stream()
                    .map(recommendationState.competencyIdMap::get)
                    .filter(competency -> recommendationState.competencyMastery().get(competency.getId()) >= competency.getMasteryThreshold()).findFirst();
            CourseCompetency competencyToSearch = firstNonMasteredCompetency
                    .orElse(recommendationState.competencyIdMap().get(recommendationState.recommendedOrderOfCompetencies().getLast()));
            return recommendationStateWithAllCompetencies.recommendedOrderOfCompetencies().indexOf(competencyToSearch.getId());
        }
        else {
            return recommendationStateWithAllCompetencies.recommendedOrderOfCompetencies().indexOf(currentLearningObject.competencyId());
        }
    }

    /**
     * Finds the previous learning object.
     *
     * @param currentLearningObject the current learning object the navigation should be relative to
     * @param competency            the competency to look for the previous learning object
     * @param learningObjects       the learning objects of the competency
     * @return the previously recommended learning object
     */
    private LearningPathNavigationObjectDTO getPreviousLearningObjectInCompetency(LearningPathNavigationObjectDTO currentLearningObject, CourseCompetency competency,
            List<RecommendedObject> learningObjects) {
        for (int j = 1; j < learningObjects.size(); j++) {
            if (currentLearningObject.equalsLearningObject(learningObjects.get(j).object(), competency.getId())) {
                return learningObjects.get(j - 1).toNavigationObject(false, competency.getId());
            }
        }
        return null;
    }

    private Map<Long, CompetencyCluster> loadClusters(Set<CourseCompetency> competencies) {
        var ids = competencies.stream().map(CourseCompetency::getId).collect(Collectors.toCollection(HashSet::new));
        Set<CompetencyRelationDTO> relations = new HashSet<>();
        Set<Long> remaining = new HashSet<>(ids);
        // Usually the first batch covers the entire graph. Follow matches outside the path in batches, never revisiting a node.
        while (!remaining.isEmpty()) {
            var batch = competencyRelationRepository.findForRecommendations(remaining);
            relations.addAll(batch);
            remaining = new HashSet<>();
            for (var edge : batch) {
                if (edge.relationType() == RelationType.MATCHES) {
                    if (ids.add(edge.headCompetencyId())) {
                        remaining.add(edge.headCompetencyId());
                    }
                    if (ids.add(edge.tailCompetencyId())) {
                        remaining.add(edge.tailCompetencyId());
                    }
                }
            }
        }
        return CompetencyCluster.groupByCompetency(ids, relations);
    }

    private RecommendationState generateInitialRecommendationState(Set<CourseCompetency> competencies, Map<Long, CompetencyCluster> clusters) {
        Map<Long, CourseCompetency> competencyIdMap = competencies.stream().collect(Collectors.toMap(CourseCompetency::getId, Function.identity()));
        Set<Long> masteredCompetencies = new HashSet<>();
        // map of non-mastered competencies to their normalized mastery score with respect to the associated threshold
        Map<Long, Double> competencyMastery = new HashMap<>();
        competencies.forEach(competency -> {
            // the fetched competencies only contain the progress of the associated user
            final var progress = competency.getUserProgress().stream().findFirst();
            if (progress.isEmpty()) {
                competencyMastery.put(competency.getId(), 0d);
            }
            else {
                if (CompetencyProgressService.isMastered(progress.get())) {
                    masteredCompetencies.add(competency.getId());
                }
                competencyMastery.put(competency.getId(), CompetencyProgressService.getMasteryProgress(progress.get()));
            }
        });
        return new RecommendationState(competencyIdMap, new ArrayList<>(), masteredCompetencies, competencyMastery, clusters, new HashMap<>());
    }

    /**
     * Gets the set of competencies that are themselves not mastered and no matching competency is mastered.
     *
     * @param competencies the set of competencies that should be filtered
     * @param state        the current state of the recommendation system
     * @return set of pending competencies
     */
    private Set<CourseCompetency> getPendingCompetencies(Set<CourseCompetency> competencies, RecommendationState state) {
        return competencies.stream().filter(competency -> !state.masteredCompetencies.contains(competency.getId())
                || state.clusters.get(competency.getId()).matches().stream().noneMatch(state.masteredCompetencies::contains)).collect(Collectors.toSet());
    }

    /**
     * Generates a recommended ordering of competencies.
     *
     * @param pendingCompetencies the set of pending competencies
     * @param state               the current state of the recommendation system
     */
    private void simulateProgression(Set<CourseCompetency> pendingCompetencies, RecommendationState state) {
        while (!pendingCompetencies.isEmpty()) {
            Map<Long, Double> utilities = computeUtilities(pendingCompetencies, state);
            var maxEntry = utilities.entrySet().stream().max(Comparator.comparingDouble(Map.Entry::getValue));
            // is present since outstandingCompetencies is not empty
            Long competencyId = maxEntry.get().getKey();

            // add competency to recommended order
            state.recommendedOrderOfCompetencies.add(competencyId);

            // simulate completion of competency
            state.masteredCompetencies.add(competencyId);
            var matches = state.clusters.get(competencyId).matches();
            pendingCompetencies.removeIf(competency -> matches.contains(competency.getId()));
        }
    }

    /**
     * Generates a mapping from competency ids to their corresponding utility in the current state.
     *
     * @param competencies the set of competencies for which the mapping should be generated
     * @param state        the current state of the recommendation system
     * @return map to retrieve the utility of a competency
     */
    private Map<Long, Double> computeUtilities(Set<CourseCompetency> competencies, RecommendationState state) {
        Map<Long, Double> utilities = new HashMap<>();
        for (var competency : competencies) {
            utilities.put(competency.getId(), computeUtilityOfCompetency(competency, state));
        }
        return utilities;
    }

    /**
     * Gets the utility of a competency in the current state.
     *
     * @param competency the competency for which the utility should be computed
     * @param state      the current state of the recommendation system
     * @return the utility of the given competency
     */
    private double computeUtilityOfCompetency(CourseCompetency competency, RecommendationState state) {
        double utility = 0;
        utility += computeDueDateUtility(competency);
        utility += computePriorUtility(competency, state);
        utility += computeExtendsOrAssumesUtility(competency, state);
        utility += computeMasteryUtility(competency, state);
        utility += computePrerequisiteUtility(competency);
        return utility;
    }

    /**
     * Gets the utility of the competency with respect to the earliest due date of the competency.
     *
     * @param competency the competency for which the utility should be computed
     * @return due date utility of the competency
     */
    private static double computeDueDateUtility(CourseCompetency competency) {
        final var earliestDueDate = getEarliestDueDate(competency);
        if (earliestDueDate.isEmpty()) {
            return 0;
        }
        double timeDelta = ChronoUnit.DAYS.between(ZonedDateTime.now(), earliestDueDate.get());

        if (timeDelta < 0) {
            // deadline has passed
            return (-timeDelta) * DUE_DATE_UTILITY;
        }
        else if (timeDelta > 0) {
            // deadline not passed yet
            return (1 / timeDelta) * DUE_DATE_UTILITY;
        }
        else {
            return DUE_DATE_UTILITY;
        }
    }

    /**
     * Gets the earliest due date of any learning object attached to the competency or the competency itself.
     *
     * @param competency the competency for which the earliest due date should be retrieved
     * @return earliest due date of the competency
     */
    private static Optional<ZonedDateTime> getEarliestDueDate(CourseCompetency competency) {
        final var lectureDueDates = competency.getLectureUnitLinks().stream().map(lectureUnitLink -> lectureUnitLink.getLectureUnit().getLecture().getEndDate());
        final var exerciseDueDates = competency.getExerciseLinks().stream().map(exerciseLink -> exerciseLink.getExercise().getDueDate());
        return Stream.concat(Stream.concat(Stream.of(competency.getSoftDueDate()), lectureDueDates), exerciseDueDates).filter(Objects::nonNull).min(Comparator.naturalOrder());
    }

    /**
     * Gets the utility of the competency with respect to prior competencies.
     *
     * @param competency the competency for which the utility should be computed
     * @param state      the current state of the recommendation system
     * @return prior utility of the competency
     */
    private static double computePriorUtility(CourseCompetency competency, RecommendationState state) {
        // return max utility if no prior competencies are present
        var priors = state.clusters.get(competency.getId()).priors();
        if (priors.isEmpty()) {
            return PRIOR_UTILITY;
        }
        final double masteredPriorCompetencies = priors.stream().filter(id -> state.masteredCompetencies.contains(id)
                || state.clusters.containsKey(id) && state.clusters.get(id).matches().stream().anyMatch(state.masteredCompetencies::contains)).count();
        final double weight = masteredPriorCompetencies / priors.size();
        return weight * PRIOR_UTILITY;
    }

    /**
     * Gets the utility of the competency with respect to prior competencies that are extended or assumed by this competency.
     *
     * @param competency the competency for which the utility should be computed
     * @param state      the current state of the recommendation system
     * @return extends or assumes utility of the competency
     */
    private static double computeExtendsOrAssumesUtility(CourseCompetency competency, RecommendationState state) {
        var cluster = state.clusters.get(competency.getId());
        final double weight = cluster.extendsCount() * EXTENDS_UTILITY_RATIO + cluster.assumesCount() * ASSUMES_UTILITY_RATIO;
        // return max utility if competency does not extend or assume other competencies
        if (weight == 0) {
            return EXTENDS_OR_ASSUMES_UTILITY;
        }
        return (1 / weight) * EXTENDS_OR_ASSUMES_UTILITY;

    }

    /**
     * Gets the utility of the competency with respect to users mastery progress within the competency.
     *
     * @param competency the competency for which the utility should be computed
     * @param state      the current state of the recommendation system
     * @return mastery utility of the competency
     */
    private static double computeMasteryUtility(CourseCompetency competency, RecommendationState state) {
        return state.competencyMastery.get(competency.getId()) * MASTERY_PROGRESS_UTILITY;
    }

    /**
     * Gets the utility of the competency with respect to it being a prerequisite or not.
     *
     * @param competency the competency for which the utility should be computed
     * @return prerequisite utility of the competency
     */
    private static double computePrerequisiteUtility(CourseCompetency competency) {
        return competency instanceof Prerequisite ? PREREQUISITE_UTILITY : 0;
    }

    /**
     * Analyzes the current progress within the learning path and generates a recommended ordering of uncompleted learning objects in a competency.
     *
     * @param user                 the user that should be analyzed
     * @param courseLearnerProfile the profile the user keeps for the course of the competency
     * @param competency           the competency
     * @param state                the current state of the recommendation
     * @param repeatedTests        whether the learning object is meant as a repeated test
     * @return the recommended ordering of learning objects
     */
    private List<RecommendedObject> getRecommendedOrderOfLearningObjects(User user, LearningPreferencesDTO courseLearnerProfile, CourseCompetency competency,
            RecommendationState state, boolean repeatedTests) {
        final var combinedPriorConfidence = computeCombinedPriorConfidence(competency, state);
        var learningObjects = CompetencyLearningObjectsDTO.of(competency, user);
        return getRecommendedOrderOfLearningObjects(courseLearnerProfile, learningObjects, combinedPriorConfidence, repeatedTests,
                () -> exerciseProgress(learningObjects, user, state)).stream().map(object -> new RecommendedObject(object, false)).toList();
    }

    /**
     * Analyzes the current progress within the learning path and generates a recommended ordering of uncompleted learning objects in a competency.
     * The ordering is based on the competency link weights in decreasing order
     *
     * @param courseLearnerProfile    the profile the user keeps for the course of the competency
     * @param competency              the competency with its learning objects
     * @param combinedPriorConfidence the combined confidence of the user for the prior competencies
     * @param repeatedTests           whether the learning object is meant as a repeated test
     * @param progressSupplier        only read scores when pending exercises are needed
     * @return the recommended ordering of learning objects
     */
    List<LearningObjectDTO> getRecommendedOrderOfLearningObjects(LearningPreferencesDTO courseLearnerProfile, CompetencyLearningObjectsDTO competency,
            double combinedPriorConfidence, boolean repeatedTests, Supplier<ExerciseProgress> progressSupplier) {
        var pendingLectureUnits = competency.lectureUnits().stream().filter(unit -> !unit.completed()).sorted(Comparator.comparingDouble(RecommendableUnitDTO::weight).reversed())
                .map(RecommendableUnitDTO::learningObject).toList();
        List<LearningObjectDTO> recommendedOrder = new ArrayList<>(pendingLectureUnits);

        // early return if competency can be trivially mastered
        if (CompetencyProgressService.canBeMasteredWithoutExercises(competency)) {
            return recommendedOrder;
        }

        final double weightedConfidence = computeWeightedConfidence(combinedPriorConfidence, competency.competency());

        var progress = progressSupplier.get();
        var numberOfRequiredExercisePointsToMaster = calculateNumberOfExercisePointsRequiredToMaster(progress.points(), competency, weightedConfidence);
        if (repeatedTests) {
            numberOfRequiredExercisePointsToMaster *= 1 + courseLearnerProfile.repetitionIntensity() / 10.0;
        }

        final var pendingExercises = competency.exercises().stream().filter(exercise -> !progress.completedIds().contains(exercise.id()))
                .sorted(getExerciseOrderComparator(courseLearnerProfile.aimForGradeOrBonus())).toList();

        final var pendingExercisePoints = pendingExercises.stream().mapToDouble(RecommendableExerciseDTO::maxPoints).sum();

        Map<DifficultyLevel, List<RecommendableExerciseDTO>> difficultyLevelMap = generateDifficultyLevelMap(pendingExercises);
        if (numberOfRequiredExercisePointsToMaster >= pendingExercisePoints) {
            scheduleAllExercises(recommendedOrder, difficultyLevelMap);
            return recommendedOrder;
        }
        final var recommendedExerciseDistribution = getRecommendedExercisePointDistribution(numberOfRequiredExercisePointsToMaster, weightedConfidence);

        distributeExercisesByDistribution(recommendedOrder, recommendedExerciseDistribution, difficultyLevelMap, courseLearnerProfile);
        return recommendedOrder;
    }

    /**
     * Adds all exercises of the given difficulty map to the recommended order of learning objects.
     *
     * @param recommendedOrder   the list storing the recommended order of learning objects
     * @param difficultyLevelMap a map from difficulty level to a set of corresponding exercises
     */
    private void scheduleAllExercises(List<LearningObjectDTO> recommendedOrder, Map<DifficultyLevel, List<RecommendableExerciseDTO>> difficultyLevelMap) {
        for (var difficulty : DifficultyLevel.values()) {
            addExercises(recommendedOrder, difficultyLevelMap.get(difficulty));
        }
    }

    private static void addExercises(List<LearningObjectDTO> recommendedOrder, List<RecommendableExerciseDTO> exercises) {
        exercises.stream().map(RecommendableExerciseDTO::learningObject).forEach(recommendedOrder::add);
    }

    /**
     * Adds exercises to the recommended order of learning objects according to the given distribution.
     *
     * @param recommendedOrder                     the list storing the recommended order of learning objects
     * @param recommendedExercisePointDistribution an array containing the number of exercise points that should be scheduled per difficulty (easy to hard)
     * @param difficultyMap                        a map from difficulty level to a set of corresponding exercises
     */
    private void distributeExercisesByDistribution(List<LearningObjectDTO> recommendedOrder, double[] recommendedExercisePointDistribution,
            Map<DifficultyLevel, List<RecommendableExerciseDTO>> difficultyMap, LearningPreferencesDTO courseLearnerProfile) {
        final var easyExercises = new ArrayList<RecommendableExerciseDTO>();
        final var mediumExercises = new ArrayList<RecommendableExerciseDTO>();
        final var hardExercises = new ArrayList<RecommendableExerciseDTO>();

        // choose as many exercises from the correct difficulty level as possible
        final var missingEasy = selectExercisesWithDifficulty(difficultyMap, DifficultyLevel.EASY, recommendedExercisePointDistribution[0], easyExercises, courseLearnerProfile);
        final var missingHard = selectExercisesWithDifficulty(difficultyMap, DifficultyLevel.HARD, recommendedExercisePointDistribution[2], hardExercises, courseLearnerProfile);

        // if there are not sufficiently many exercises per difficulty level, prefer medium difficulty
        // case 1: no medium exercises available/medium exercises missing: continue to fill with easy/hard exercises
        // case 2: medium exercises available: no medium exercises missing -> missing exercises must be easy/hard -> in both scenarios medium is the closest difficulty level
        double mediumExercisePoints = recommendedExercisePointDistribution[1] + missingEasy + missingHard;
        double numberOfMissingExercisePoints = selectExercisesWithDifficulty(difficultyMap, DifficultyLevel.MEDIUM, mediumExercisePoints, mediumExercises, courseLearnerProfile);

        // if there are still not sufficiently many medium exercises, choose easy difficulty
        // prefer easy to hard exercises to avoid student overload
        if (numberOfMissingExercisePoints > 0 && !difficultyMap.get(DifficultyLevel.EASY).isEmpty()) {
            numberOfMissingExercisePoints = selectExercisesWithDifficulty(difficultyMap, DifficultyLevel.EASY, numberOfMissingExercisePoints, easyExercises, courseLearnerProfile);
        }

        // fill remaining slots with hard difficulty
        if (numberOfMissingExercisePoints > 0 && !difficultyMap.get(DifficultyLevel.HARD).isEmpty()) {
            selectExercisesWithDifficulty(difficultyMap, DifficultyLevel.HARD, numberOfMissingExercisePoints, hardExercises, courseLearnerProfile);
        }

        addExercises(recommendedOrder, easyExercises);
        addExercises(recommendedOrder, mediumExercises);
        addExercises(recommendedOrder, hardExercises);
    }

    /**
     * Selects exercises of a given difficulty until the target points are met.
     * If the target cannot be met, it returns the remaining (positive) points.
     * If we overshoot, it returns a negative remainder.
     * <p>
     * Selection stops at the first exercise that is neither needed to reach the target
     * nor allowed by the learner's preference (HIGH/MEDIUM_HIGH "bonus" rules).
     * <p>
     * Side effects:
     * - Appends selected exercises to {@code selectedExercises}
     * - Removes the same exercises from {@code exercisesByDifficulty[difficulty]}
     */
    private static double selectExercisesWithDifficulty(Map<DifficultyLevel, List<RecommendableExerciseDTO>> exercisesByDifficulty, DifficultyLevel difficulty,
            double targetPointsForThisDifficulty, List<RecommendableExerciseDTO> selectedExercises, LearningPreferencesDTO learnerProfile) {

        // Always operate on the list for the requested difficulty (may be empty).
        final List<RecommendableExerciseDTO> availableAtThisDifficulty = exercisesByDifficulty.getOrDefault(difficulty, List.of());

        // Convert stored int to enum (falls back to MEDIUM if an unknown value appears).
        final PreferenceScale preference = toPreferenceScale(learnerProfile.aimForGradeOrBonus());

        // Running remainder of points we still aim to schedule for this difficulty.
        double remainingPointsToSchedule = targetPointsForThisDifficulty;

        // We accumulate here, and only mutate the source list after selection completes.
        final List<RecommendableExerciseDTO> picked = new ArrayList<>();

        for (RecommendableExerciseDTO exercise : availableAtThisDifficulty) {
            final double pointsBeforeThisExercise = remainingPointsToSchedule;
            remainingPointsToSchedule -= exercise.maxPoints();

            final boolean neededToReachTarget = pointsBeforeThisExercise >= 0;
            final boolean allowedByPreference = isEligibleByPreference(preference, exercise);

            if (neededToReachTarget || allowedByPreference) {
                picked.add(exercise);
            }
            else {
                // stop at the first "not needed and not allowed".
                break;
            }
        }

        // Apply side effects in a single step (avoids concurrent modification).
        selectedExercises.addAll(picked);
        // Remove from the *original* modifiable list if present.
        exercisesByDifficulty.getOrDefault(difficulty, new ArrayList<>()).removeAll(picked);

        return remainingPointsToSchedule; // positive = missing, negative = overshoot
    }

    /** Maps an int value from the profile to the enum, defaulting to MEDIUM if unknown. */
    private static PreferenceScale toPreferenceScale(int value) {
        for (PreferenceScale scale : PreferenceScale.values()) {
            if (scale.getValue() == value) {
                return scale;
            }
        }
        return PreferenceScale.MEDIUM;
    }

    /**
     * Preference-based "bonus acceptance" rule:
     * - HIGH: accept COMPLETELY and BONUS exercises even when the target is already exceeded
     * - MEDIUM_HIGH: accept COMPLETELY exercises even when the target is already exceeded
     * - Others: no extra acceptance (only accept while still needed)
     */
    private static boolean isEligibleByPreference(PreferenceScale preference, RecommendableExerciseDTO exercise) {
        return switch (preference) {
            case HIGH -> exercise.includedInOverallScore() == INCLUDED_COMPLETELY || exercise.includedInOverallScore() == INCLUDED_AS_BONUS;
            case MEDIUM_HIGH -> exercise.includedInOverallScore() == INCLUDED_COMPLETELY;
            default -> false;
        };
    }

    private static int getIncludeInOverallScoreWeight(IncludedInOverallScore includedInOverallScore) {
        return switch (includedInOverallScore) {
            case INCLUDED_COMPLETELY -> 0;
            case INCLUDED_AS_BONUS -> 1;
            case NOT_INCLUDED -> 2;
        };
    }

    /**
     * Creates a comparator that orders exercises based on the aim for grade or bonus, the link weight for the current competency and as a tiebreaker the lexicographic order of
     * the exercise title. The higher the aim for the grade bonus is, the higher this metric is weighted compared to the link weight.
     *
     * @param aimForGradeOrBonus the aim for grade or bonus
     * @return the comparator that orders the exercise based on the preference
     */
    private static Comparator<RecommendableExerciseDTO> getExerciseOrderComparator(int aimForGradeOrBonus) {
        Comparator<RecommendableExerciseDTO> exerciseComparator = Comparator.comparingDouble(exercise -> (COMPETENCY_LINK_WEIGHT_TO_GRADE_AIM_RATIO * exercise.weight())
                + aimForGradeOrBonus * getIncludeInOverallScoreWeight(exercise.includedInOverallScore()));
        exerciseComparator = exerciseComparator.reversed();

        exerciseComparator = exerciseComparator.thenComparing(exercise -> exercise.learningObject().name());
        return exerciseComparator;
    }

    /**
     * Computes the average confidence of all prior competencies.
     *
     * @param competency the competency for which the average prior confidence should be computed
     * @param state      the current state of the recommendation (containing the mapping for prior competencies)
     * @return the average confidence of all prior competencies
     */
    private static double computeCombinedPriorConfidence(CourseCompetency competency, RecommendationState state) {
        return state.clusters.get(competency.getId()).priors().stream().map(state.competencyIdMap::get).filter(Objects::nonNull).flatMap(c -> c.getUserProgress().stream())
                .mapToDouble(CompetencyProgress::getConfidence).sorted().average().orElse(1);
    }

    /**
     * Predicts the additionally needed exercise points required to master the given competency based on prior performance and current progress.
     * <p>
     * The following formulas are used predict the number of exercises required to master the competency:
     * <ul>
     * <li>Mastery >= MasteryThreshold</li>
     * <li>Mastery = Progress * Confidence {@link CompetencyProgressService#getMastery}</li>
     * <li>Progress = (#Exercises / # LearningObjects) * (AchievedPoints / TotalPoints) + #LectureUnits / #LearningObjects {@link CompetencyProgressService#calculateProgress}</li>
     * <li>Confidence ≈ 0.9 * weightedConfidence</li>
     * <li>RequiredPoints = AchievedPoints - CurrentScore</li>
     * </ul>
     * The formulas are substituted and solved for RequiredScore.
     *
     * @param currentPoints      the points already achieved for the competency
     * @param competency         the competency for which the prediction should be computed
     * @param weightedConfidence the weighted confidence of the current and prior competencies
     * @return the predicted number of exercise points required to master the given competency
     */
    private static double calculateNumberOfExercisePointsRequiredToMaster(double currentPoints, CompetencyLearningObjectsDTO competency, double weightedConfidence) {
        // we assume that the student may perform slightly worse than previously and dampen the confidence for the prediction process
        weightedConfidence *= 0.9;
        var exercises = competency.exercises();
        double maxPoints = exercises.stream().mapToDouble(RecommendableExerciseDTO::maxPoints).sum();
        double lectureUnits = competency.lectureUnits().size();
        double learningObjects = lectureUnits + exercises.size();
        double masteryThreshold = competency.competency().masteryThreshold();

        double neededProgress = masteryThreshold / weightedConfidence;
        double maxLectureUnitProgress = lectureUnits / learningObjects * 100;
        double exerciseWeight = exercises.size() / learningObjects;
        double neededTotalExercisePoints = (neededProgress - maxLectureUnitProgress) / exerciseWeight * (maxPoints / 100);

        double neededExercisePoints = neededTotalExercisePoints - currentPoints;
        // numerical edge case, can't happen for valid competencies
        return Math.max(neededExercisePoints, 0);
    }

    /**
     * Generates a map from difficulty level to a set of corresponding exercises.
     *
     * @param exercises the exercises that should be contained in the map
     * @return a map from difficulty level to a set of corresponding exercises
     */
    private static Map<DifficultyLevel, List<RecommendableExerciseDTO>> generateDifficultyLevelMap(List<RecommendableExerciseDTO> exercises) {
        Map<DifficultyLevel, List<RecommendableExerciseDTO>> difficultyLevelMap = new HashMap<>();
        for (var difficulty : DifficultyLevel.values()) {
            difficultyLevelMap.put(difficulty, new ArrayList<>());
        }

        exercises.forEach(exercise -> {
            var difficulty = exercise.difficulty();
            // if no difficulty is set, assume medium difficulty level
            if (difficulty == null) {
                difficulty = DifficultyLevel.MEDIUM;
            }
            difficultyLevelMap.get(difficulty).add(exercise);
        });

        return difficultyLevelMap;
    }

    /**
     * Computes the recommended amount of exercises per difficulty level.
     *
     * @param numberOfExercisePointsRequiredToMaster the minimum amount of exercise points that should be recommended
     * @param weightedConfidence                     the weighted confidence of the current and prior competencies
     * @return array containing the recommended number of exercises per difficulty level (easy to hard)
     */
    private static double[] getRecommendedExercisePointDistribution(double numberOfExercisePointsRequiredToMaster, double weightedConfidence) {
        final var distribution = getExerciseDifficultyDistribution(weightedConfidence);
        final var numberOfExercisePoints = new double[DifficultyLevel.values().length];
        for (int i = 0; i < numberOfExercisePoints.length; i++) {
            numberOfExercisePoints[i] = distribution[i] * numberOfExercisePointsRequiredToMaster;
        }
        return numberOfExercisePoints;
    }

    /**
     * Retrieves the corresponding distribution from the lookup table.
     *
     * @param weightedConfidence the weighted confidence of the current and prior competencies
     * @return array containing the distribution in percent per difficulty level (easy to hard)
     */
    private static double[] getExerciseDifficultyDistribution(double weightedConfidence) {
        int distributionIndex = (int) Math.round(weightedConfidence * (EXERCISE_DIFFICULTY_DISTRIBUTION_LUT.length - 1));
        return EXERCISE_DIFFICULTY_DISTRIBUTION_LUT[Math.clamp(distributionIndex, 0, EXERCISE_DIFFICULTY_DISTRIBUTION_LUT.length - 1)];
    }

    public record RecommendationState(Map<Long, CourseCompetency> competencyIdMap, List<Long> recommendedOrderOfCompetencies, Set<Long> masteredCompetencies,
            Map<Long, Double> competencyMastery, Map<Long, CompetencyCluster> clusters, Map<Long, ExerciseProgress> exerciseProgress) {
    }

    /**
     * Gets the recommended order of learning objects for a competency. The finished lecture units and exercises are at the beginning of the list.
     * After that all pending lecture units and exercises needed to master the competency are added.
     *
     * @param competencyId the id of the competency
     * @param user         the user for which the recommendation should be generated
     * @return the recommended order of learning objects
     */
    public List<LearningPathNavigationObjectDTO> getOrderOfLearningObjectsForCompetency(long competencyId, User user) {
        var competency = CompetencyLearningObjectsDTO.of(courseCompetencyRepository.findMasteryOfUserElseThrow(competencyId, user.getId()),
                competencyLectureUnitLinkRepository.findLinkedLectureUnits(competencyId, user.getId()), competencyExerciseLinkRepository.findLinkedExercises(competencyId));
        return orderLearningObjects(competency, courseLearnerProfileOf(user, competency.competency().courseId()), false, loadPriorConfidence(competencyId, user),
                learningObjectService.getExerciseProgress(competency, user)).stream().map(object -> object.toNavigationObject(false, competencyId)).toList();
    }

    /**
     * Reads the profile the user keeps for the course of a competency, defaulting to a neutral one where the user has
     * none yet.
     * <p>
     * Read here rather than through the account: hanging the profile off {@link User} made every account load fetch
     * one that almost no caller wants. A caller that examines several competencies reads it once and passes it in,
     * since the competencies of one navigation all belong to the same course.
     *
     * @param user     the user for which the recommendation should be generated
     * @param courseId the course of the competency
     * @return the profile that shapes the recommendation
     */
    private LearningPreferencesDTO courseLearnerProfileOf(User user, long courseId) {
        return courseLearnerProfileRepository.findPreferences(user.getId(), courseId).orElseGet(() -> new LearningPreferencesDTO(0, 0, 0));
    }

    /**
     * Navigation already loaded the learner's progress and completions in bulk. Preserve the rendering rule that only
     * direct prerequisites contribute and that missing confidence defaults to zero. A prerequisite outside this path
     * still needs a database read because its progress was not part of the snapshot.
     */
    List<RecommendedObject> getOrderOfLearningObjectsForCompetency(CourseCompetency competency, User user, LearningPreferencesDTO courseLearnerProfile, boolean repeatedTests,
            RecommendationState state) {
        var priors = state.clusters.get(competency.getId()).directPriorsOf(competency.getId());
        double confidence = state.competencyIdMap.keySet().containsAll(priors)
                ? priors.stream().map(state.competencyIdMap::get).flatMap(prior -> prior.getUserProgress().stream()).mapToDouble(CompetencyProgress::getConfidence).average()
                        .orElse(0)
                : loadPriorConfidence(competency.getId(), user);
        var learningObjects = CompetencyLearningObjectsDTO.of(competency, user);
        return orderLearningObjects(learningObjects, courseLearnerProfile, repeatedTests, confidence, exerciseProgress(learningObjects, user, state));
    }

    private double loadPriorConfidence(long competencyId, User user) {
        return competencyProgressRepository.findPriorConfidences(competencyId, user.getId()).stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    private ExerciseProgress exerciseProgress(CompetencyLearningObjectsDTO competency, User user, RecommendationState state) {
        return state.exerciseProgress.computeIfAbsent(competency.competency().competencyId(), ignored -> learningObjectService.getExerciseProgress(competency, user));
    }

    private List<RecommendedObject> orderLearningObjects(CompetencyLearningObjectsDTO competency, LearningPreferencesDTO courseLearnerProfile, boolean repeatedTests,
            double combinedPriorConfidence, ExerciseProgress progress) {
        double weightedConfidence = computeWeightedConfidence(combinedPriorConfidence, competency.competency());
        var completedLectureUnits = competency.lectureUnits().stream().filter(RecommendableUnitDTO::completed).map(RecommendableUnitDTO::learningObject);
        var completedExercises = competency.exercises().stream().filter(exercise -> progress.completedIds().contains(exercise.id())).map(RecommendableExerciseDTO::learningObject);
        var completed = Stream.concat(completedLectureUnits, completedExercises).map(object -> new RecommendedObject(object, true));
        var pending = getRecommendedOrderOfLearningObjects(courseLearnerProfile, competency, weightedConfidence, repeatedTests, () -> progress).stream()
                .map(object -> new RecommendedObject(object, false));
        return Stream.concat(completed, pending).toList();
    }

    /** Keep the completion decision from ordering when rendering the same object in navigation. */
    record RecommendedObject(LearningObjectDTO object, boolean completed) {

        LearningPathNavigationObjectDTO toNavigationObject(boolean repeatedTest, long competencyId) {
            return LearningPathNavigationObjectDTO.of(object, repeatedTest, completed, competencyId);
        }
    }

    /**
     * Computes the weighted confidence of a competency based on the progress of the user and the confidence of the prior competencies.
     * With a higher progress in the current competency, the confidence of the prior competencies is weighted less.
     *
     * @param combinedPriorConfidence the average confidence of all prior competencies
     * @param competency              the competency with the progress of the user
     * @return the weighted confidence of the competency
     */
    private static double computeWeightedConfidence(double combinedPriorConfidence, CompetencyMasteryDTO competency) {
        if (competency.progress() == null || competency.confidence() == null) {
            return combinedPriorConfidence;
        }
        return (competency.progress() * competency.confidence()) + (1 - competency.progress()) * combinedPriorConfidence;
    }
}
