package de.tum.cit.aet.artemis.plagiarism.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismCaseExerciseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title, @Nullable String shortName,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ExerciseType type, @Nullable ZonedDateTime dueDate, @Nullable Long courseId, @Nullable String courseTitle,
        @Nullable Long examId, @Nullable String examTitle, @Nullable Integer continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod) {

    /**
     * JPQL constructor that accepts the raw entity class produced by Hibernate's {@code TYPE(...)} function.
     *
     * @param id                                                             the exercise id
     * @param title                                                          the exercise title
     * @param shortName                                                      the exercise short name
     * @param type                                                           the concrete exercise entity class
     * @param dueDate                                                        the exercise due date
     * @param courseId                                                       the course id
     * @param courseTitle                                                    the course title
     * @param examId                                                         the exam id
     * @param examTitle                                                      the exam title
     * @param continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod the response period configured for continuous plagiarism control cases
     */
    public PlagiarismCaseExerciseDTO(Long id, String title, @Nullable String shortName, Class<? extends Exercise> type, @Nullable ZonedDateTime dueDate, @Nullable Long courseId,
            @Nullable String courseTitle, @Nullable Long examId, @Nullable String examTitle, @Nullable Integer continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod) {
        this(id, title, shortName, ExerciseType.getExerciseTypeFromClass(type), dueDate, courseId, courseTitle, examId, examTitle,
                continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod);
    }
}
