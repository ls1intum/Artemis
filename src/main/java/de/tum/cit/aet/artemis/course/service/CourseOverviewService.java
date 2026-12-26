package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.dto.CourseManagementOverviewDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;

/**
 * Service for retrieving courses for the course management overview.
 */
@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseOverviewService {

    private final CourseRepository courseRepository;

    private final AuthorizationCheckService authCheckService;

    private final UserRepository userRepository;

    public CourseOverviewService(CourseRepository courseRepository, AuthorizationCheckService authCheckService, UserRepository userRepository) {
        this.courseRepository = courseRepository;
        this.authCheckService = authCheckService;
        this.userRepository = userRepository;
    }

    /**
     * @param onlyActive whether to restrict the result to courses that have not ended
     * @return courses visible to the current user on the management overview
     */
    public List<CourseManagementOverviewDTO> getAllCoursesForManagementOverview(boolean onlyActive) {
        return courseRepository.findForManagementOverview(userRepository.getUserIdElseThrow(), authCheckService.isCurrentUserAdminAccessEnabled(), onlyActive, ZonedDateTime.now());
    }
}
