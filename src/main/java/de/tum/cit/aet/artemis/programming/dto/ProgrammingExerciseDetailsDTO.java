package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationAccessDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationVisibilityDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;

/**
 * The stored fields of a programming exercise with its course or exam, but without its collections. Queries select it, and {@link #of(ProgrammingExercise)} creates it from a
 * loaded exercise, so that every {@link ProgrammingExerciseResponseDTO} is assembled from the same values.
 *
 * @param course               the course of a course exercise, null for an exam exercise or if it is not loaded
 * @param exerciseGroup        the exercise group with the exam and its course, null for a course exercise or if it is not loaded
 * @param examExercise         whether the exercise belongs to an exam
 * @param exerciseVariantGroup the variant group, null if there is none or it is not loaded
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseDetailsDTO(Long id, @Nullable String title, @Nullable String shortName, @Nullable String problemStatement, @Nullable DifficultyLevel difficulty,
        ExerciseMode mode, Double maxPoints, Double bonusPoints, @Nullable IncludedInOverallScore includedInOverallScore, @Nullable ZonedDateTime releaseDate,
        @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime dueDate, @Nullable ZonedDateTime assessmentDueDate, @Nullable ZonedDateTime exampleSolutionPublicationDate,
        @Nullable ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, AssessmentType assessmentType, boolean allowComplaintsForAutomaticAssessments,
        @Nullable Boolean presentationScoreEnabled, boolean secondCorrectionEnabled, @Nullable String gradingInstructions, @Nullable ProgrammingLanguage programmingLanguage,
        @Nullable String packageName, @Nullable ProjectType projectType, @Nullable String projectKey, @Nullable String testRepositoryUri,
        @Nullable Boolean staticCodeAnalysisEnabled, @Nullable Integer maxStaticCodeAnalysisPenalty, boolean showTestNamesToStudents, boolean releaseTestsWithExampleSolution,
        boolean testCasesChanged, @Nullable Boolean allowOnlineEditor, @Nullable Boolean allowOfflineIde, boolean allowOnlineIde, @Nullable ProgrammingExerciseCourseDTO course,
        @Nullable ProgrammingExerciseExamGroupDTO exerciseGroup, boolean examExercise, @Nullable ExerciseVariantGroupReferenceDTO exerciseVariantGroup) {

    /**
     * For queries: takes the stored values and applies the defaults of the getters of {@link ProgrammingExercise}. The course is the one of the exam for an exam exercise.
     * The values of the exercise group, the exam and the variant group are null if the exercise has none.
     */
    public ProgrammingExerciseDetailsDTO(Long id, String title, String shortName, String problemStatement, DifficultyLevel difficulty, ExerciseMode mode, Double maxPoints,
            Double bonusPoints, IncludedInOverallScore includedInOverallScore, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate,
            ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate, ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, AssessmentType assessmentType,
            Boolean allowComplaintsForAutomaticAssessments, Boolean presentationScoreEnabled, Boolean secondCorrectionEnabled, String gradingInstructions,
            ProgrammingLanguage programmingLanguage, String packageName, ProjectType projectType, String projectKey, String testRepositoryUri, Boolean staticCodeAnalysisEnabled,
            Integer maxStaticCodeAnalysisPenalty, Boolean showTestNamesToStudents, Boolean releaseTestsWithExampleSolution, Boolean testCasesChanged, Boolean allowOnlineEditor,
            Boolean allowOfflineIde, Boolean allowOnlineIde, ProgrammingExerciseCourseDTO course, Long exerciseGroupId, String exerciseGroupTitle, Boolean exerciseGroupMandatory,
            ProgrammingExerciseExamGroupDTO.ProgrammingExerciseExamDTO exam, ExerciseVariantGroupReferenceDTO exerciseVariantGroup) {
        this(id, title, shortName, problemStatement, difficulty, mode, maxPoints, bonusPoints, includedInOverallScore, releaseDate, startDate, dueDate, assessmentDueDate,
                exampleSolutionPublicationDate, buildAndTestStudentSubmissionsAfterDueDate, assessmentType == null ? AssessmentType.AUTOMATIC : assessmentType,
                Boolean.TRUE.equals(allowComplaintsForAutomaticAssessments), presentationScoreEnabled, Boolean.TRUE.equals(secondCorrectionEnabled), gradingInstructions,
                programmingLanguage, packageName, projectType, projectKey, testRepositoryUri, staticCodeAnalysisEnabled, maxStaticCodeAnalysisPenalty,
                Boolean.TRUE.equals(showTestNamesToStudents), Boolean.TRUE.equals(releaseTestsWithExampleSolution), Boolean.TRUE.equals(testCasesChanged), allowOnlineEditor,
                allowOfflineIde, Boolean.TRUE.equals(allowOnlineIde), exerciseGroupId == null ? course : null,
                exerciseGroupId == null ? null : new ProgrammingExerciseExamGroupDTO(exerciseGroupId, exerciseGroupTitle, exerciseGroupMandatory, exam.withCourse(course)),
                exerciseGroupId != null, exerciseVariantGroup == null || exerciseVariantGroup.id() == null ? null : exerciseVariantGroup);
    }

    /**
     * Reads the values of a loaded exercise. A course, exam or variant group that is not loaded is left out and never loaded for it.
     *
     * @param exercise the loaded exercise
     * @return the same values the queries select
     */
    public static ProgrammingExerciseDetailsDTO of(ProgrammingExercise exercise) {
        return new ProgrammingExerciseDetailsDTO(exercise.getId(), exercise.getTitle(), exercise.getShortName(), exercise.getProblemStatement(), exercise.getDifficulty(),
                exercise.getMode(), exercise.getMaxPoints(), exercise.getBonusPoints(), exercise.getIncludedInOverallScore(), exercise.getReleaseDate(), exercise.getStartDate(),
                exercise.getDueDate(), exercise.getAssessmentDueDate(), exercise.getExampleSolutionPublicationDate(), exercise.getBuildAndTestStudentSubmissionsAfterDueDate(),
                exercise.getAssessmentType(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getPresentationScoreEnabled(), exercise.getSecondCorrectionEnabled(),
                exercise.getGradingInstructions(), exercise.getProgrammingLanguage(), exercise.getPackageName(), exercise.getProjectType(), exercise.getProjectKey(),
                exercise.getTestRepositoryUri(), exercise.isStaticCodeAnalysisEnabled(), exercise.getMaxStaticCodeAnalysisPenalty(), exercise.getShowTestNamesToStudents(),
                exercise.isReleaseTestsWithExampleSolution(), exercise.getTestCasesChanged(), exercise.isAllowOnlineEditor(), exercise.isAllowOfflineIde(),
                exercise.isAllowOnlineIde(), ProgrammingExerciseCourseDTO.ofCourseExercise(exercise), ProgrammingExerciseExamGroupDTO.ofExamExercise(exercise),
                exercise.isExamExercise(), ExerciseVariantGroupReferenceDTO.ofNullable(exercise.getExerciseVariantGroup()));
    }

    /**
     * @return the short name of the course or the course of the exam, null if the course is not loaded
     */
    public @Nullable String courseShortName() {
        if (course != null) {
            return course.shortName();
        }
        return exerciseGroup == null ? null : exerciseGroup.exam().course().shortName();
    }

    /**
     * @return the id of the course or of the course of the exam
     */
    public long courseId() {
        return course != null ? course.id() : exerciseGroup.exam().course().id();
    }

    /**
     * The moment participation opens, like {@link ProgrammingExercise#getParticipationStartDate()}.
     *
     * @return the start of the exam or of the course exercise, null if it is open from the start
     */
    public @Nullable ZonedDateTime participationStartDate() {
        if (examExercise) {
            return exerciseGroup.exam().startDate();
        }
        return startDate != null ? startDate : releaseDate;
    }

    /**
     * @param participation a participation in this exercise
     * @return the values that decide which results and which feedback of the participation a student may see
     */
    public ParticipationVisibilityDTO visibilityOf(ParticipationAccessDTO participation) {
        var exam = examExercise ? exerciseGroup.exam() : null;
        return new ParticipationVisibilityDTO(participation, id, courseId(), true, showTestNamesToStudents, dueDate, assessmentDueDate, exam == null ? null : exam.id(),
                exam == null ? null : exam.examMode(), exam == null ? null : exam.startDate(), exam == null ? null : exam.workingTime(),
                exam == null ? null : exam.publishResultsDate());
    }

    /**
     * @return whether teams participate instead of single students
     */
    public boolean teamMode() {
        return mode == ExerciseMode.TEAM;
    }

    /**
     * @return whether the exercise is already visible to students, always false for an exam exercise
     */
    public boolean visibleToStudents() {
        return !examExercise && (releaseDate == null || releaseDate.isBefore(ZonedDateTime.now()));
    }

    /**
     * @return the visibility that new test cases get
     */
    public Visibility defaultTestCaseVisibility() {
        return examExercise ? Visibility.AFTER_DUE_DATE : Visibility.ALWAYS;
    }

    /**
     * @param newProblemStatement the problem statement to show instead of the stored one
     * @return a copy with that problem statement
     */
    public ProgrammingExerciseDetailsDTO withProblemStatement(@Nullable String newProblemStatement) {
        return new ProgrammingExerciseDetailsDTO(id, title, shortName, newProblemStatement, difficulty, mode, maxPoints, bonusPoints, includedInOverallScore, releaseDate,
                startDate, dueDate, assessmentDueDate, exampleSolutionPublicationDate, buildAndTestStudentSubmissionsAfterDueDate, assessmentType,
                allowComplaintsForAutomaticAssessments, presentationScoreEnabled, secondCorrectionEnabled, gradingInstructions, programmingLanguage, packageName, projectType,
                projectKey, testRepositoryUri, staticCodeAnalysisEnabled, maxStaticCodeAnalysisPenalty, showTestNamesToStudents, releaseTestsWithExampleSolution, testCasesChanged,
                allowOnlineEditor, allowOfflineIde, allowOnlineIde, course, exerciseGroup, examExercise, exerciseVariantGroup);
    }

    /**
     * @return a copy for the responses that do not show the variant group
     */
    public ProgrammingExerciseDetailsDTO withoutVariantGroup() {
        return new ProgrammingExerciseDetailsDTO(id, title, shortName, problemStatement, difficulty, mode, maxPoints, bonusPoints, includedInOverallScore, releaseDate, startDate,
                dueDate, assessmentDueDate, exampleSolutionPublicationDate, buildAndTestStudentSubmissionsAfterDueDate, assessmentType, allowComplaintsForAutomaticAssessments,
                presentationScoreEnabled, secondCorrectionEnabled, gradingInstructions, programmingLanguage, packageName, projectType, projectKey, testRepositoryUri,
                staticCodeAnalysisEnabled, maxStaticCodeAnalysisPenalty, showTestNamesToStudents, releaseTestsWithExampleSolution, testCasesChanged, allowOnlineEditor,
                allowOfflineIde, allowOnlineIde, course, exerciseGroup, examExercise, null);
    }
}
