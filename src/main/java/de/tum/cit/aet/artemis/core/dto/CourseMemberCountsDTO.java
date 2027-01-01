package de.tum.cit.aet.artemis.core.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * How many users have each role in one course. Deleted users do not count.
 *
 * @param students           the number of students
 * @param teachingAssistants the number of teaching assistants
 * @param editors            the number of editors
 * @param instructors        the number of instructors
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseMemberCountsDTO(long students, long teachingAssistants, long editors, long instructors) {
}
