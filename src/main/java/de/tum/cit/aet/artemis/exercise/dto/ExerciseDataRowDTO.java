package de.tum.cit.aet.artemis.exercise.dto;

import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * An exercise as one query reads it.
 *
 * @param course               the course of the exercise, directly or through its exam
 * @param exerciseGroupId      the id of the exercise group of an exam exercise, null for a course exercise
 * @param exerciseVariantGroup the variant group, without an id if there is none
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseDataRowDTO(ExerciseFieldsDTO fields, ExerciseCourseDTO course, @Nullable Long exerciseGroupId, ExerciseVariantGroupReferenceDTO exerciseVariantGroup) {

    /**
     * @param exerciseGroup the exercise group of an exam exercise with its exam, null for a course exercise
     * @param categories    the categories of the exercise, null if the response does not report them
     * @return the complete exercise
     */
    public ExerciseDataDTO toData(@Nullable ExerciseGroupContextDTO exerciseGroup, @Nullable Set<String> categories) {
        return new ExerciseDataDTO(fields, exerciseGroup == null ? course : null, exerciseGroup == null ? null : exerciseGroup.withCourse(course),
                exerciseVariantGroup.id() == null ? null : exerciseVariantGroup, categories);
    }
}
