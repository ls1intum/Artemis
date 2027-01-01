package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One row of the admin "upcoming exams and exercises" table: the exercise icon and title, the course it belongs to and
 * the two dates the table shows. The table links to the exercise and to its course, which is why both ids are reported.
 * <p>
 * The query behind it only selects course exercises, so the course is always the exercise's own course.
 *
 * @param id          the id of the exercise
 * @param type        the exercise discriminator the table picks its icon from
 * @param title       the title of the exercise
 * @param releaseDate the release date shown in the table
 * @param dueDate     the due date shown in the table, which the rows are ordered by
 * @param course      the course the exercise belongs to
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UpcomingExerciseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {
        "programming", "modeling", "quiz", "text", "file-upload" }) String type, @Nullable String title, @Nullable ZonedDateTime releaseDate,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ZonedDateTime dueDate, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UpcomingExerciseCourseDTO course){

    /**
     * The course of an upcoming exercise, reduced to what the table links to and renders.
     *
     * @param id    the id of the course
     * @param title the title of the course
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record UpcomingExerciseCourseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Nullable String title) {
    }

    /** Builds the nested course reference from the upcoming exercise query. */
    public UpcomingExerciseDTO(long id, Class<?> exerciseType, @Nullable String title, @Nullable ZonedDateTime releaseDate, ZonedDateTime dueDate, long courseId,
            @Nullable String courseTitle) {
        this(id, ExerciseType.getExerciseTypeFromClass(exerciseType).getValue(), title, releaseDate, dueDate, new UpcomingExerciseCourseDTO(courseId, courseTitle));
    }
}
