package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/**
 * DTO for updating the timeline of a programming exercise.
 * Contains only the fields that can be updated via the timeline endpoint: the dates, which are cleared when missing, and the assessment options, which keep their stored value
 * when missing.
 *
 * @param id                                         the ID of the programming exercise (required)
 * @param releaseDate                                the release date of the exercise
 * @param startDate                                  the start date of the exercise
 * @param dueDate                                    the due date of the exercise
 * @param assessmentType                             the assessment type, {@code null} keeps the stored value
 * @param assessmentDueDate                          the assessment due date
 * @param exampleSolutionPublicationDate             the date when the example solution is published
 * @param buildAndTestStudentSubmissionsAfterDueDate the date when student submissions are built and tested after due date
 * @param allowComplaintsForAutomaticAssessments     whether complaints are allowed for automatic assessments, {@code null} keeps the stored value
 * @param showTestNamesToStudents                    whether test names are shown to students, {@code null} keeps the stored value
 * @param releaseTestsWithExampleSolution            whether tests are released with the example solution, {@code null} keeps the stored value
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseTimelineUpdateDTO(@NotNull Long id, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate,
        @Nullable AssessmentType assessmentType, ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate,
        ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, @Nullable Boolean allowComplaintsForAutomaticAssessments, @Nullable Boolean showTestNamesToStudents,
        @Nullable Boolean releaseTestsWithExampleSolution) {

    /** Creates an update of the dates that keeps the stored assessment options. */
    public ProgrammingExerciseTimelineUpdateDTO(Long id, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate, @Nullable AssessmentType assessmentType,
            ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate, ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate) {
        this(id, releaseDate, startDate, dueDate, assessmentType, assessmentDueDate, exampleSolutionPublicationDate, buildAndTestStudentSubmissionsAfterDueDate, null, null, null);
    }

    /**
     * Applies the timeline values from this DTO to an existing ProgrammingExercise entity.
     *
     * @param exercise the programming exercise to update
     */
    public void applyTo(ProgrammingExercise exercise) {
        exercise.setReleaseDate(releaseDate);
        exercise.setStartDate(startDate);
        exercise.setDueDate(dueDate);
        exercise.setAssessmentDueDate(assessmentDueDate);
        exercise.setExampleSolutionPublicationDate(exampleSolutionPublicationDate);
        exercise.setBuildAndTestStudentSubmissionsAfterDueDate(buildAndTestStudentSubmissionsAfterDueDate);
        if (assessmentType != null) {
            exercise.setAssessmentType(assessmentType);
        }
        if (allowComplaintsForAutomaticAssessments != null) {
            exercise.setAllowComplaintsForAutomaticAssessments(allowComplaintsForAutomaticAssessments);
        }
        if (showTestNamesToStudents != null) {
            exercise.setShowTestNamesToStudents(showTestNamesToStudents);
        }
        if (releaseTestsWithExampleSolution != null) {
            exercise.setReleaseTestsWithExampleSolution(releaseTestsWithExampleSolution);
        }
    }
}
