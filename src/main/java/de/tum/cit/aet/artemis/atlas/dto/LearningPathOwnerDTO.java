package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Database projection of a learning path with its course and the user it belongs to.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningPathOwnerDTO(long id, int progress, long courseId, long userId, String userLogin) {
}
