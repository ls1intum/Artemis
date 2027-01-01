package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/** Parent identifiers and the effective release date for deciding whether a user may open or complete a lecture unit. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitAccessDTO(long userId, @Nullable Long lectureId, @Nullable Long courseId, @Nullable ZonedDateTime releaseDate, boolean examExercise) {

    public boolean isVisibleToStudents() {
        return isVisibleToStudents(releaseDate, examExercise);
    }

    /** Follows {@link LectureUnit#isVisibleToStudents()}: a unit with an exercise is visible with its exercise, and an exam exercise never is. */
    static boolean isVisibleToStudents(@Nullable ZonedDateTime releaseDate, boolean examExercise) {
        return !examExercise && (releaseDate == null || releaseDate.isBefore(ZonedDateTime.now()));
    }
}
