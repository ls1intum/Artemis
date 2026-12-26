package de.tum.cit.aet.artemis.exam.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * This is a dto for providing statistics for the exam instructor dashboard, some values are nullable because they are not always needed
 * Instructors typically see all values, while tutors only see some values (e.g. the assessment progress and the complaint counts)
 *
 * @param numberOfTotalExamAssessmentsFinishedByCorrectionRound all exercises summed up
 * @param numberOfTotalParticipationsForAssessment              all exercises summed up
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamChecklistDTO(@Nullable Long numberOfGeneratedStudentExams, @Nullable Long numberOfTestRuns,
        @Nullable List<Long> numberOfTotalExamAssessmentsFinishedByCorrectionRound,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long numberOfTotalParticipationsForAssessment, @Nullable Long numberOfExamsSubmitted,
        @Nullable Long numberOfExamsStarted, Long numberOfAllComplaints, Long numberOfAllComplaintsDone, @Nullable Boolean allExamExercisesAllStudentsPrepared,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Boolean existsUnassessedQuizzes,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Boolean existsUnsubmittedExercises) {

    /** Settings used to interpret the counts on the exam checklist. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record SettingsDTO(int correctionRounds, @Nullable Integer numberOfExercises) {
    }

    public ExamChecklistDTO(@Nullable List<Long> numberOfTotalExamAssessmentsFinishedByCorrectionRound, Long numberOfTotalParticipationsForAssessment, Long numberOfAllComplaints,
            Long numberOfAllComplaintsDone, Boolean existsUnassessedQuizzes, Boolean existsUnsubmittedExercises) {
        this(null, null, numberOfTotalExamAssessmentsFinishedByCorrectionRound, numberOfTotalParticipationsForAssessment, null, null, numberOfAllComplaints,
                numberOfAllComplaintsDone, null, existsUnassessedQuizzes, existsUnsubmittedExercises);
    }

    /**
     * Checks if the Boolean values are null. If they are, it assigns them a default value of false.
     */
    public ExamChecklistDTO {
        if (allExamExercisesAllStudentsPrepared == null) {
            allExamExercisesAllStudentsPrepared = false;
        }
        if (existsUnassessedQuizzes == null) {
            existsUnassessedQuizzes = false;
        }
        if (existsUnsubmittedExercises == null) {
            existsUnsubmittedExercises = false;
        }
    }

}
