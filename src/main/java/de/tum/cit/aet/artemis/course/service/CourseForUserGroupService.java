package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;

/**
 * Service for retrieving courses for a user based on their groups.
 */
@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseForUserGroupService {

    private final CourseRepository courseRepository;

    private final AuthorizationCheckService authCheckService;

    public CourseForUserGroupService(CourseRepository courseRepository, AuthorizationCheckService authCheckService) {
        this.courseRepository = courseRepository;
        this.authCheckService = authCheckService;
    }

    /**
     * Fetches a list of courses for a user based on their groups.
     *
     * @param user       the user for whom to retrieve courses
     * @param onlyActive whether to include only active courses (not finished)
     * @return a list of courses that the user is associated with
     */
    public List<CourseManagementDTO> getCoursesForTutors(User user, boolean onlyActive) {
        List<CourseManagementDTO> userCourses = courseRepository.findCoursesForAtLeastTutor(user.getId(), authCheckService.isCurrentUserAdminAccessEnabled());
        if (onlyActive) {
            // only include courses that have NOT been finished
            final var now = ZonedDateTime.now();
            userCourses = userCourses.stream().filter(course -> course.endDate().isAfter(now)).toList();
        }
        return userCourses;
    }
}
