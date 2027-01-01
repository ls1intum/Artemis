package de.tum.cit.aet.artemis.atlas.service.learningpath;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO.LearningObjectType;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationOverviewDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathOwnerDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPreferencesDTO;
import de.tum.cit.aet.artemis.atlas.dto.RecommendableCompetencyDTO;
import de.tum.cit.aet.artemis.atlas.service.LearningObjectService;
import de.tum.cit.aet.artemis.atlas.service.learningpath.LearningPathRecommendationService.RecommendationState;
import de.tum.cit.aet.artemis.atlas.service.profile.CourseLearnerProfileService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;

/**
 * Service for navigating through a learning path.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class LearningPathNavigationService {

    private final LearningPathRecommendationService learningPathRecommendationService;

    private final LearningObjectService learningObjectService;

    private final CourseLearnerProfileService courseLearnerProfileService;

    public LearningPathNavigationService(LearningPathRecommendationService learningPathRecommendationService, LearningObjectService learningObjectService,
            CourseLearnerProfileService courseLearnerProfileService) {
        this.learningPathRecommendationService = learningPathRecommendationService;
        this.learningObjectService = learningObjectService;
        this.courseLearnerProfileService = courseLearnerProfileService;
    }

    /**
     * Get the navigation for the given learning path. The current learning object is the next uncompleted learning object in the learning path. If all are completed, there is none
     * and the last completed one is the predecessor.
     *
     * @param learningPathWithCompetencies the learning path
     * @return the navigation
     */
    public LearningPathNavigationDTO getNavigation(LearningPathWithCompetencies learningPathWithCompetencies) {
        LearningPathOwnerDTO learningPath = learningPathWithCompetencies.learningPath();
        LearningPreferencesDTO courseLearnerProfile = courseLearnerProfileOf(learningPath);
        RecommendationState recommendationState = learningPathRecommendationService.getRecommendedOrderOfNotMasteredCompetencies(learningPathWithCompetencies.competencies());
        List<RecommendableCompetencyDTO> competenciesForRepeatedTests = learningPathRecommendationService.determineCompetenciesForRepeatedTests(recommendationState,
                courseLearnerProfile);

        LearningPathNavigationObjectDTO currentLearningObject = learningPathRecommendationService.findLearningObject(learningPath.userId(),
                learningPathWithCompetencies.competencies(), courseLearnerProfile, recommendationState, competenciesForRepeatedTests, null);
        return getNavigationRelativeToLearningObject(learningPathWithCompetencies, courseLearnerProfile, recommendationState, competenciesForRepeatedTests, currentLearningObject);
    }

    /**
     * Get the navigation for the given learning path relative to a given learning object.
     *
     * @param learningPathWithCompetencies the learning path
     * @param learningObjectId             the id of the relative learning object
     * @param learningObjectType           the type of the relative learning object
     * @param competencyId                 the id of the competency of the relative learning object
     * @param repeatedTest                 whether the relative learning object is part of a repeated test
     * @return the navigation
     */
    public LearningPathNavigationDTO getNavigationRelativeToLearningObject(LearningPathWithCompetencies learningPathWithCompetencies, long learningObjectId,
            LearningObjectType learningObjectType, long competencyId, boolean repeatedTest) {
        LearningPathOwnerDTO learningPath = learningPathWithCompetencies.learningPath();
        LearningPreferencesDTO courseLearnerProfile = courseLearnerProfileOf(learningPath);
        RecommendationState recommendationState = learningPathRecommendationService.getRecommendedOrderOfNotMasteredCompetencies(learningPathWithCompetencies.competencies());
        List<RecommendableCompetencyDTO> competenciesForRepeatedTests = learningPathRecommendationService.determineCompetenciesForRepeatedTests(recommendationState,
                courseLearnerProfile);

        RecommendableCompetencyDTO currentCompetency = recommendationState.competencyIdMap().get(competencyId);
        if (currentCompetency == null) {
            throw new BadRequestAlertException("The competency is not part of the learning path", "learningPath", "competencyNotInLearningPath");
        }
        var learningObjects = currentCompetency.learningObjects();
        LearningPathNavigationObjectDTO currentLearningObject = switch (learningObjectType) {
            case LECTURE -> learningObjects.lectureUnits().stream().filter(unit -> unit.learningObject().id() == learningObjectId).findAny()
                    .map(unit -> LearningPathNavigationObjectDTO.of(unit.learningObject(), repeatedTest, unit.completed(), competencyId)).orElse(null);
            case EXERCISE -> learningObjects.exercises().stream().filter(exercise -> exercise.id() == learningObjectId).findAny().map(exercise -> LearningPathNavigationObjectDTO
                    .of(exercise.learningObject(), repeatedTest, learningObjectService.isCompletedByUser(exercise, learningPath.userId()), competencyId)).orElse(null);
        };
        return getNavigationRelativeToLearningObject(learningPathWithCompetencies, courseLearnerProfile, recommendationState, competenciesForRepeatedTests, currentLearningObject);
    }

    /**
     * Get the navigation for the given learning path relative to a given learning object.
     *
     * @param learningPathWithCompetencies the learning path
     * @param courseLearnerProfile         the profile the user keeps for the course, read once for the whole navigation
     * @param recommendationState          the current state of the recommendation system
     * @param competenciesForRepeatedTests the competencies that should be repeated
     * @param currentLearningObject        the current learning object the navigation should be relative to
     * @return the navigation
     */
    private LearningPathNavigationDTO getNavigationRelativeToLearningObject(LearningPathWithCompetencies learningPathWithCompetencies, LearningPreferencesDTO courseLearnerProfile,
            RecommendationState recommendationState, List<RecommendableCompetencyDTO> competenciesForRepeatedTests, LearningPathNavigationObjectDTO currentLearningObject) {
        LearningPathOwnerDTO learningPath = learningPathWithCompetencies.learningPath();
        LearningPathNavigationObjectDTO previousLearningObject = learningPathRecommendationService.findPreviousLearningObject(learningPath.userId(),
                learningPathWithCompetencies.competencies(), courseLearnerProfile, recommendationState, currentLearningObject);
        LearningPathNavigationObjectDTO nextLearningObject = learningPathRecommendationService.findLearningObject(learningPath.userId(),
                learningPathWithCompetencies.competencies(), courseLearnerProfile, recommendationState, competenciesForRepeatedTests, currentLearningObject);

        return new LearningPathNavigationDTO(previousLearningObject, currentLearningObject, nextLearningObject, learningPath.progress());
    }

    /**
     * Get the navigation overview for the given learning path.
     *
     * @param learningPathWithCompetencies the learning path
     * @return the navigation overview
     */
    public LearningPathNavigationOverviewDTO getNavigationOverview(LearningPathWithCompetencies learningPathWithCompetencies) {
        long userId = learningPathWithCompetencies.learningPath().userId();
        LearningPreferencesDTO courseLearnerProfile = courseLearnerProfileOf(learningPathWithCompetencies.learningPath());
        RecommendationState recommendationState = learningPathRecommendationService.getRecommendedOrderOfAllCompetencies(learningPathWithCompetencies.competencies());
        var learningObjects = recommendationState.recommendedOrderOfCompetencies().stream().map(competencyId -> recommendationState.competencyIdMap().get(competencyId))
                .flatMap(
                        competency -> learningPathRecommendationService.getOrderOfLearningObjectsForCompetency(competency, userId, courseLearnerProfile, false, recommendationState)
                                .stream().map(learningObject -> learningObject.toNavigationObject(false, competency.id())))
                .toList();
        return new LearningPathNavigationOverviewDTO(learningObjects);
    }

    /**
     * Use the default preferences for paths that predate course profiles.
     *
     * @param learningPath the learning path being navigated
     * @return the preferences that shape the recommendation
     */
    private LearningPreferencesDTO courseLearnerProfileOf(LearningPathOwnerDTO learningPath) {
        return courseLearnerProfileService.preferencesForNavigation(learningPath.courseId(), learningPath.userId());
    }
}
