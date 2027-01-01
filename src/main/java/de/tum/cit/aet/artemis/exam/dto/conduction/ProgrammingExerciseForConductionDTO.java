package de.tum.cit.aet.artemis.exam.dto.conduction;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;

/**
 * Programming-exercise-specific fields carried in the conduction payload (unwrapped into the exercise object). The
 * sensitive build config / template & solution repositories are already stripped from the entity by
 * {@code filterSensitiveInformation()} before this factory runs, so only the student-facing configuration is projected.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseForConductionDTO(Boolean allowOfflineIde, Boolean allowOnlineEditor, boolean allowOnlineIde, AssessmentType assessmentType, String packageName,
        ProgrammingLanguage programmingLanguage, String projectKey, ProjectType projectType, boolean releaseTestsWithExampleSolution, Boolean showTestNamesToStudents,
        Boolean staticCodeAnalysisEnabled, SubmissionPolicyForConductionDTO submissionPolicy, boolean testCasesChanged) {

    /**
     * Extracts the programming-specific fields of a programming exercise.
     * <p>
     * {@code allowOnlineEditor} gates the embedded code editor the student works in
     * ({@code programming-exam-submission.component.html}) and drives the "offline IDE only" branches in the exam
     * navigation; {@code submissionPolicy} feeds the student's remaining-submissions indicator.
     *
     * @param exercise         the values of the programming exercise
     * @param submissionPolicy its submission policy, or {@code null} when it has none or the response does not report it
     * @return the programming-specific fields
     */
    public static ProgrammingExerciseForConductionDTO of(ExamExerciseRowDTO exercise, @Nullable SubmissionPolicy submissionPolicy) {
        var programming = exercise.programming();
        return new ProgrammingExerciseForConductionDTO(programming.allowOfflineIde(), programming.allowOnlineEditor(), programming.allowOnlineIde(), exercise.assessmentType(),
                programming.packageName(), programming.programmingLanguage(), programming.projectKey(), programming.projectType(), programming.releaseTestsWithExampleSolution(),
                programming.showTestNamesToStudents(), programming.staticCodeAnalysisEnabled(), SubmissionPolicyForConductionDTO.of(submissionPolicy),
                programming.testCasesChanged());
    }
}
