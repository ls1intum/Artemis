package de.tum.cit.aet.artemis.modeling.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.dto.ExamGroupRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseContextDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Minimal exam exercise-group reference carried on exam modeling-exercise responses. Several unchanged Angular views read
 * this nested shape: exam mode is detected from the presence of {@code exercise.exerciseGroup}; the exercise-group
 * {@code title} is rendered (modeling-exam-submission component, {@code EntityTitleService.setExerciseTitle}); the student
 * editor reads {@code exam.publishResultsDate} (and {@code exam.exampleSolutionPublicationDate}) for post-publish
 * behavior; the management screens read {@code exam.course} for course context and access rights, {@code exam.title} for
 * the detail exam link, {@code exam.examMode} to gate feedback-suggestion options, and
 * {@code exam.numberOfCorrectionRoundsInExam} for the assessment controls. Flat exam ids are not enough.
 *
 * @param id          the exercise group id
 * @param title       the exercise group title
 * @param isMandatory whether the exercise group is mandatory
 * @param exam        the minimal exam reference the client reads
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ModelingExerciseExamGroupDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title, Boolean isMandatory, ExamReferenceDTO exam)
        implements Serializable {

    /**
     * Minimal exam reference carrying the fields the unchanged client reads off {@code exercise.exerciseGroup.exam}.
     *
     * @param id                             the exam id
     * @param title                          the exam title (detail-page exam link)
     * @param examMode                       the mode of the exam (gates feedback-suggestion options)
     * @param publishResultsDate             when exam results are published (post-publish behavior)
     * @param exampleSolutionPublicationDate when the example solution becomes visible
     * @param numberOfCorrectionRoundsInExam number of correction rounds (assessment controls)
     * @param course                         light course projection (id, title, ...); {@code null} when the
     *                                           exam's course is not loaded
     */
    @Schema(name = "ModelingExerciseExamReferenceDTO")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExamReferenceDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title, ExamMode examMode, ZonedDateTime publishResultsDate,
            ZonedDateTime exampleSolutionPublicationDate, Integer numberOfCorrectionRoundsInExam, CourseForQuizExerciseDTO course) implements Serializable {
    }

    /**
     * Builds the reference from an {@link ExerciseGroup}; expects the group (and its exam) to be loaded. The exam's
     * course is included only when it is already initialized; otherwise it is left {@code null} rather than forcing a
     * lazy load. Management endpoints deterministically initialize it before calling this method (see
     * {@code ModelingExerciseResource.ensureExamCourseInitialized}); the masked student-facing path
     * ({@code ModelingSubmissionResource}) instead clears the exam reference entirely before mapping, so this guard
     * only ever sees a genuinely uninitialized course on paths that do not need it.
     *
     * @param exerciseGroup the exercise group (may be {@code null})
     * @param athenaConfig  the Athena settings of the exam's course, or {@code null} if the response does not report them
     * @return the reference, or {@code null} if the input was {@code null}
     */
    public static ModelingExerciseExamGroupDTO of(ExerciseGroup exerciseGroup, @Nullable CourseAthenaConfigDTO athenaConfig) {
        if (exerciseGroup == null) {
            return null;
        }
        Exam exam = exerciseGroup.getExam();
        if (exam == null) {
            return new ModelingExerciseExamGroupDTO(exerciseGroup.getId(), exerciseGroup.getTitle(), exerciseGroup.getIsMandatory(), null);
        }
        CourseForQuizExerciseDTO course = Hibernate.isInitialized(exam.getCourse()) && exam.getCourse() != null ? CourseForQuizExerciseDTO.of(exam.getCourse(), athenaConfig)
                : null;
        ExamReferenceDTO examRef = new ExamReferenceDTO(exam.getId(), exam.getTitle(), exam.getExamMode(), exam.getPublishResultsDate(), exam.getExampleSolutionPublicationDate(),
                exam.getNumberOfCorrectionRoundsInExam(), course);
        return new ModelingExerciseExamGroupDTO(exerciseGroup.getId(), exerciseGroup.getTitle(), exerciseGroup.getIsMandatory(), examRef);
    }

    /**
     * Maps the group of an exam exercise that was read as a projection.
     *
     * @param exercise the exam exercise
     * @return the group, without the exam if the view leaves it out
     */
    static ModelingExerciseExamGroupDTO of(ExerciseContextDTO exercise) {
        ExamGroupRowDTO group = exercise.examGroup();
        ExamReferenceDTO examRef = group.examId() == null ? null
                : new ExamReferenceDTO(group.examId(), group.examTitle(), group.schedule().examMode(), group.publishResultsDate(), group.exampleSolutionPublicationDate(),
                        group.numberOfCorrectionRounds(), exercise.course());
        return new ModelingExerciseExamGroupDTO(group.id(), group.title(), group.isMandatory(), examRef);
    }
}
