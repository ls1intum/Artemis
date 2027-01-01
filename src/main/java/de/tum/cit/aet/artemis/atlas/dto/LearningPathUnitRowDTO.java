package de.tum.cit.aet.artemis.atlas.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Database projection of a lecture unit in the learning path of one user.
 *
 * @param weight         how much the lecture unit contributes to the competency
 * @param lectureEndDate the end of the lecture, which counts as a due date of the competency
 * @param completed      whether the user has completed the lecture unit
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningPathUnitRowDTO(long competencyId, double weight, long id, @Nullable String name, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime lectureEndDate,
        boolean completed) {

    public boolean isVisibleToStudents() {
        return releaseDate == null || releaseDate.isBefore(ZonedDateTime.now());
    }
}
