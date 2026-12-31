package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for a learning navigation object.
 *
 * @param id        the id of the learning object
 * @param completed whether the learning object is completed
 * @param name      the name of the learning object
 * @param type      the type of the learning object
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningPathNavigationObjectDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean completed,
        String name, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long competencyId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LearningObjectType type,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean repeatedTest, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean unreleased) {

    /**
     * Create a navigation object DTO from a learning object.
     *
     * @param learningObject the learning object
     * @param completed      whether the learning object is completed by the user
     * @return the navigation object DTO
     */
    public static LearningPathNavigationObjectDTO of(LearningObject learningObject, boolean repeatedTest, boolean completed, long competencyId) {
        return of(LearningObjectDTO.of(learningObject), repeatedTest, completed, competencyId);
    }

    /**
     * Create a navigation object DTO from the displayed part of a learning object.
     *
     * @param learningObject the learning object
     * @param repeatedTest   whether the learning object is part of a repeated test
     * @param completed      whether the learning object is completed by the user
     * @param competencyId   the competency to which the learning object belongs in the navigation
     * @return the navigation object DTO, without the name if the learning object is not released
     */
    public static LearningPathNavigationObjectDTO of(LearningObjectDTO learningObject, boolean repeatedTest, boolean completed, long competencyId) {
        boolean unreleased = !learningObject.visibleToStudents();
        String name = unreleased ? "" : learningObject.name();
        return new LearningPathNavigationObjectDTO(learningObject.id(), completed, name, competencyId, learningObject.type(), repeatedTest, unreleased);
    }

    public enum LearningObjectType {
        LECTURE, EXERCISE
    }

    /**
     * Check if this dto represents the given learning object in the given competency.
     *
     * @param learningObject    the learning object to compare to
     * @param otherCompetencyId the competency to compare to
     * @return whether the learning object is equal
     */
    public boolean equalsLearningObject(LearningObjectDTO learningObject, long otherCompetencyId) {
        return id == learningObject.id() && type == learningObject.type() && competencyId == otherCompetencyId;
    }
}
