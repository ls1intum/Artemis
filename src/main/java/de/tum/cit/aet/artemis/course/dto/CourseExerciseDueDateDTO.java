package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDueDateRowDTO;

/** Exercise fields used by the lecture PDF date-box. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseExerciseDueDateDTO(long id, ExerciseType type, String title, ZonedDateTime dueDate, @Nullable Set<String> categories) {

    /**
     * Collects the categories for each released exercise, including exercises without categories.
     *
     * @param rows the projected exercises and categories
     * @return one entry per exercise
     */
    public static Set<CourseExerciseDueDateDTO> fromRows(List<ExerciseDueDateRowDTO> rows) {
        Map<Long, CourseExerciseDueDateDTO> exercises = new HashMap<>();
        for (var row : rows) {
            var exercise = exercises.computeIfAbsent(row.id(), id -> new CourseExerciseDueDateDTO(id, row.exerciseType(), row.title(), row.dueDate(), new HashSet<>()));
            if (row.category() != null) {
                exercise.categories().add(row.category());
            }
        }
        return new HashSet<>(exercises.values());
    }
}
