package de.tum.cit.aet.artemis.programming.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/**
 * What the export of a programming exercise reads from it.
 *
 * @param details         its stored fields
 * @param relations       its collections, null for each one the export leaves out
 * @param courseShortName the short name of its course or the course of its exam, null if the course could not be resolved
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseExportDTO(ProgrammingExerciseDetailsDTO details, ProgrammingExerciseRelationsDTO relations, @Nullable String courseShortName) {

    /**
     * Reads the values of a loaded exercise. What is not loaded is left out.
     *
     * @param exercise the loaded exercise
     * @return its values
     */
    public static ProgrammingExerciseExportDTO of(ProgrammingExercise exercise) {
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        return new ProgrammingExerciseExportDTO(ProgrammingExerciseDetailsDTO.of(exercise), ProgrammingExerciseRelationsDTO.of(exercise),
                course == null ? null : course.getShortName());
    }

    /**
     * @return the id of the exercise
     */
    public Long id() {
        return details.id();
    }

    /**
     * @return the title of the exercise
     */
    public String title() {
        return details.title();
    }

    /**
     * @return the short name of the course, which the names of the exported files start with
     * @throws IllegalStateException if the course could not be resolved
     */
    public String courseShortNameElseThrow() {
        if (courseShortName == null) {
            throw new IllegalStateException("The course of programming exercise " + id() + " could not be resolved");
        }
        return courseShortName;
    }
}
