package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.dto.CourseRefDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;

/** One row per category for the text and modeling exercise tables. An uncategorized exercise has one row with a null category. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseExerciseListRowDTO(Long id, String title, String shortName, ZonedDateTime releaseDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Double maxPoints,
        Double bonusPoints, IncludedInOverallScore includedInOverallScore, Boolean presentationScoreEnabled, ExerciseMode mode, Long courseId, String courseTitle,
        String courseShortName, String courseColor, @Nullable DiagramType diagramType, @Nullable String category) {

    /** @return the course reference shown in the exercise list */
    public CourseRefDTO course() {
        return new CourseRefDTO(courseId, courseTitle, courseShortName, courseColor);
    }

    /**
     * @param rows   the projected rows for one course
     * @param mapper builds a list item from the common fields and its complete category set
     * @param <T>    the list item type
     * @return one item per exercise in encounter order
     */
    public static <T> List<T> mapWithCategories(List<CourseExerciseListRowDTO> rows, BiFunction<CourseExerciseListRowDTO, Set<String>, T> mapper) {
        var grouped = rows.stream().collect(Collectors.groupingBy(CourseExerciseListRowDTO::id, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        return grouped.values().stream()
                .map(group -> mapper.apply(group.getFirst(), group.stream().map(CourseExerciseListRowDTO::category).filter(Objects::nonNull).collect(Collectors.toSet()))).toList();
    }
}
