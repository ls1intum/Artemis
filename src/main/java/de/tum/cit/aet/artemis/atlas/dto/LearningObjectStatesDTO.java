package de.tum.cit.aet.artemis.atlas.dto;

import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What a user has already done with the learning objects of a competency.
 *
 * @param completedLectureUnitIds the lecture units that the user has completed
 * @param assignedTeamIds         the teams of the user by exercise
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningObjectStatesDTO(Set<Long> completedLectureUnitIds, Map<Long, Long> assignedTeamIds) {
}
