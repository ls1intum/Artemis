package de.tum.cit.aet.artemis.fileupload.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.ExamGroupRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseRowDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO representing the exercise context for a file upload exercise.
 *
 * @param id                                     the ID of the exercise
 * @param title                                  the title of the exercise
 * @param problemStatement                       the problem statement description
 * @param gradingInstructions                    the grading instructions text
 * @param exampleSolution                        the example solution for the exercise
 * @param releaseDate                            the release date of the exercise
 * @param startDate                              the start date of the exercise
 * @param dueDate                                the due date of the exercise
 * @param assessmentDueDate                      the assessment due date of the exercise
 * @param maxPoints                              the maximum points achievable
 * @param bonusPoints                            the bonus points achievable
 * @param assessmentType                         the assessment type (e.g. MANUAL, SEMI_AUTOMATIC)
 * @param allowComplaintsForAutomaticAssessments whether complaints are allowed for automatic assessments
 *
 * @param type                                   the type of the exercise (should be FILE_UPLOAD)
 * @param filePattern                            the file pattern allowed for upload
 * @param teamMode                               whether the exercise is a team exercise
 * @param isAtLeastTutor                         privilege flag for tutor access level
 * @param isAtLeastEditor                        privilege flag for editor access level
 * @param isAtLeastInstructor                    privilege flag for instructor access level
 * @param course                                 the course context of the exercise
 * @param exerciseGroup                          the exercise group context if the exercise is part of an exam
 * @param gradingCriteria                        the grading criteria defined for the exercise
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadExerciseContextDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title, @Nullable String problemStatement,
        @Nullable String gradingInstructions, @Nullable String exampleSolution, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime startDate,
        @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate, Double maxPoints, Double bonusPoints, @Nullable AssessmentType assessmentType,
        @Nullable Boolean allowComplaintsForAutomaticAssessments, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ExerciseType type, @Nullable String filePattern,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean teamMode, @Nullable Boolean isAtLeastTutor, @Nullable Boolean isAtLeastEditor,
        @Nullable Boolean isAtLeastInstructor, @Nullable FileUploadCourseContextDTO course, @Nullable FileUploadExerciseGroupContextDTO exerciseGroup,
        @Nullable List<GradingCriterionDTO> gradingCriteria) {

    /**
     * Factory method to create a {@link FileUploadExerciseContextDTO} from a {@link FileUploadExercise} entity.
     *
     * @param exercise               the file upload exercise entity to map, can be null
     * @param includeGradingCriteria whether to include the grading criteria in the DTO
     * @return the mapped DTO, or null if the input was null
     */
    public static @Nullable FileUploadExerciseContextDTO of(@Nullable FileUploadExercise exercise, boolean includeGradingCriteria) {
        return of(exercise, includeGradingCriteria, null, null, null);
    }

    /**
     * Factory method to create a {@link FileUploadExerciseContextDTO} from a {@link FileUploadExercise} entity with permission flags.
     *
     * @param exercise               the file upload exercise entity to map, can be null
     * @param includeGradingCriteria whether to include the grading criteria in the DTO
     * @param isAtLeastTutor         whether the current user has at least tutor privileges for the exercise
     * @param isAtLeastEditor        whether the current user has at least editor privileges for the exercise
     * @param isAtLeastInstructor    whether the current user has at least instructor privileges for the exercise
     * @return the mapped DTO, or null if the input was null
     */
    public static @Nullable FileUploadExerciseContextDTO of(@Nullable FileUploadExercise exercise, boolean includeGradingCriteria, @Nullable Boolean isAtLeastTutor,
            @Nullable Boolean isAtLeastEditor, @Nullable Boolean isAtLeastInstructor) {
        if (exercise == null) {
            return null;
        }

        FileUploadCourseContextDTO courseDTO = null;
        if (exercise.isCourseExercise()) {
            Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
            if (course != null && Hibernate.isInitialized(course)) {
                courseDTO = FileUploadCourseContextDTO.of(course);
            }
        }

        ExerciseGroup exerciseGroup = exercise.getExerciseGroup();
        FileUploadExerciseGroupContextDTO exerciseGroupDTO = exerciseGroup != null && Hibernate.isInitialized(exerciseGroup) ? FileUploadExerciseGroupContextDTO.of(exerciseGroup)
                : null;

        List<GradingCriterionDTO> gradingCriteriaDTOs = null;
        if (includeGradingCriteria && exercise.getGradingCriteria() != null && Hibernate.isInitialized(exercise.getGradingCriteria())) {
            gradingCriteriaDTOs = GradingCriterionDTO.ofAll(exercise.getGradingCriteria());
        }

        return new FileUploadExerciseContextDTO(exercise.getId(), exercise.getTitle(), exercise.getProblemStatement(), exercise.getGradingInstructions(),
                exercise.getExampleSolution(), exercise.getReleaseDate(), exercise.getStartDate(), exercise.getDueDate(), exercise.getAssessmentDueDate(), exercise.getMaxPoints(),
                exercise.getBonusPoints(), exercise.getAssessmentType(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getExerciseType(),
                exercise.getFilePattern(), exercise.isTeamMode(), isAtLeastTutor, isAtLeastEditor, isAtLeastInstructor, courseDTO, exerciseGroupDTO, gradingCriteriaDTOs);
    }

    /**
     * Maps an exercise that was read as a projection, for the file upload editor.
     *
     * @param exercise            the exercise as the viewer may see it
     * @param isAtLeastTutor      whether the current user has at least tutor privileges for the exercise
     * @param isAtLeastEditor     whether the current user has at least editor privileges for the exercise
     * @param isAtLeastInstructor whether the current user has at least instructor privileges for the exercise
     * @return the exercise without its grading criteria
     */
    static FileUploadExerciseContextDTO of(ExerciseContextDTO exercise, boolean isAtLeastTutor, boolean isAtLeastEditor, boolean isAtLeastInstructor) {
        ExerciseRowDTO row = exercise.exercise();
        ExamGroupRowDTO group = exercise.examGroup();
        var course = FileUploadCourseContextDTO.of(exercise.course());
        var groupDTO = group == null ? null : new FileUploadExerciseGroupContextDTO(group.id(), new FileUploadExamContextDTO(group.examId(), course));
        return new FileUploadExerciseContextDTO(row.id(), row.title(), row.problemStatement(), exercise.solution().gradingInstructions(), exercise.solution().exampleSolution(),
                row.releaseDate(), row.startDate(), row.dueDate(), row.assessmentDueDate(), row.maxPoints(), row.bonusPoints(), row.assessmentType(),
                row.allowComplaintsForAutomaticAssessments(), row.exerciseType(), row.filePattern(), row.mode() == ExerciseMode.TEAM, isAtLeastTutor, isAtLeastEditor,
                isAtLeastInstructor, group == null ? course : null, groupDTO, null);
    }
}
