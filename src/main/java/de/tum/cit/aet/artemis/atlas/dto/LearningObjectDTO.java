package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO.LearningObjectType;

/**
 * The part of a lecture unit or an exercise that a learning path shows.
 *
 * @param visibleToStudents whether the learning object is released, otherwise the student must not see its name
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningObjectDTO(long id, LearningObjectType type, String name, boolean visibleToStudents) {
}
