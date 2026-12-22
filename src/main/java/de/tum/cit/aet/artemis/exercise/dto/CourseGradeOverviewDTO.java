package de.tum.cit.aet.artemis.exercise.dto;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO.StudentCoursePointsDTO;

/**
 * Inputs for the course scores page. Student details are sent once, independent of the number of exercises.
 *
 * @param gradeScores   grades in the same order as the detailed response, including ties
 * @param students      students with at least one grade
 * @param studentPoints credited totals by student id, including presentation points, variant caps and plagiarism verdicts
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseGradeOverviewDTO(List<CourseGradeOverviewRowDTO> gradeScores, Collection<StudentDTO> students, Map<Long, StudentCoursePointsDTO> studentPoints) {

    /**
     * The page already knows each exercise's type and only receives rated grades.
     *
     * @param userId            student identifier
     * @param exerciseId        exercise identifier
     * @param score             score in percent
     * @param presentationScore presentation score, when recorded
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CourseGradeOverviewRowDTO(long userId, long exerciseId, double score, @Nullable Double presentationScore) {
    }

    /**
     * Projects the filtered grades without merging participations that have the same visible fields.
     *
     * @param information detailed grades and student roster
     * @return the fields required for statistics and exports
     */
    public static CourseGradeOverviewDTO of(CourseGradeInformationDTO information) {
        var grades = information.gradeScores().stream().map(grade -> new CourseGradeOverviewRowDTO(grade.userId(), grade.exerciseId(), grade.score(), grade.presentationScore()))
                .toList();
        return new CourseGradeOverviewDTO(grades, information.students(), information.studentPoints());
    }
}
