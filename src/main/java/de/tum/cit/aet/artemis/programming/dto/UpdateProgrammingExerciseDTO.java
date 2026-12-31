package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.CompetencyLinksHolderDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseMetadataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;

/**
 * DTO for updating ProgrammingExercise.
 * This DTO includes all fields that can be updated through the update endpoint.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UpdateProgrammingExerciseDTO(
        // Core identification
        @Nullable Long id,

        // Exercise base fields
        String title, String channelName, String shortName, String problemStatement, Set<String> categories, DifficultyLevel difficulty, Double maxPoints, Double bonusPoints,
        Double featureBonusPoints, IncludedInOverallScore includedInOverallScore, Boolean allowComplaintsForAutomaticAssessments, Boolean presentationScoreEnabled,
        Boolean secondCorrectionEnabled, String gradingInstructions,

        // Timeline fields
        ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate,

        // Course/ExerciseGroup
        Long courseId, Long exerciseGroupId,

        // Grading and competencies
        List<GradingCriterionDTO> gradingCriteria, Set<CompetencyLinkDTO> competencyLinks,

        // Programming exercise specific fields
        String testRepositoryUri, String solutionRepositoryUri, List<AuxiliaryRepositoryDTO> auxiliaryRepositories, Boolean allowOnlineEditor, Boolean allowOfflineIde,
        boolean allowOnlineIde, Boolean staticCodeAnalysisEnabled, Integer maxStaticCodeAnalysisPenalty, ProgrammingLanguage programmingLanguage, String packageName,
        boolean showTestNamesToStudents, @Nullable ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, Boolean testCasesChanged, String projectKey,
        @Nullable SubmissionPolicyDTO submissionPolicy, @Nullable ProjectType projectType, boolean releaseTestsWithExampleSolution, @Nullable AssessmentType assessmentType,

        // Build config
        UpdateProgrammingExerciseBuildConfigDTO buildConfig,

        // Plagiarism detection config
        PlagiarismDetectionConfigDTO plagiarismDetectionConfig) implements CompetencyLinksHolderDTO, ExerciseMetadataDTO {

    /**
     * The settings the update carries that are stored outside the exercise. An update carries no team settings, because
     * they are fixed at creation.
     *
     * @return the requested settings
     */
    public ExerciseSettingsDTO settings() {
        return new ExerciseSettingsDTO(null, plagiarismDetectionConfig, channelName);
    }

    /**
     * Creates a DTO from a ProgrammingExercise entity.
     * Used when you need to send exercise data to the client for editing. The submission policy is left out, because the
     * update does not change it.
     *
     * @param exercise the ProgrammingExercise entity to convert
     * @return a new UpdateProgrammingExerciseDTO with data from the entity
     */
    public static UpdateProgrammingExerciseDTO of(ProgrammingExercise exercise, ProgrammingExerciseBuildConfig buildConfig) {
        return of(exercise, buildConfig, ExerciseSettingsDTO.NONE);
    }

    /**
     * Creates a DTO like {@link #of(ProgrammingExercise, ProgrammingExerciseBuildConfig)} that also carries the settings
     * stored outside the exercise. An update carries no team settings, because they are fixed at creation.
     *
     * @param exercise    the ProgrammingExercise entity to convert
     * @param buildConfig the build configuration of the exercise
     * @param settings    the settings that are stored outside the exercise
     * @return a new UpdateProgrammingExerciseDTO with data from the entity and the settings
     */
    public static UpdateProgrammingExerciseDTO of(ProgrammingExercise exercise, ProgrammingExerciseBuildConfig buildConfig, ExerciseSettingsDTO settings) {
        if (exercise == null) {
            throw new BadRequestAlertException("No programming exercise was provided.", "programmingExercise", "programmingExercise.isNull");
        }

        // For course exercises: set courseId, leave exerciseGroupId null
        // For exam exercises: set exerciseGroupId, leave courseId null
        Long courseId = exercise.isCourseExercise() && exercise.getCourseViaExerciseGroupOrCourseMember() != null ? exercise.getCourseViaExerciseGroupOrCourseMember().getId()
                : null;
        Long exerciseGroupId = exercise.getExerciseGroup() != null ? exercise.getExerciseGroup().getId() : null;

        List<GradingCriterionDTO> gradingCriterionDTOs = null;
        Set<CompetencyLinkDTO> competencyLinkDTOs = null;
        List<AuxiliaryRepositoryDTO> auxiliaryRepositoryDTOs = null;

        Set<GradingCriterion> criteria = exercise.getGradingCriteria();
        Set<CompetencyExerciseLink> competencyLinks = exercise.getCompetencyLinks();

        if (criteria != null && Hibernate.isInitialized(criteria)) {
            gradingCriterionDTOs = GradingCriterionDTO.ofAll(criteria);
        }
        if (competencyLinks != null && Hibernate.isInitialized(competencyLinks)) {
            competencyLinkDTOs = competencyLinks.isEmpty() ? Set.of() : competencyLinks.stream().map(CompetencyLinkDTO::of).collect(Collectors.toSet());
        }
        if (exercise.getAuxiliaryRepositories() != null && Hibernate.isInitialized(exercise.getAuxiliaryRepositories())) {
            auxiliaryRepositoryDTOs = exercise.getAuxiliaryRepositories().isEmpty() ? List.of()
                    : exercise.getAuxiliaryRepositories().stream().map(AuxiliaryRepositoryDTO::of).toList();
        }

        Set<String> categories = Hibernate.isInitialized(exercise.getCategories()) ? exercise.getCategories() : null;
        return new UpdateProgrammingExerciseDTO(exercise.getId(), exercise.getTitle(), settings.channelName(), exercise.getShortName(), exercise.getProblemStatement(), categories,
                exercise.getDifficulty(), exercise.getMaxPoints(), exercise.getBonusPoints(), exercise.getFeatureBonusPoints(), exercise.getIncludedInOverallScore(),
                exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getPresentationScoreEnabled(), exercise.getSecondCorrectionEnabled(),
                exercise.getGradingInstructions(), exercise.getReleaseDate(), exercise.getStartDate(), exercise.getDueDate(), exercise.getAssessmentDueDate(),
                exercise.getExampleSolutionPublicationDate(), courseId, exerciseGroupId, gradingCriterionDTOs, competencyLinkDTOs, exercise.getTestRepositoryUri(),
                exercise.getSolutionRepositoryUri(), auxiliaryRepositoryDTOs, exercise.isAllowOnlineEditor(), exercise.isAllowOfflineIde(), exercise.isAllowOnlineIde(),
                exercise.isStaticCodeAnalysisEnabled(), exercise.getMaxStaticCodeAnalysisPenalty(), exercise.getProgrammingLanguage(), exercise.getPackageName(),
                exercise.getShowTestNamesToStudents(), exercise.getBuildAndTestStudentSubmissionsAfterDueDate(), exercise.getTestCasesChanged(), exercise.getProjectKey(), null,
                exercise.getProjectType(), exercise.isReleaseTestsWithExampleSolution(), exercise.getAssessmentType(), UpdateProgrammingExerciseBuildConfigDTO.of(buildConfig),
                settings.plagiarismDetectionConfig());
    }
}
