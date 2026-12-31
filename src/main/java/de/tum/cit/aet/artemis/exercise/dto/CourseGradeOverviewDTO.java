package de.tum.cit.aet.artemis.exercise.dto;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO.StudentCoursePointsDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Inputs for the course scores page. Student details are sent once, independent of the number of exercises.
 *
 * @param gradeScores        grades in the same order as the detailed response, including ties
 * @param students           students with at least one grade
 * @param studentPoints      credited totals by student id, including presentation points, variant caps and plagiarism verdicts
 * @param featureBonusPoints separately awarded feature points by student id, which are not part of the credited totals
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseGradeOverviewDTO(List<CourseGradeOverviewRowDTO> gradeScores, Collection<StudentDTO> students, Map<Long, StudentCoursePointsDTO> studentPoints,
        Map<Long, Double> featureBonusPoints) {

    /**
     * The page already knows each exercise's type and only receives rated grades.
     *
     * @param userId            student identifier
     * @param exerciseId        exercise identifier
     * @param score             score in percent
     * @param presentationScore presentation score on the first row for this student and participation, if recorded
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CourseGradeOverviewRowDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long userId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long exerciseId,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double score, @Nullable Double presentationScore) {
    }

    /**
     * Projects the filtered grades without merging participations that have the same visible fields.
     *
     * @param information detailed grades and student roster
     * @return the fields required for statistics and exports
     */
    public static CourseGradeOverviewDTO of(CourseGradeInformationDTO information) {
        // Tied results share a presentation, but each team member must receive it. The client cannot distinguish participations after projection.
        var presentations = new HashSet<Map.Entry<Long, Long>>();
        var grades = new ArrayList<CourseGradeOverviewRowDTO>(information.gradeScores().size());
        for (var grade : information.gradeScores()) {
            var presentationScore = grade.presentationScore();
            if (presentationScore != null && !presentations.add(Map.entry(grade.userId(), grade.participationId()))) {
                presentationScore = null;
            }
            grades.add(new CourseGradeOverviewRowDTO(grade.userId(), grade.exerciseId(), grade.score(), presentationScore));
        }
        return new CourseGradeOverviewDTO(grades, information.students(), information.studentPoints(), information.featureBonusPoints());
    }
}
