package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.CourseRequestStatus;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseRequestDTO(Long id, String title, String shortName, String semester, ZonedDateTime startDate, ZonedDateTime endDate, boolean testCourse, boolean gradeRelevant,
        boolean additionalTestCourse, String reason, CourseRequestStatus status, ZonedDateTime createdDate, ZonedDateTime processedDate, String decisionReason,
        CourseRequestRequesterDTO requester, Long createdCourseId, Long previousCourseId, Integer instructorCourseCount, List<CourseRequestInstructorCourseDTO> instructorCourses) {
}
