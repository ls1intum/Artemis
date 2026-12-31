package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO.LearningObjectType;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * The part of a lecture unit or an exercise that a learning path shows.
 *
 * @param visibleToStudents whether the learning object is released, otherwise the student must not see its name
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningObjectDTO(long id, LearningObjectType type, String name, boolean visibleToStudents) {

    /**
     * @param learningObject the lecture unit or exercise
     * @return the part of it that a learning path shows
     */
    public static LearningObjectDTO of(LearningObject learningObject) {
        return switch (learningObject) {
            case LectureUnit lectureUnit -> new LearningObjectDTO(lectureUnit.getId(), LearningObjectType.LECTURE, lectureUnit.getName(), lectureUnit.isVisibleToStudents());
            case Exercise exercise -> new LearningObjectDTO(exercise.getId(), LearningObjectType.EXERCISE, exercise.getTitle(), exercise.isVisibleToStudents());
            default -> throw new IllegalArgumentException("Learning object must be either LectureUnit or Exercise");
        };
    }
}
