package de.tum.cit.aet.artemis.course.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseLinksDTO;
import de.tum.cit.aet.artemis.course.dto.SetPreviousCourseDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.course.service.CourseLinkService;

/**
 * REST controller for the links between courses: the series of a recurring course and the main course of a test course.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.COURSE_SETTINGS)
@RestController
@RequestMapping("api/course/")
public class CourseLinkResource {

    private static final Logger log = LoggerFactory.getLogger(CourseLinkResource.class);

    private final CourseLinkService courseLinkService;

    private final CourseRepository courseRepository;

    private final UserRepository userRepository;

    public CourseLinkResource(CourseLinkService courseLinkService, CourseRepository courseRepository, UserRepository userRepository) {
        this.courseLinkService = courseLinkService;
        this.courseRepository = courseRepository;
        this.userRepository = userRepository;
    }

    /**
     * GET /courses/:courseId/links : The links of a course to its series, its main course and its previous instance.
     *
     * @param courseId the id of the course
     * @return the ResponseEntity with status 200 (OK) and the links
     */
    @GetMapping("courses/{courseId}/links")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<CourseLinksDTO> getCourseLinks(@PathVariable long courseId) {
        log.debug("REST request to get the links of Course : {}", courseId);
        return ResponseEntity.ok(courseLinkService.getLinks(courseRepository.findByIdElseThrow(courseId)));
    }

    /**
     * PUT /courses/:courseId/previous-course : Makes the course an instance of the same recurring course as another course, or
     * takes it out of its series.
     *
     * @param courseId the id of the course that continues the previous course
     * @param newLinks the previous course, null to remove the course from its series
     * @return the ResponseEntity with status 200 (OK) and the links after the change
     */
    @PutMapping("courses/{courseId}/previous-course")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<CourseLinksDTO> setPreviousCourse(@PathVariable long courseId, @RequestBody SetPreviousCourseDTO newLinks) {
        log.debug("REST request to set the previous course of Course : {}", courseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        if (newLinks.previousCourseId() == null) {
            courseLinkService.removeFromSeries(course);
        }
        else {
            Course previous = courseRepository.findByIdElseThrow(newLinks.previousCourseId());
            courseLinkService.setPreviousCourse(course, previous, userRepository.getUserWithAuthorities());
        }
        return ResponseEntity.ok(courseLinkService.getLinks(courseRepository.findByIdElseThrow(courseId)));
    }
}
