package de.tum.cit.aet.artemis.atlas.service.learningpath;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.LearningPath;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO.LearningObjectType;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationOverviewDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPreferencesDTO;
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
        LearningPath learningPath = learningPathWithCompetencies.learningPath();
        LearningPreferencesDTO courseLearnerProfile = courseLearnerProfileOf(learningPath);
        RecommendationState recommendationState = learningPathRecommendationService.getRecommendedOrderOfNotMasteredCompetencies(learningPathWithCompetencies.competencies());
        List<CourseCompetency> competenciesForRepeatedTests = learningPathRecommendationService.determineCompetenciesForRepeatedTests(recommendationState, courseLearnerProfile);

        LearningPathNavigationObjectDTO currentLearningObject = learningPathRecommendationService.findLearningObject(learningPath.getUser(),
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
        LearningPath learningPath = learningPathWithCompetencies.learningPath();
        LearningPreferencesDTO courseLearnerProfile = courseLearnerProfileOf(learningPath);
        RecommendationState recommendationState = learningPathRecommendationService.getRecommendedOrderOfNotMasteredCompetencies(learningPathWithCompetencies.competencies());
        List<CourseCompetency> competenciesForRepeatedTests = learningPathRecommendationService.determineCompetenciesForRepeatedTests(recommendationState, courseLearnerProfile);

        CourseCompetency currentCompetency = recommendationState.competencyIdMap().get(competencyId);
        if (currentCompetency == null) {
            throw new BadRequestAlertException("The competency is not part of the learning path", "learningPath", "competencyNotInLearningPath");
        }
        LearningObject currentLearningObject = switch (learningObjectType) {
            case LECTURE -> currentCompetency.getLectureUnitLinks().stream().map(CompetencyLectureUnitLink::getLectureUnit)
                    .filter(lectureUnit -> lectureUnit.getId() == learningObjectId).findAny().orElse(null);
            case EXERCISE -> currentCompetency.getExerciseLinks().stream().map(CompetencyExerciseLink::getExercise).filter(exercise -> exercise.getId() == learningObjectId)
                    .findAny().orElse(null);
        };

        return getNavigationRelativeToLearningObject(learningPathWithCompetencies, courseLearnerProfile, recommendationState, competenciesForRepeatedTests,
                createLearningPathNavigationObjectDTO(currentLearningObject, repeatedTest, learningPath.getUser(), currentCompetency));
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
            RecommendationState recommendationState, List<CourseCompetency> competenciesForRepeatedTests, LearningPathNavigationObjectDTO currentLearningObject) {
        LearningPath learningPath = learningPathWithCompetencies.learningPath();
        LearningPathNavigationObjectDTO previousLearningObject = learningPathRecommendationService.findPreviousLearningObject(learningPath.getUser(),
                learningPathWithCompetencies.competencies(), courseLearnerProfile, recommendationState, currentLearningObject);
        LearningPathNavigationObjectDTO nextLearningObject = learningPathRecommendationService.findLearningObject(learningPath.getUser(),
                learningPathWithCompetencies.competencies(), courseLearnerProfile, recommendationState, competenciesForRepeatedTests, currentLearningObject);

        return new LearningPathNavigationDTO(previousLearningObject, currentLearningObject, nextLearningObject, learningPath.getProgress());
    }

    /**
     * Get the navigation overview for the given learning path.
     *
     * @param learningPathWithCompetencies the learning path
     * @return the navigation overview
     */
    public LearningPathNavigationOverviewDTO getNavigationOverview(LearningPathWithCompetencies learningPathWithCompetencies) {
        var learningPathUser = learningPathWithCompetencies.learningPath().getUser();
        LearningPreferencesDTO courseLearnerProfile = courseLearnerProfileOf(learningPathWithCompetencies.learningPath());
        RecommendationState recommendationState = learningPathRecommendationService.getRecommendedOrderOfAllCompetencies(learningPathWithCompetencies.competencies());
        var learningObjects = recommendationState.recommendedOrderOfCompetencies().stream().map(competencyId -> recommendationState.competencyIdMap().get(competencyId))
                .flatMap(competency -> learningPathRecommendationService
                        .getOrderOfLearningObjectsForCompetency(competency, learningPathUser, courseLearnerProfile, false, recommendationState).stream()
                        .map(learningObject -> learningObject.toNavigationObject(false, competency.getId())))
                .toList();
        return new LearningPathNavigationOverviewDTO(learningObjects);
    }

    /**
     * Reuse the existing profile, creating one only for paths that predate course profiles.
     *
     * @param learningPath the learning path being navigated
     * @return the profile that shapes the recommendation
     */
    private LearningPreferencesDTO courseLearnerProfileOf(LearningPath learningPath) {
        return courseLearnerProfileService.preferencesForNavigation(learningPath.getCourse(), learningPath.getUser());
    }

    private LearningPathNavigationObjectDTO createLearningPathNavigationObjectDTO(LearningObject learningObject, boolean repeatedTest, User user, CourseCompetency competency) {
        if (learningObject == null) {
            return null;
        }

        return LearningPathNavigationObjectDTO.of(learningObject, repeatedTest, learningObjectService.isCompletedByUser(learningObject, user), competency.getId());
    }
}
