package de.tum.cit.aet.artemis.modeling.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRefDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.CourseExerciseListRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseFieldsDTO;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Thin read DTO for listing {@link ModelingExercise} instances (course/exercise list and the cross-course import search).
 * Omits participations and other heavy associations, but carries a light {@code course} reference (id + title) so the
 * client's {@code courseTitle} pipe can render the course column, and a nested {@code exerciseGroup} for exam exercises
 * so the import search table can show the exam-question marker (it checks {@code exercise.exerciseGroup}).
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ModelingExerciseListItemDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title, String shortName, String type, ExerciseType exerciseType,
        DiagramType diagramType, ZonedDateTime releaseDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Double maxPoints, Double bonusPoints,
        IncludedInOverallScore includedInOverallScore, Boolean presentationScoreEnabled, Boolean teamMode, Set<String> categories, List<GradingCriterionDTO> gradingCriteria,
        Long courseId, CourseRefDTO course, Long examId, String examTitle, ModelingExerciseExamGroupDTO exerciseGroup) implements Serializable {

    /**
     * @param row        the exercise and its course
     * @param categories all categories of the exercise
     * @return the course management list item
     */
    public static ModelingExerciseListItemDTO forCourse(CourseExerciseListRowDTO row, Set<String> categories) {
        var type = ExerciseType.MODELING;
        return new ModelingExerciseListItemDTO(row.id(), row.title(), row.shortName(), type.getValue(), type, row.diagramType(), row.releaseDate(), row.dueDate(),
                row.assessmentDueDate(), row.maxPoints(), row.bonusPoints(), row.includedInOverallScore(), row.presentationScoreEnabled(), row.mode() == ExerciseMode.TEAM,
                categories, null, row.courseId(), row.course(), null, null, null);
    }

    /**
     * Creates a {@link ModelingExerciseListItemDTO} for a search result, which reports neither categories nor grading criteria.
     *
     * @param exercise the exercise that was found
     * @return the corresponding DTO
     */
    public static ModelingExerciseListItemDTO forSearch(ExerciseDataDTO exercise) {
        ExerciseFieldsDTO fields = exercise.fields();
        Long courseId = null;
        Long examId = null;
        String examTitle = null;
        // The cross-course import search table marks exam exercises by the presence of exercise.exerciseGroup.
        ModelingExerciseExamGroupDTO exerciseGroup = null;
        if (exercise.isExamExercise()) {
            exerciseGroup = ModelingExerciseExamGroupDTO.of(exercise.exerciseGroup());
            examId = exercise.exerciseGroup().exam().id();
            examTitle = exercise.exerciseGroup().exam().title();
        }
        else {
            courseId = exercise.course().id();
        }
        // The course reference (id and title) lets the client render the course column, for both course and exam exercises.
        return new ModelingExerciseListItemDTO(fields.id(), fields.title(), fields.shortName(), fields.type().getValue(), fields.type(), fields.diagramType(), fields.releaseDate(),
                fields.dueDate(), fields.assessmentDueDate(), fields.maxPoints(), fields.bonusPoints(), fields.includedInOverallScore(), fields.presentationScoreEnabled(),
                fields.isTeamMode(), null, null, courseId, CourseRefDTO.from(exercise.courseOrExamCourse()), examId, examTitle, exerciseGroup);
    }
}
