package de.tum.cit.aet.artemis.programming.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.course.dto.CourseManagementExerciseDTO;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.programming.domain.BuildTimeWindow;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;

/**
 * The single response record for a programming exercise.
 * <p>
 * There is deliberately one full record with {@link Hibernate#isInitialized(Object)}-guarded nullable sub-graphs
 * rather than one variant per endpoint: all single-exercise endpoints feed the same client pipelines (the response
 * processing, the request-builder that rebuilds an update body from a loaded exercise, the access-rights
 * computation), and divergent sibling shapes are the documented regression class of this migration. With
 * {@code NON_EMPTY}, "variant" simply means "sub-graph absent" — exactly how the entity serializes uninitialized lazy
 * relations today.
 * <p>
 * The nested {@code course} and {@code exerciseGroup} objects must never be flattened to ids: the client computes
 * access rights from the nested course and exam navigation walks {@code exerciseGroup.exam.course}.
 *
 * @param id                                         the exercise id
 * @param type                                       the constant discriminator {@code "programming"}
 * @param title                                      the exercise title
 * @param shortName                                  the exercise short name
 * @param channelName                                the name of the associated communication channel
 * @param problemStatement                           the problem statement (markdown)
 * @param categories                                 the exercise categories as JSON-encoded strings
 * @param difficulty                                 the difficulty level
 * @param mode                                       individual or team mode
 * @param teamMode                                   whether the exercise is a team exercise
 * @param teamAssignmentConfig                       the team assignment configuration
 * @param maxPoints                                  the achievable points
 * @param bonusPoints                                the achievable bonus points
 * @param includedInOverallScore                     how the exercise counts towards the course score
 * @param releaseDate                                when the exercise is released
 * @param startDate                                  when the exercise starts
 * @param dueDate                                    when the exercise is due
 * @param assessmentDueDate                          when the assessment is due
 * @param exampleSolutionPublicationDate             when the example solution becomes visible
 * @param buildAndTestStudentSubmissionsAfterDueDate when student submissions are built and tested after the due date
 * @param assessmentType                             automatic, semi-automatic or manual assessment
 * @param allowComplaintsForAutomaticAssessments     whether complaints are allowed for automatic assessments
 * @param presentationScoreEnabled                   whether the presentation score is enabled
 * @param secondCorrectionEnabled                    whether a second correction round is enabled
 * @param gradingInstructions                        the unstructured grading instructions
 * @param gradingCriteria                            the structured grading criteria; {@code null} when not loaded
 * @param competencyLinks                            the linked competencies; {@code null} when not loaded
 * @param plagiarismDetectionConfig                  the plagiarism detection configuration
 * @param programmingLanguage                        the programming language
 * @param packageName                                the package name of the exercise
 * @param projectType                                the project type (build tool / IDE flavour)
 * @param projectKey                                 the VCS/CI project key
 * @param testRepositoryUri                          the URI of the test repository
 * @param staticCodeAnalysisEnabled                  whether static code analysis is enabled
 * @param maxStaticCodeAnalysisPenalty               the maximum static code analysis penalty
 * @param showTestNamesToStudents                    whether test names are shown to students
 * @param releaseTestsWithExampleSolution            whether tests are released with the example solution
 * @param testCasesChanged                           whether the test cases changed since the last build
 * @param allowOnlineEditor                          whether the online editor is allowed
 * @param allowOfflineIde                            whether the offline IDE is allowed
 * @param allowOnlineIde                             whether the online IDE is allowed
 * @param gradingInstructionFeedbackUsed             whether structured grading instructions were used in feedback
 * @param buildConfig                                the build configuration
 * @param submissionPolicy                           the submission policy
 * @param course                                     the nested course; populated for course exercises
 * @param exerciseGroup                              the nested exercise group; populated for exam exercises
 * @param templateParticipation                      the template participation
 * @param solutionParticipation                      the solution participation
 * @param exerciseVariantGroup                       the variant group owning the shared timeline, when fetched
 * @param studentParticipations                      the student participations; {@code null} when not loaded
 * @param auxiliaryRepositories                      the auxiliary repositories; {@code null} when not loaded
 * @param exerciseType                               the constant exercise-type discriminator {@code "programming"};
 *                                                       the entity serialized it next to the Jackson subtype id
 *                                                       {@code type}, so both stay on the wire
 * @param visibleToStudents                          whether the exercise is already visible to students; computed
 *                                                       from the release date, {@code false} for exam exercises
 * @param defaultTestCaseVisibility                  the visibility new test cases get; derived from course vs. exam
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseResponseDTO(Long id, String type, String title, String shortName, String channelName, String problemStatement, Set<String> categories,
        DifficultyLevel difficulty, ExerciseMode mode, Boolean teamMode, TeamAssignmentConfigDTO teamAssignmentConfig, Double maxPoints, Double bonusPoints,
        IncludedInOverallScore includedInOverallScore, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate,
        ZonedDateTime exampleSolutionPublicationDate, ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, AssessmentType assessmentType,
        Boolean allowComplaintsForAutomaticAssessments, Boolean presentationScoreEnabled, Boolean secondCorrectionEnabled, String gradingInstructions,
        List<GradingCriterionDTO> gradingCriteria, Set<CompetencyLinkDTO> competencyLinks, PlagiarismDetectionConfigDTO plagiarismDetectionConfig,
        ProgrammingLanguage programmingLanguage, String packageName, ProjectType projectType, String projectKey, String testRepositoryUri, Boolean staticCodeAnalysisEnabled,
        Integer maxStaticCodeAnalysisPenalty, Boolean showTestNamesToStudents, Boolean releaseTestsWithExampleSolution, Boolean testCasesChanged, Boolean allowOnlineEditor,
        Boolean allowOfflineIde, Boolean allowOnlineIde, Boolean gradingInstructionFeedbackUsed, UpdateProgrammingExerciseBuildConfigDTO buildConfig,
        SubmissionPolicyDTO submissionPolicy, ProgrammingExerciseCourseDTO course, ProgrammingExerciseExamGroupDTO exerciseGroup,
        TemplateSolutionParticipationDTO templateParticipation, TemplateSolutionParticipationDTO solutionParticipation, ExerciseVariantGroupReferenceDTO exerciseVariantGroup,
        List<ProgrammingExerciseStudentParticipationDTO> studentParticipations, List<AuxiliaryRepositoryDTO> auxiliaryRepositories, ExerciseType exerciseType,
        boolean visibleToStudents, Visibility defaultTestCaseVisibility) implements Serializable, CourseManagementExerciseDTO {

    /**
     * The constant Jackson subtype id of {@link ProgrammingExercise}.
     */
    public static final String TYPE = "programming";

    /**
     * Creates a {@link ProgrammingExerciseResponseDTO} from the given exercise. Every lazy slot is guarded, so
     * uninitialized relations map to {@code null} instead of throwing.
     *
     * @param exercise the exercise to convert (may be {@code null})
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingExerciseResponseDTO of(ProgrammingExercise exercise) {
        return of(exercise, null);
    }

    /**
     * Creates a {@link ProgrammingExerciseResponseDTO} from the given exercise and its build configuration. The
     * configuration is a row of its own that names the exercise, so the endpoints whose clients read it pass it in;
     * the others leave it out rather than spend a query on it.
     *
     * @param exercise    the exercise to convert (may be {@code null})
     * @param buildConfig its build configuration, or {@code null} when the response does not carry one
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingExerciseResponseDTO of(ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig) {
        return of(exercise, buildConfig, null);
    }

    /**
     * Creates a {@link ProgrammingExerciseResponseDTO} from the given exercise, its build configuration and its submission
     * policy. Like the build configuration, the policy is a row of its own that names the exercise, so the endpoints whose
     * clients read it pass it in.
     *
     * @param exercise         the exercise to convert (may be {@code null})
     * @param buildConfig      its build configuration, or {@code null} when the response does not carry one
     * @param submissionPolicy its submission policy, or {@code null} when it has none or the response does not carry it
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingExerciseResponseDTO of(ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig,
            @Nullable SubmissionPolicy submissionPolicy) {
        return of(exercise, buildConfig, submissionPolicy, ExerciseSettingsDTO.NONE);
    }

    /**
     * Creates a {@link ProgrammingExerciseResponseDTO} from the given exercise and everything that is stored outside it.
     *
     * @param exercise         the exercise to convert (may be {@code null})
     * @param buildConfig      its build configuration, or {@code null} when the response does not carry one
     * @param submissionPolicy its submission policy, or {@code null} when it has none or the response does not carry it
     * @param settings         its team assignment, plagiarism detection and channel settings
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingExerciseResponseDTO of(ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig, @Nullable SubmissionPolicy submissionPolicy,
            ExerciseSettingsDTO settings) {
        return ofForManagement(exercise, buildConfig, submissionPolicy, settings, false);
    }

    /**
     * Creates the response for the pages on which the exercise is managed, which also warn about changes of grading instructions that are already in use.
     *
     * @param exercise                       the exercise to convert (may be {@code null})
     * @param buildConfig                    its build configuration, or {@code null} when the response does not carry one
     * @param submissionPolicy               its submission policy, or {@code null} when it has none or the response does not carry it
     * @param settings                       its team assignment, plagiarism detection and channel settings
     * @param gradingInstructionFeedbackUsed whether feedback already refers to one of its grading instructions
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingExerciseResponseDTO ofForManagement(ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig,
            @Nullable SubmissionPolicy submissionPolicy, ExerciseSettingsDTO settings, boolean gradingInstructionFeedbackUsed) {
        return of(exercise, UpdateProgrammingExerciseBuildConfigDTO.of(buildConfig), SubmissionPolicyDTO.of(submissionPolicy), settings, gradingInstructionFeedbackUsed, false,
                null, null);
    }

    /**
     * Creates a {@link ProgrammingExerciseResponseDTO} whose template and solution results carry all their feedback. The other factories only map their stored feedback, if it
     * is loaded, and not the automatic feedback of the tests and the static code analysis.
     *
     * @param exercise              the exercise to convert
     * @param buildConfig           its build configuration
     * @param feedbackByResultId    the feedback items of the results of the template and solution participation by result id
     * @param studentParticipations the student participations to report
     * @return the corresponding DTO
     */
    public static ProgrammingExerciseResponseDTO ofWithFeedback(ProgrammingExercise exercise, ProgrammingExerciseBuildConfig buildConfig,
            Map<Long, List<FeedbackItemDTO>> feedbackByResultId, List<ProgrammingExerciseStudentParticipationDTO> studentParticipations) {
        return of(exercise, UpdateProgrammingExerciseBuildConfigDTO.of(buildConfig), null, ExerciseSettingsDTO.NONE, false, false, feedbackByResultId, studentParticipations);
    }

    /**
     * Creates the record written into the exercise details file of an export or an archive. It is the response record
     * without the ids of everything nested in it: the plagiarism detection configuration, the team assignment
     * configuration, the build configuration, the submission policy, the grading criteria with their instructions, the
     * auxiliary repositories and the template and solution participations. The file is read back by another instance,
     * which creates a new exercise from it, and every one of those records is bound by a {@code toEntity()} that
     * copies the id through. An importer of any version would otherwise reach persistence with the identity of the
     * exported exercise's rows - and the creation rejects an auxiliary repository that already has an id outright.
     * <p>
     * The exercise's own id stays: the import drops it, and the archive names the exercise it came from. The course
     * and exercise group references keep their ids as well, because they point at rows the importing instance
     * replaces with its own target anyway.
     * <p>
     * The student participations are left out and the template and solution participations lose their submissions:
     * the file is handed to another instance, the import reads none of it, and student work has no business in an
     * exercise export.
     *
     * @param exercise         the exercise to export (may be {@code null})
     * @param buildConfig      its build configuration, which is stored separately and read by the caller
     * @param submissionPolicy its submission policy, which is stored separately and read by the caller, or {@code null} if it has none
     * @param settings         its team assignment and plagiarism detection settings, which are stored separately and read by the caller
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingExerciseResponseDTO forExport(ProgrammingExercise exercise, @Nullable ProgrammingExerciseBuildConfig buildConfig,
            @Nullable SubmissionPolicy submissionPolicy, ExerciseSettingsDTO settings) {
        return of(exercise, UpdateProgrammingExerciseBuildConfigDTO.of(buildConfig), SubmissionPolicyDTO.of(submissionPolicy), settings.withoutIds(), false, true, null, null);
    }

    /**
     * Creates the response for a student: like {@link #of(ProgrammingExercise)}, but with the build time window of the exercise as the only part of the build
     * configuration, because the students' pages tell them why a push is not built.
     *
     * @param exercise        the exercise to convert (may be {@code null})
     * @param buildTimeWindow the build time window of the exercise, {@code null} if pushes are always built
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ProgrammingExerciseResponseDTO ofForStudent(ProgrammingExercise exercise, @Nullable BuildTimeWindow buildTimeWindow) {
        return of(exercise, UpdateProgrammingExerciseBuildConfigDTO.ofBuildTimeWindow(buildTimeWindow), null, ExerciseSettingsDTO.NONE, false, false, null, null);
    }

    private static ProgrammingExerciseResponseDTO of(ProgrammingExercise exercise, @Nullable UpdateProgrammingExerciseBuildConfigDTO buildConfigDto,
            @Nullable SubmissionPolicyDTO submissionPolicyDto, ExerciseSettingsDTO settings, boolean gradingInstructionFeedbackUsed, boolean forExport,
            @Nullable Map<Long, List<FeedbackItemDTO>> feedbackByResultId, @Nullable List<ProgrammingExerciseStudentParticipationDTO> selectedStudentParticipations) {
        if (exercise == null) {
            return null;
        }
        UpdateProgrammingExerciseBuildConfigDTO buildConfig = buildConfigDto;
        SubmissionPolicyDTO submissionPolicy = submissionPolicyDto;

        ProgrammingExerciseCourseDTO course = ProgrammingExerciseCourseDTO.ofCourseExercise(exercise);
        ProgrammingExerciseExamGroupDTO exerciseGroup = ProgrammingExerciseExamGroupDTO.ofExamExercise(exercise);
        Set<String> categories = copyCategories(exercise);

        // A list, not a set: the export projection nulls the criterion and instruction ids, and GradingCriterionDTO is
        // a record with value equality, so a set would merge two stored criteria that only differ by id and silently
        // drop a rubric row.
        List<GradingCriterionDTO> gradingCriteria = null;
        Set<GradingCriterion> criteria = exercise.getGradingCriteria();
        if (criteria != null && Hibernate.isInitialized(criteria)) {
            gradingCriteria = GradingCriterionDTO.ofAll(criteria);
        }

        Set<CompetencyLinkDTO> competencyLinks = null;
        Set<CompetencyExerciseLink> links = exercise.getCompetencyLinks();
        if (links != null && Hibernate.isInitialized(links)) {
            competencyLinks = links.isEmpty() ? Set.of() : links.stream().map(CompetencyLinkDTO::of).collect(Collectors.toSet());
        }

        List<AuxiliaryRepositoryDTO> auxiliaryRepositories = null;
        if (exercise.getAuxiliaryRepositories() != null && Hibernate.isInitialized(exercise.getAuxiliaryRepositories())) {
            auxiliaryRepositories = exercise.getAuxiliaryRepositories().stream().map(AuxiliaryRepositoryDTO::of).toList();
        }

        List<ProgrammingExerciseStudentParticipationDTO> studentParticipations = selectedStudentParticipations;
        if (studentParticipations == null && exercise.getStudentParticipations() != null && Hibernate.isInitialized(exercise.getStudentParticipations())) {
            // The nested exercise is left null on purpose: it is this very exercise (cycle break).
            studentParticipations = exercise.getStudentParticipations().stream().filter(ProgrammingExerciseStudentParticipation.class::isInstance)
                    .map(ProgrammingExerciseStudentParticipation.class::cast).map(ProgrammingExerciseStudentParticipationDTO::of).toList();
        }

        TemplateSolutionParticipationDTO templateParticipation = TemplateSolutionParticipationDTO.ofTemplate(exercise.getLoadedTemplateParticipation(), feedbackByResultId);
        TemplateSolutionParticipationDTO solutionParticipation = TemplateSolutionParticipationDTO.ofSolution(exercise.getLoadedSolutionParticipation(), feedbackByResultId);

        if (forExport) {
            // Every id below is the identity of a row of this instance. The importer reading the file creates a new
            // exercise, and each of these records is mapped by a toEntity() that copies the id onto what it creates.
            buildConfig = buildConfig == null ? null : buildConfig.withoutId();
            submissionPolicy = submissionPolicy == null ? null : submissionPolicy.withoutId();
            gradingCriteria = gradingCriteria == null ? null : gradingCriteria.stream().map(GradingCriterionDTO::withoutIds).toList();
            auxiliaryRepositories = auxiliaryRepositories == null ? null : auxiliaryRepositories.stream().map(AuxiliaryRepositoryDTO::withoutId).toList();
            templateParticipation = templateParticipation == null ? null : templateParticipation.forExport();
            solutionParticipation = solutionParticipation == null ? null : solutionParticipation.forExport();
            // No export query loads them today, so this only keeps a later caller with a wider graph from writing
            // student logins, submissions and results into a file that is handed to another instance.
            studentParticipations = null;
        }

        return new ProgrammingExerciseResponseDTO(exercise.getId(), TYPE, exercise.getTitle(), exercise.getShortName(), settings.channelName(), exercise.getProblemStatement(),
                categories, exercise.getDifficulty(), exercise.getMode(), exercise.isTeamMode(), settings.teamAssignmentConfig(), exercise.getMaxPoints(),
                exercise.getBonusPoints(), exercise.getIncludedInOverallScore(), exercise.getReleaseDate(), exercise.getStartDate(), exercise.getDueDate(),
                exercise.getAssessmentDueDate(), exercise.getExampleSolutionPublicationDate(), exercise.getBuildAndTestStudentSubmissionsAfterDueDate(),
                exercise.getAssessmentType(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getPresentationScoreEnabled(), exercise.getSecondCorrectionEnabled(),
                exercise.getGradingInstructions(), gradingCriteria, competencyLinks, settings.plagiarismDetectionConfig(), exercise.getProgrammingLanguage(),
                exercise.getPackageName(), exercise.getProjectType(), exercise.getProjectKey(), exercise.getTestRepositoryUri(), exercise.isStaticCodeAnalysisEnabled(),
                exercise.getMaxStaticCodeAnalysisPenalty(), exercise.getShowTestNamesToStudents(), exercise.isReleaseTestsWithExampleSolution(), exercise.getTestCasesChanged(),
                exercise.isAllowOnlineEditor(), exercise.isAllowOfflineIde(), exercise.isAllowOnlineIde(), gradingInstructionFeedbackUsed, buildConfig, submissionPolicy, course,
                exerciseGroup, templateParticipation, solutionParticipation, ExerciseVariantGroupReferenceDTO.ofNullable(exercise.getExerciseVariantGroup()), studentParticipations,
                auxiliaryRepositories, exercise.getExerciseType(), exercise.isVisibleToStudents(), exercise.getDefaultTestCaseVisibility());
    }

    /**
     * The response for a user who does not teach the course: without the grading instructions and criteria, which are written for assessors, without the locations of
     * the test, template, solution and auxiliary repositories and their build plans, and without the plagiarism detection configuration. The build configuration stays, as it
     * is already reduced to what the online editor needs, such as the build time window.
     *
     * @return a copy without the content that is meant for the teaching staff
     */
    public ProgrammingExerciseResponseDTO withoutStaffContent() {
        return new ProgrammingExerciseResponseDTO(id, type, title, shortName, channelName, problemStatement, categories, difficulty, mode, teamMode, teamAssignmentConfig,
                maxPoints, bonusPoints, includedInOverallScore, releaseDate, startDate, dueDate, assessmentDueDate, exampleSolutionPublicationDate,
                buildAndTestStudentSubmissionsAfterDueDate, assessmentType, allowComplaintsForAutomaticAssessments, presentationScoreEnabled, secondCorrectionEnabled, null, null,
                competencyLinks, null, programmingLanguage, packageName, projectType, projectKey, null, staticCodeAnalysisEnabled, maxStaticCodeAnalysisPenalty,
                showTestNamesToStudents, releaseTestsWithExampleSolution, testCasesChanged, allowOnlineEditor, allowOfflineIde, allowOnlineIde, gradingInstructionFeedbackUsed,
                buildConfig, submissionPolicy, course, exerciseGroup, templateParticipation == null ? null : templateParticipation.withoutRepository(),
                solutionParticipation == null ? null : solutionParticipation.withoutRepository(), exerciseVariantGroup, studentParticipations, null, exerciseType,
                visibleToStudents, defaultTestCaseVisibility);
    }

    /**
     * Copies the exercise categories into a detached set. {@code categories} is a LAZY {@code @ElementCollection}:
     * the live Hibernate collection must never be stored in a record, because a {@code toString()} after the session
     * closed would throw.
     *
     * @param exercise the exercise being mapped
     * @return a copy of the categories, or {@code null} when they are not loaded
     */
    static Set<String> copyCategories(ProgrammingExercise exercise) {
        if (exercise.getCategories() == null || !Hibernate.isInitialized(exercise.getCategories())) {
            return null;
        }
        return Set.copyOf(exercise.getCategories());
    }
}
