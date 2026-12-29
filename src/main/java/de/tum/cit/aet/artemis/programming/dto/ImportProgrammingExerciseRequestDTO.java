package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRefDTO;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.CompetencyLinksHolderDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;

/**
 * Request body of the three import surfaces (plain import, import from file, sharing setup-import) and the response of
 * the sharing exercise-details call, which backs the very same create form and is posted straight back.
 * <p>
 * It is the create request plus the fields an import carries: a nullable {@code id} (sharing sets it to {@code null}),
 * the {@code projectKey}/{@code testRepositoryUri} of the source exercise, and the template/solution repository URIs
 * that the from-file import reads off the JSON part when it rewrites legacy project names. {@code ignoreUnknown} is
 * load-bearing here: legacy exercise archives carry fields the current model no longer has.
 *
 * @param id                                         the exercise id; nullable, no validation depends on it
 * @param title                                      the exercise title
 * @param shortName                                  the exercise short name
 * @param channelName                                the name of the communication channel to create
 * @param packageName                                the package name of the exercise
 * @param problemStatement                           the problem statement (markdown)
 * @param gradingInstructions                        the unstructured grading instructions
 * @param categories                                 the exercise categories as JSON-encoded strings
 * @param difficulty                                 the difficulty level
 * @param mode                                       individual or team mode
 * @param teamAssignmentConfig                       the team assignment configuration
 * @param maxPoints                                  the achievable points
 * @param bonusPoints                                the achievable bonus points
 * @param featureBonusPoints                         the separate feature bonus limit, or null in Count in mode
 * @param includedInOverallScore                     how the exercise counts towards the course score
 * @param releaseDate                                when the exercise is released
 * @param startDate                                  when the exercise starts
 * @param dueDate                                    when the exercise is due
 * @param assessmentDueDate                          when the assessment is due
 * @param exampleSolutionPublicationDate             when the example solution becomes visible
 * @param buildAndTestStudentSubmissionsAfterDueDate when submissions are built and tested after the due date
 * @param assessmentType                             automatic, semi-automatic or manual assessment
 * @param allowComplaintsForAutomaticAssessments     whether complaints are allowed for automatic assessments
 * @param presentationScoreEnabled                   whether the presentation score is enabled
 * @param secondCorrectionEnabled                    whether a second correction round is enabled
 * @param allowOnlineEditor                          whether the online editor is allowed
 * @param allowOfflineIde                            whether the offline IDE is allowed
 * @param allowOnlineIde                             whether the online IDE is allowed
 * @param staticCodeAnalysisEnabled                  whether static code analysis is enabled
 * @param maxStaticCodeAnalysisPenalty               the maximum static code analysis penalty
 * @param showTestNamesToStudents                    whether test names are shown to students
 * @param releaseTestsWithExampleSolution            whether tests are released with the example solution
 * @param programmingLanguage                        the programming language
 * @param projectType                                the project type (build tool / IDE flavour)
 * @param projectKey                                 the VCS/CI project key of the exercise being imported
 * @param testRepositoryUri                          the URI of the test repository being imported
 * @param buildConfig                                the build configuration
 * @param gradingCriteria                            the structured grading criteria
 * @param competencyLinks                            the competencies of the target course the new exercise is linked to, which the author picks in
 *                                                       the import form; the competencies of the source exercise are not carried over
 * @param auxiliaryRepositories                      the auxiliary repositories
 * @param submissionPolicy                           the submission policy
 * @param plagiarismDetectionConfig                  the plagiarism detection configuration
 * @param course                                     the target course; mutually exclusive with {@code exerciseGroup}
 * @param exerciseGroup                              the target exam exercise group; mutually exclusive with the course
 * @param templateParticipation                      the source template participation reference
 * @param solutionParticipation                      the source solution participation reference
 */
@JsonIgnoreProperties(ignoreUnknown = true)
// bare @JsonInclude(): request bodies must keep nulls and empty collections on the wire, and the shared
// architecture rule forbids spelling out Include.ALWAYS (only NON_EMPTY or no explicit value are allowed)
@JsonInclude()
public record ImportProgrammingExerciseRequestDTO(@Nullable Long id, String title, String shortName, String channelName, String packageName, String problemStatement,
        String gradingInstructions, Set<String> categories, DifficultyLevel difficulty, ExerciseMode mode, TeamAssignmentConfigDTO teamAssignmentConfig, Double maxPoints,
        Double bonusPoints, Double featureBonusPoints, IncludedInOverallScore includedInOverallScore, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate,
        ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate, ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, AssessmentType assessmentType,
        Boolean allowComplaintsForAutomaticAssessments, Boolean presentationScoreEnabled, Boolean secondCorrectionEnabled, Boolean allowOnlineEditor, Boolean allowOfflineIde,
        Boolean allowOnlineIde, Boolean staticCodeAnalysisEnabled, Integer maxStaticCodeAnalysisPenalty, Boolean showTestNamesToStudents, Boolean releaseTestsWithExampleSolution,
        ProgrammingLanguage programmingLanguage, ProjectType projectType, String projectKey, String testRepositoryUri, UpdateProgrammingExerciseBuildConfigDTO buildConfig,
        List<GradingCriterionDTO> gradingCriteria, Set<CompetencyLinkDTO> competencyLinks, List<AuxiliaryRepositoryDTO> auxiliaryRepositories, SubmissionPolicyDTO submissionPolicy,
        PlagiarismDetectionConfigDTO plagiarismDetectionConfig, CourseRefDTO course, ExerciseGroupIdDTO exerciseGroup, SourceParticipationRefDTO templateParticipation,
        SourceParticipationRefDTO solutionParticipation) implements CompetencyLinksHolderDTO, ProgrammingExerciseRequestDTO {

    /**
     * Builds the import request body describing an exercise and the build configuration the import should use. The
     * exercise does not carry that configuration - it is a row of its own that names the exercise - so both are
     * mapped here. A {@code null} configuration leaves the source exercise's in place.
     *
     * @param exercise    the exercise the import should create
     * @param buildConfig the build configuration the request carries, or {@code null} to inherit the source's
     * @return the request body
     */
    public static ImportProgrammingExerciseRequestDTO of(ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig) {
        return of(exercise, buildConfig, null);
    }

    /**
     * Like {@link #of(ProgrammingExercise, ProgrammingExerciseBuildConfig)}, with a submission policy for the new
     * exercise, which is a row of its own as well.
     *
     * @param exercise         the exercise to create
     * @param buildConfig      the build configuration the request carries
     * @param submissionPolicy the submission policy the request carries, or {@code null} for none
     * @return the request body
     */
    public static ImportProgrammingExerciseRequestDTO of(ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig,
            @Nullable SubmissionPolicy submissionPolicy) {
        return of(exercise, buildConfig, submissionPolicy, ExerciseSettingsDTO.NONE);
    }

    /**
     * Like {@link #of(ProgrammingExercise, ProgrammingExerciseBuildConfig, SubmissionPolicy)}, with the other settings
     * that are stored outside the exercise.
     *
     * @param exercise         the exercise to create
     * @param buildConfig      the build configuration the request carries
     * @param submissionPolicy the submission policy the request carries, or {@code null} for none
     * @param settings         the team assignment, plagiarism detection and channel settings the request carries
     * @return the request body
     */
    public static ImportProgrammingExerciseRequestDTO of(ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig,
            @Nullable SubmissionPolicy submissionPolicy, ExerciseSettingsDTO settings) {
        // Every collection below is lazy: a detached exercise carries an uninitialized handle the request must not read.
        List<GradingCriterionDTO> gradingCriteria = Hibernate.isInitialized(exercise.getGradingCriteria()) ? GradingCriterionDTO.ofAll(exercise.getGradingCriteria()) : null;
        Set<CompetencyLinkDTO> competencyLinks = Hibernate.isInitialized(exercise.getCompetencyLinks())
                ? exercise.getCompetencyLinks().stream().map(CompetencyLinkDTO::of).collect(Collectors.toSet())
                : null;
        List<AuxiliaryRepositoryDTO> auxiliaryRepositories = Hibernate.isInitialized(exercise.getAuxiliaryRepositories())
                ? exercise.getAuxiliaryRepositories().stream().map(AuxiliaryRepositoryDTO::of).toList()
                : null;
        var course = exercise.getCourseViaExerciseGroupOrCourseMember();
        Set<String> categories = Hibernate.isInitialized(exercise.getCategories()) ? exercise.getCategories() : null;
        return new ImportProgrammingExerciseRequestDTO(exercise.getId(), exercise.getTitle(), exercise.getShortName(), settings.channelName(), exercise.getPackageName(),
                exercise.getProblemStatement(), exercise.getGradingInstructions(), categories, exercise.getDifficulty(), exercise.getMode(), settings.teamAssignmentConfig(),
                exercise.getMaxPoints(), exercise.getBonusPoints(), exercise.getFeatureBonusPoints(), exercise.getIncludedInOverallScore(), exercise.getReleaseDate(),
                exercise.getStartDate(), exercise.getDueDate(), exercise.getAssessmentDueDate(), exercise.getExampleSolutionPublicationDate(),
                exercise.getBuildAndTestStudentSubmissionsAfterDueDate(), exercise.getAssessmentType(), exercise.getAllowComplaintsForAutomaticAssessments(),
                exercise.getPresentationScoreEnabled(), exercise.getSecondCorrectionEnabled(), exercise.isAllowOnlineEditor(), exercise.isAllowOfflineIde(),
                exercise.isAllowOnlineIde(), exercise.isStaticCodeAnalysisEnabled(), exercise.getMaxStaticCodeAnalysisPenalty(), exercise.getShowTestNamesToStudents(),
                exercise.isReleaseTestsWithExampleSolution(), exercise.getProgrammingLanguage(), exercise.getProjectType(), exercise.getProjectKey(),
                exercise.getTestRepositoryUri(), UpdateProgrammingExerciseBuildConfigDTO.of(buildConfig), gradingCriteria, competencyLinks, auxiliaryRepositories,
                SubmissionPolicyDTO.of(submissionPolicy), settings.plagiarismDetectionConfig(),
                exercise.isCourseExercise() && course != null ? new CourseRefDTO(course.getId(), null, null, null) : null,
                exercise.getExerciseGroup() == null ? null : new ExerciseGroupIdDTO(exercise.getExerciseGroup().getId()), null, null);
    }

    /**
     * Copies the exercise details without their id: the record is immutable, and the exported id belongs to the source instance.
     *
     * @return the same details with a {@code null} id
     */
    public ImportProgrammingExerciseRequestDTO withoutId() {
        return new ImportProgrammingExerciseRequestDTO(null, title, shortName, channelName, packageName, problemStatement, gradingInstructions, categories, difficulty, mode,
                teamAssignmentConfig, maxPoints, bonusPoints, featureBonusPoints, includedInOverallScore, releaseDate, startDate, dueDate, assessmentDueDate,
                exampleSolutionPublicationDate, buildAndTestStudentSubmissionsAfterDueDate, assessmentType, allowComplaintsForAutomaticAssessments, presentationScoreEnabled,
                secondCorrectionEnabled, allowOnlineEditor, allowOfflineIde, allowOnlineIde, staticCodeAnalysisEnabled, maxStaticCodeAnalysisPenalty, showTestNamesToStudents,
                releaseTestsWithExampleSolution, programmingLanguage, projectType, projectKey, testRepositoryUri, buildConfig, gradingCriteria, competencyLinks,
                auxiliaryRepositories, submissionPolicy, plagiarismDetectionConfig, course, exerciseGroup, templateParticipation, solutionParticipation);
    }

    /**
     * Reference to a source template or solution participation. The from-file import reads the repository URI off the
     * JSON part to rewrite legacy project names; the plain import ignores it. The wire property name comes from the
     * enclosing record's component, so both slots share one record.
     *
     * @param id            the participation id
     * @param repositoryUri the URI of the participation's repository
     * @param buildPlanId   the id of the participation's build plan
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    // bare @JsonInclude(): request bodies must keep nulls and empty collections on the wire, and the shared
    // architecture rule forbids spelling out Include.ALWAYS (only NON_EMPTY or no explicit value are allowed)
    @JsonInclude()
    public record SourceParticipationRefDTO(Long id, String repositoryUri, String buildPlanId) {
    }

    /**
     * Builds the transient {@link ProgrammingExercise} the import pipeline works on. Null collections map to empty
     * ones because the client's {@code NON_EMPTY} serialization drops empty lists.
     * <p>
     * Competency links are deliberately not bound here, because a link needs a managed competency and only
     * {@code CompetencyExerciseLinkService} can resolve one. All three import handlers call that service, so the
     * competencies the author picked in the form are created with the exercise.
     *
     * @return the transient exercise described by this request
     */
    public ProgrammingExercise toEntity() {
        ProgrammingExercise exercise = new ProgrammingExercise();
        ProgrammingExerciseRequestDTO.applyCommonFields(this, exercise);
        // The three collections below are where import and create deliberately differ: import normalizes a missing
        // collection to an empty one, create leaves it at the entity default.
        exercise.setCategories(categories == null ? new HashSet<>() : new HashSet<>(categories));
        // A list, not a set, on the wire: the export nulls the criterion and instruction ids, and GradingCriterionDTO
        // is a record with value equality, so a set would merge two criteria that only differ by id and drop a rubric
        // row. The entities are distinct even without ids, so they only go into a set once they are built.
        exercise.setGradingCriteria(GradingCriterionDTO.toEntities(gradingCriteria));
        exercise.setAuxiliaryRepositories(new LinkedHashSet<>());
        if (auxiliaryRepositories != null) {
            List<AuxiliaryRepository> repositories = auxiliaryRepositories.stream().map(AuxiliaryRepositoryDTO::toEntity).toList();
            repositories.forEach(exercise::addAuxiliaryRepository);
        }
        exercise.setTestRepositoryUri(testRepositoryUri);
        if (templateParticipation != null) {
            TemplateProgrammingExerciseParticipation participation = new TemplateProgrammingExerciseParticipation();
            participation.setId(templateParticipation.id());
            participation.setRepositoryUri(templateParticipation.repositoryUri());
            participation.setBuildPlanId(templateParticipation.buildPlanId());
            exercise.setTemplateParticipation(participation);
        }
        if (solutionParticipation != null) {
            SolutionProgrammingExerciseParticipation participation = new SolutionProgrammingExerciseParticipation();
            participation.setId(solutionParticipation.id());
            participation.setRepositoryUri(solutionParticipation.repositoryUri());
            participation.setBuildPlanId(solutionParticipation.buildPlanId());
            exercise.setSolutionParticipation(participation);
        }
        return exercise;
    }
}
