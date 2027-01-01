package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseRefDTO;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;

/**
 * The fields {@link CreateProgrammingExerciseDTO} and {@link ImportProgrammingExerciseRequestDTO} bind identically,
 * and the one mapper that binds them. Both records implement this interface for free, since a record generates an
 * accessor per component.
 * <p>
 * The three collections the two requests handle differently — {@code categories}, {@code gradingCriteria} and
 * {@code auxiliaryRepositories}, where create leaves a missing value untouched and import normalizes it to an empty
 * collection — stay in each record's own {@code toEntity()}, as do the import-only fields.
 * <p>
 * This is an interface, not a record, so it is exempt from the "every {@code *DTO} in a dto package is an annotated
 * record" architecture rule while still satisfying the {@code *DTO} naming rule (precedent:
 * {@link de.tum.cit.aet.artemis.exercise.dto.CompetencyLinksHolderDTO}).
 */
public interface ProgrammingExerciseRequestDTO {

    Long id();

    String title();

    String shortName();

    String channelName();

    String packageName();

    String problemStatement();

    String gradingInstructions();

    DifficultyLevel difficulty();

    ExerciseMode mode();

    TeamAssignmentConfigDTO teamAssignmentConfig();

    Double maxPoints();

    Double bonusPoints();

    IncludedInOverallScore includedInOverallScore();

    ZonedDateTime releaseDate();

    ZonedDateTime startDate();

    ZonedDateTime dueDate();

    ZonedDateTime assessmentDueDate();

    ZonedDateTime exampleSolutionPublicationDate();

    ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate();

    AssessmentType assessmentType();

    Boolean allowComplaintsForAutomaticAssessments();

    Boolean presentationScoreEnabled();

    Boolean secondCorrectionEnabled();

    Boolean allowOnlineEditor();

    Boolean allowOfflineIde();

    Boolean allowOnlineIde();

    Boolean staticCodeAnalysisEnabled();

    Integer maxStaticCodeAnalysisPenalty();

    Boolean showTestNamesToStudents();

    Boolean releaseTestsWithExampleSolution();

    ProgrammingLanguage programmingLanguage();

    ProjectType projectType();

    UpdateProgrammingExerciseBuildConfigDTO buildConfig();

    SubmissionPolicyDTO submissionPolicy();

    PlagiarismDetectionConfigDTO plagiarismDetectionConfig();

    CourseRefDTO course();

    ExerciseGroupIdDTO exerciseGroup();

    /**
     * Reads the build configuration out of a request body. It is a row of its own that names the exercise, so it is
     * bound next to the exercise rather than onto it.
     *
     * @param request the parsed request body
     * @return the build configuration the request carries, or {@code null} when it carries none
     */
    @Nullable
    static ProgrammingExerciseBuildConfig buildConfigOf(ProgrammingExerciseRequestDTO request) {
        return request.buildConfig() == null ? null : request.buildConfig().toEntity();
    }

    /**
     * Reads the build script out of a request body. Only an exercise that an old version exported carries one. It is not
     * stored, but converted into build phases by the import from a file.
     *
     * @param request the parsed request body
     * @return the build script the request carries, or {@code null} when it carries none
     */
    @Nullable
    static String buildScriptOf(ProgrammingExerciseRequestDTO request) {
        return request.buildConfig() == null ? null : request.buildConfig().buildScript();
    }

    /**
     * Reads the submission policy out of a request body. Like the build configuration, it is a row of its own that names
     * the exercise, so it is bound next to the exercise rather than onto it.
     *
     * @param request the parsed request body
     * @return the submission policy the request carries, or {@code null} when it carries none
     */
    @Nullable
    static SubmissionPolicy submissionPolicyOf(ProgrammingExerciseRequestDTO request) {
        return request.submissionPolicy() == null ? null : request.submissionPolicy().toEntity();
    }

    /**
     * Reads the settings out of a request body that are stored outside the exercise, so they are bound next to the
     * exercise rather than onto it.
     *
     * @param request the parsed request body
     * @return the requested settings
     */
    static ExerciseSettingsDTO settingsOf(ProgrammingExerciseRequestDTO request) {
        return new ExerciseSettingsDTO(request.teamAssignmentConfig(), request.plagiarismDetectionConfig(), request.channelName());
    }

    /**
     * Rejects a request that does not say whether static code analysis is enabled. Call it after the role check, so that a caller who may not create exercises is not told
     * what the request should contain.
     *
     * @param request the parsed request body
     */
    static void checkStaticCodeAnalysisIsSetElseThrow(ProgrammingExerciseRequestDTO request) {
        if (request.staticCodeAnalysisEnabled() == null) {
            throw new BadRequestAlertException("The static code analysis flag must be set to true or false", "Exercise", "staticCodeAnalysisFlagNotSet");
        }
    }

    /**
     * Copies every field both request bodies bind the same way onto the transient exercise, reproducing the binding
     * the entity request body produced before these DTOs existed.
     *
     * @param request  the parsed request body
     * @param exercise the transient exercise to write to
     */
    static void applyCommonFields(ProgrammingExerciseRequestDTO request, ProgrammingExercise exercise) {
        exercise.setId(request.id());
        exercise.setTitle(request.title());
        exercise.setShortName(request.shortName());
        exercise.setPackageName(request.packageName());
        exercise.setProblemStatement(request.problemStatement());
        exercise.setGradingInstructions(request.gradingInstructions());
        exercise.setDifficulty(request.difficulty());
        // mode, maxPoints and bonusPoints map onto non-nullable columns with entity defaults: only overwrite them
        // when the request actually carries a value.
        if (request.mode() != null) {
            exercise.setMode(request.mode());
        }
        if (request.maxPoints() != null) {
            exercise.setMaxPoints(request.maxPoints());
        }
        if (request.bonusPoints() != null) {
            exercise.setBonusPoints(request.bonusPoints());
        }
        if (request.includedInOverallScore() != null) {
            exercise.setIncludedInOverallScore(request.includedInOverallScore());
        }
        exercise.setReleaseDate(request.releaseDate());
        exercise.setStartDate(request.startDate());
        exercise.setDueDate(request.dueDate());
        exercise.setAssessmentDueDate(request.assessmentDueDate());
        exercise.setExampleSolutionPublicationDate(request.exampleSolutionPublicationDate());
        exercise.setBuildAndTestStudentSubmissionsAfterDueDate(request.buildAndTestStudentSubmissionsAfterDueDate());
        // The exercise has no assessment-type default: a missing value must stay null, exactly as the entity binding left it.
        exercise.setAssessmentType(request.assessmentType());
        exercise.setAllowComplaintsForAutomaticAssessments(Boolean.TRUE.equals(request.allowComplaintsForAutomaticAssessments()));
        if (request.presentationScoreEnabled() != null) {
            exercise.setPresentationScoreEnabled(request.presentationScoreEnabled());
        }
        exercise.setSecondCorrectionEnabled(Boolean.TRUE.equals(request.secondCorrectionEnabled()));
        exercise.setAllowOnlineEditor(Boolean.TRUE.equals(request.allowOnlineEditor()));
        if (request.allowOfflineIde() != null) {
            exercise.setAllowOfflineIde(request.allowOfflineIde());
        }
        exercise.setAllowOnlineIde(Boolean.TRUE.equals(request.allowOnlineIde()));
        exercise.setStaticCodeAnalysisEnabled(Boolean.TRUE.equals(request.staticCodeAnalysisEnabled()));
        exercise.setMaxStaticCodeAnalysisPenalty(request.maxStaticCodeAnalysisPenalty());
        if (request.showTestNamesToStudents() != null) {
            exercise.setShowTestNamesToStudents(request.showTestNamesToStudents());
        }
        exercise.setReleaseTestsWithExampleSolution(Boolean.TRUE.equals(request.releaseTestsWithExampleSolution()));
        exercise.setProgrammingLanguage(request.programmingLanguage());
        exercise.setProjectType(request.projectType());
        if (request.course() != null) {
            Course courseEntity = new Course();
            courseEntity.setId(request.course().id());
            exercise.setCourse(courseEntity);
        }
        if (request.exerciseGroup() != null) {
            exercise.setExerciseGroup(request.exerciseGroup().toEntity());
        }
    }
}
