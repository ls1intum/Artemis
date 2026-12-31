package de.tum.cit.aet.artemis.atlas.service.profile;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.profile.CourseLearnerProfile;
import de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile;
import de.tum.cit.aet.artemis.atlas.dto.LearningPreferencesDTO;
import de.tum.cit.aet.artemis.atlas.repository.CourseLearnerProfileRepository;
import de.tum.cit.aet.artemis.atlas.repository.LearnerProfileRepository;
import de.tum.cit.aet.artemis.course.domain.Course;

@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class CourseLearnerProfileService {

    private final CourseLearnerProfileRepository courseLearnerProfileRepository;

    private final LearnerProfileRepository learnerProfileRepository;

    private final LearnerProfileService learnerProfileService;

    public CourseLearnerProfileService(CourseLearnerProfileRepository courseLearnerProfileRepository, LearnerProfileRepository learnerProfileRepository,
            LearnerProfileService learnerProfileService) {
        this.courseLearnerProfileRepository = courseLearnerProfileRepository;
        this.learnerProfileRepository = learnerProfileRepository;
        this.learnerProfileService = learnerProfileService;
    }

    /**
     * Create a course learner profile for a user and saves it in the database
     * If a profile already exists for this user and course, it returns the existing profile.
     *
     * @param course the course for which the profile is created
     * @param user   the user for which the profile is created
     * @return Saved CourseLearnerProfile
     */
    public CourseLearnerProfile createCourseLearnerProfile(Course course, User user) {

        // Check if a profile already exists for this user and course
        Optional<CourseLearnerProfile> existingProfile = courseLearnerProfileRepository.findByUserIdAndCourseId(user.getId(), course.getId());
        if (existingProfile.isPresent()) {
            return existingProfile.get();
        }

        // Ask the database rather than the association: User#learnerProfile is lazy, so a user loaded without it looks
        // profile-less even when a profile exists, and creating a second one leaves the first reachable from nowhere.
        var learnerProfile = learnerProfileService.getOrCreateLearnerProfile(user);

        return courseLearnerProfileRepository.save(newCourseProfile(course, learnerProfile));
    }

    /**
     * Get the preferences for the recommendation rules, which are the default ones if the user has no profile for the course.
     *
     * @param course course being navigated
     * @param user   learning path owner
     * @return preferences for the recommendation rules
     */
    public LearningPreferencesDTO preferencesForNavigation(Course course, User user) {
        return courseLearnerProfileRepository.findPreferences(user.getId(), course.getId()).orElse(LearningPreferencesDTO.DEFAULT);
    }

    private static CourseLearnerProfile newCourseProfile(Course course, LearnerProfile learnerProfile) {
        var courseProfile = new CourseLearnerProfile();
        courseProfile.setCourse(course);

        courseProfile.setAimForGradeOrBonus(CourseLearnerProfile.DEFAULT_PROFILE_VALUE);
        courseProfile.setRepetitionIntensity(CourseLearnerProfile.DEFAULT_PROFILE_VALUE);
        courseProfile.setTimeInvestment(CourseLearnerProfile.DEFAULT_PROFILE_VALUE);

        courseProfile.setLearnerProfile(learnerProfile);

        return courseProfile;
    }

    /**
     * Create course learner profiles for a set of users and saves them in the database.
     *
     * @param course the course for which the profiles are created
     * @param users  the enrolled users
     */
    public void createCourseLearnerProfiles(Course course, Set<User> users) {
        if (users.isEmpty()) {
            return;
        }
        var existing = courseLearnerProfileRepository.findProfileUserIds(course.getId());
        var missing = users.stream().filter(user -> !existing.contains(user.getId())).collect(Collectors.toSet());
        if (missing.isEmpty()) {
            return;
        }
        var profiles = learnerProfileRepository.findAllByUserIn(missing).stream().collect(Collectors.toMap(profile -> profile.getUser().getId(), profile -> profile));
        var courseProfiles = missing.stream().map(user -> {
            var profile = profiles.get(user.getId());
            return newCourseProfile(course, profile != null ? profile : learnerProfileService.createMissingProfile(user));
        }).toList();
        courseLearnerProfileRepository.saveAll(courseProfiles);
    }

    /**
     * Delete a course learner profile for a user
     *
     * @param course the course for which the profile is deleted
     * @param user   the user for which the profile is deleted
     */
    public void deleteCourseLearnerProfile(Course course, User user) {
        courseLearnerProfileRepository.deleteByCourseAndUser(course, user);
    }

    /**
     * Delete all course learner profiles for a course
     *
     * @param course the course for which the profiles are deleted
     */
    public void deleteAllForCourse(Course course) {
        courseLearnerProfileRepository.deleteAllByCourse(course);
    }
}
