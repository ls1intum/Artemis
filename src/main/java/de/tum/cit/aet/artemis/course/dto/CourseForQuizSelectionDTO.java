package de.tum.cit.aet.artemis.course.dto;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A course and its quiz-exercise references for the existing-question selector.
 *
 * @param id        the course identifier
 * @param title     the course title
 * @param exercises the initialized quiz-exercise references
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseForQuizSelectionDTO(long id, String title, Set<CourseQuizExerciseReferenceDTO> exercises) {

    /**
     * Groups the available quizzes by course.
     *
     * @param rows authorized course and quiz references
     * @return one entry per course with its quizzes
     */
    public static List<CourseForQuizSelectionDTO> fromRows(List<CourseQuizRowDTO> rows) {
        Map<Long, CourseForQuizSelectionDTO> courses = new LinkedHashMap<>();
        for (var row : rows) {
            var course = courses.computeIfAbsent(row.courseId(), id -> new CourseForQuizSelectionDTO(id, row.courseTitle(), new HashSet<>()));
            course.exercises().add(new CourseQuizExerciseReferenceDTO(row.exerciseId(), row.exerciseTitle(), row.shortName()));
        }
        return List.copyOf(courses.values());
    }
}
