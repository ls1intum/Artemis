package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.course.domain.CourseRequestStatus;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseRequestDTO(Long id, String title, String shortName, String semester, ZonedDateTime startDate, ZonedDateTime endDate, boolean testCourse, boolean gradeRelevant,
        boolean additionalTestCourse, String reason, CourseRequestStatus status, ZonedDateTime createdDate, ZonedDateTime processedDate, String decisionReason,
        CourseRequestRequesterDTO requester, Long createdCourseId, Long previousCourseId, Integer instructorCourseCount, List<CourseRequestInstructorCourseDTO> instructorCourses) {

    /**
     * Used by the queries of the course requests. The instructor courses of the requester are read separately, see {@link #withInstructorCourses}.
     */
    public CourseRequestDTO(Long id, String title, String shortName, String semester, ZonedDateTime startDate, ZonedDateTime endDate, boolean testCourse, boolean gradeRelevant,
            boolean additionalTestCourse, String reason, CourseRequestStatus status, ZonedDateTime createdDate, ZonedDateTime processedDate, String decisionReason,
            Long createdCourseId, Long previousCourseId, Long requesterId, String requesterLogin, String requesterFirstName, String requesterLastName, String requesterEmail) {
        this(id, title, shortName, semester, startDate, endDate, testCourse, gradeRelevant, additionalTestCourse, reason, status, createdDate, processedDate, decisionReason,
                new CourseRequestRequesterDTO(requesterId, requesterLogin, User.displayName(requesterFirstName, requesterLastName, requesterLogin), requesterEmail),
                createdCourseId, previousCourseId, null, null);
    }

    /**
     * Adds the courses in which the requester is an instructor. The count shown next to the list is the size of this list, so the two cannot disagree.
     *
     * @param courses the instructor courses of the requester
     * @return the course request with these courses
     */
    public CourseRequestDTO withInstructorCourses(List<CourseRequestInstructorCourseDTO> courses) {
        return new CourseRequestDTO(id, title, shortName, semester, startDate, endDate, testCourse, gradeRelevant, additionalTestCourse, reason, status, createdDate, processedDate,
                decisionReason, requester, createdCourseId, previousCourseId, courses.size(), courses);
    }
}
