package de.tum.cit.aet.artemis.atlas.dto.practice;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What practice question selection needs to know about a competency of a course, independent of the student.
 *
 * @param competencyId                   the ID of the competency
 * @param masteryThreshold               the mastery the competency requires, from 0 to 100
 * @param softDueDate                    the soft due date of the competency, if any
 * @param earliestLectureUnitReleaseDate the earliest release date of the linked lecture units that have one
 * @param lectureUnitsWithoutReleaseDate the number of linked lecture units without a release date
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeCompetencyInfoDTO(long competencyId, int masteryThreshold, @Nullable ZonedDateTime softDueDate, @Nullable ZonedDateTime earliestLectureUnitReleaseDate,
        @Nullable Long lectureUnitsWithoutReleaseDate) {
}
