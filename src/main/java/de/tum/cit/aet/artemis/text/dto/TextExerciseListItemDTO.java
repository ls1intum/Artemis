package de.tum.cit.aet.artemis.text.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.hibernate.Hibernate;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseRefDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.CourseExerciseListRowDTO;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Thin read DTO for listing {@link TextExercise} instances (course/exercise list and the cross-course import search).
 * Omits participations and other heavy associations, but carries a light {@code course} reference (id + title) so the
 * client's {@code courseTitle} pipe can render the course column, and a nested {@code exerciseGroup} for exam exercises
 * so the import search table can show the exam-question marker (it checks {@code exercise.exerciseGroup}).
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TextExerciseListItemDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title, String shortName, String type, ExerciseType exerciseType,
        ZonedDateTime releaseDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Double maxPoints, Double bonusPoints, IncludedInOverallScore includedInOverallScore,
        Boolean presentationScoreEnabled, Boolean teamMode, Set<String> categories, List<GradingCriterionDTO> gradingCriteria, Long courseId, CourseRefDTO course, Long examId,
        String examTitle, TextExerciseExamGroupDTO exerciseGroup) implements Serializable {

    /**
     * @param row        the exercise and its course
     * @param categories all categories of the exercise
     * @param criteria   the ordered grading criteria
     * @return the course management list item
     */
    public static TextExerciseListItemDTO forCourse(CourseExerciseListRowDTO row, Set<String> categories, List<GradingCriterionDTO> criteria) {
        var type = ExerciseType.TEXT;
        return new TextExerciseListItemDTO(row.id(), row.title(), row.shortName(), type.getValue(), type, row.releaseDate(), row.dueDate(), row.assessmentDueDate(),
                row.maxPoints(), row.bonusPoints(), row.includedInOverallScore(), row.presentationScoreEnabled(), row.mode() == ExerciseMode.TEAM, categories, criteria,
                row.courseId(), row.course(), null, null, null);
    }

    /**
     * Creates a {@link TextExerciseListItemDTO} from the given {@link TextExercise}.
     *
     * @param exercise the text exercise to convert (may be {@code null})
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static TextExerciseListItemDTO of(TextExercise exercise) {
        if (exercise == null) {
            return null;
        }

        Long courseId = null;
        Long examId = null;
        String examTitle = null;
        // The cross-course import search table marks exam exercises by the presence of exercise.exerciseGroup; carry a
        // nested reference for exam exercises so that marker keeps working after the entity payload was replaced.
        TextExerciseExamGroupDTO exerciseGroup = null;

        if (exercise.isExamExercise()) {
            exerciseGroup = TextExerciseExamGroupDTO.of(exercise.getExerciseGroup(), null);
            Exam exam = exercise.getExam();
            if (exam != null) {
                examId = exam.getId();
                examTitle = exam.getTitle();
            }
        }
        else {
            Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
            if (course != null) {
                courseId = course.getId();
            }
        }

        List<GradingCriterionDTO> gradingCriterionDTOs;
        Set<GradingCriterion> criteria = exercise.getGradingCriteria();
        if (criteria != null && Hibernate.isInitialized(criteria)) {
            gradingCriterionDTOs = GradingCriterionDTO.ofAll(criteria);
        }
        else {
            gradingCriterionDTOs = null;
        }

        // Light course reference (id + title) so the client courseTitle pipe can render the course column in the list and
        // the cross-course import search; resolves the course for both course and exam exercises.
        CourseRefDTO course = CourseRefDTO.from(exercise.getCourseViaExerciseGroupOrCourseMember());

        // categories is a LAZY @ElementCollection: never store the live Hibernate collection in the record. The
        // dev-profile LoggingAspect calls toString() on the DTO after the loading session closed, which throws
        // LazyInitializationException (500) for load paths that do not fetch categories.
        Set<String> categories = exercise.getCategories() != null && Hibernate.isInitialized(exercise.getCategories()) ? Set.copyOf(exercise.getCategories()) : null;

        return new TextExerciseListItemDTO(exercise.getId(), exercise.getTitle(), exercise.getShortName(), exercise.getType(), exercise.getExerciseType(),
                exercise.getReleaseDate(), exercise.getDueDate(), exercise.getAssessmentDueDate(), exercise.getMaxPoints(), exercise.getBonusPoints(),
                exercise.getIncludedInOverallScore(), exercise.getPresentationScoreEnabled(), exercise.getMode() == ExerciseMode.TEAM, categories, gradingCriterionDTOs, courseId,
                course, examId, examTitle, exerciseGroup);
    }
}
