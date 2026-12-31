package de.tum.cit.aet.artemis.programming.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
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
        return exercise == null ? null
                : ofForManagement(ProgrammingExerciseDetailsDTO.of(exercise), relationsOf(exercise), buildConfig, submissionPolicy, settings, gradingInstructionFeedbackUsed);
    }

    /**
     * Creates the response like {@link #ofForManagement(ProgrammingExercise, ProgrammingExerciseBuildConfig, SubmissionPolicy, ExerciseSettingsDTO, boolean)} from selected
     * values.
     *
     * @param exercise                       the selected exercise
     * @param relations                      its collections and participations
     * @param buildConfig                    its build configuration, or {@code null} when the response does not carry one
     * @param submissionPolicy               its submission policy, or {@code null} when it has none or the response does not carry it
     * @param settings                       its team assignment, plagiarism detection and channel settings
     * @param gradingInstructionFeedbackUsed whether feedback already refers to one of its grading instructions
     * @return the corresponding DTO
     */
    public static ProgrammingExerciseResponseDTO ofForManagement(ProgrammingExerciseDetailsDTO exercise, ProgrammingExerciseRelationsDTO relations,
            @Nullable ProgrammingExerciseBuildConfig buildConfig, @Nullable SubmissionPolicy submissionPolicy, ExerciseSettingsDTO settings,
            boolean gradingInstructionFeedbackUsed) {
        return of(exercise, relations, UpdateProgrammingExerciseBuildConfigDTO.of(buildConfig), SubmissionPolicyDTO.of(submissionPolicy), settings, gradingInstructionFeedbackUsed);
    }

    /**
     * Creates the response from selected values, without the settings, the submission policy and the channel.
     *
     * @param exercise    the selected exercise
     * @param relations   its collections and participations
     * @param buildConfig its build configuration, or {@code null} when the response does not carry one
     * @return the corresponding DTO
     */
    public static ProgrammingExerciseResponseDTO of(ProgrammingExerciseDetailsDTO exercise, ProgrammingExerciseRelationsDTO relations,
            @Nullable ProgrammingExerciseBuildConfig buildConfig) {
        return ofForManagement(exercise, relations, buildConfig, null, ExerciseSettingsDTO.NONE, false);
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
        return exercise == null ? null : forExport(ProgrammingExerciseDetailsDTO.of(exercise), relationsOf(exercise), buildConfig, submissionPolicy, settings);
    }

    /**
     * Creates the record like {@link #forExport(ProgrammingExercise, ProgrammingExerciseBuildConfig, SubmissionPolicy, ExerciseSettingsDTO)} from selected values.
     *
     * @param exercise         the selected exercise
     * @param relations        its collections and participations
     * @param buildConfig      its build configuration
     * @param submissionPolicy its submission policy, or {@code null} if it has none
     * @param settings         its team assignment and plagiarism detection settings
     * @return the corresponding DTO
     */
    public static ProgrammingExerciseResponseDTO forExport(ProgrammingExerciseDetailsDTO exercise, ProgrammingExerciseRelationsDTO relations,
            @Nullable ProgrammingExerciseBuildConfig buildConfig, @Nullable SubmissionPolicy submissionPolicy, ExerciseSettingsDTO settings) {
        // Every id left out here is the identity of a row of this instance. The importer reading the file creates a new
        // exercise, and each of these records is mapped by a toEntity() that copies the id onto what it creates.
        var buildConfigDto = UpdateProgrammingExerciseBuildConfigDTO.of(buildConfig);
        var submissionPolicyDto = SubmissionPolicyDTO.of(submissionPolicy);
        return of(exercise, relations.forExport(), buildConfigDto == null ? null : buildConfigDto.withoutId(), submissionPolicyDto == null ? null : submissionPolicyDto.withoutId(),
                settings.withoutIds(), false);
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
        return exercise == null ? null
                : of(ProgrammingExerciseDetailsDTO.of(exercise), relationsOf(exercise), UpdateProgrammingExerciseBuildConfigDTO.ofBuildTimeWindow(buildTimeWindow), null,
                        ExerciseSettingsDTO.NONE, false);
    }

    /**
     * Maps what is loaded of the collections and participations of an exercise.
     */
    private static ProgrammingExerciseRelationsDTO relationsOf(ProgrammingExercise exercise) {
        // A list, not a set: the export projection nulls the criterion and instruction ids, and GradingCriterionDTO is
        // a record with value equality, so a set would merge two stored criteria that only differ by id and silently
        // drop a rubric row.
        List<GradingCriterionDTO> gradingCriteria = GradingCriterionDTO.ofAllIfInitialized(exercise.getGradingCriteria());

        List<AuxiliaryRepositoryDTO> auxiliaryRepositories = null;
        if (exercise.getAuxiliaryRepositories() != null && Hibernate.isInitialized(exercise.getAuxiliaryRepositories())) {
            auxiliaryRepositories = exercise.getAuxiliaryRepositories().stream().map(AuxiliaryRepositoryDTO::of).toList();
        }

        List<ProgrammingExerciseStudentParticipationDTO> studentParticipations = null;
        if (exercise.getStudentParticipations() != null && Hibernate.isInitialized(exercise.getStudentParticipations())) {
            // The nested exercise is left null on purpose: it is this very exercise (cycle break).
            studentParticipations = exercise.getStudentParticipations().stream().filter(ProgrammingExerciseStudentParticipation.class::isInstance)
                    .map(ProgrammingExerciseStudentParticipation.class::cast).map(ProgrammingExerciseStudentParticipationDTO::of).toList();
        }

        return new ProgrammingExerciseRelationsDTO(copyCategories(exercise), gradingCriteria, CompetencyLinkDTO.ofAllIfInitialized(exercise.getCompetencyLinks()),
                auxiliaryRepositories, TemplateSolutionParticipationDTO.ofTemplate(exercise.getLoadedTemplateParticipation()),
                TemplateSolutionParticipationDTO.ofSolution(exercise.getLoadedSolutionParticipation()), studentParticipations);
    }

    private static ProgrammingExerciseResponseDTO of(ProgrammingExerciseDetailsDTO exercise, ProgrammingExerciseRelationsDTO relations,
            @Nullable UpdateProgrammingExerciseBuildConfigDTO buildConfig, @Nullable SubmissionPolicyDTO submissionPolicy, ExerciseSettingsDTO settings,
            boolean gradingInstructionFeedbackUsed) {
        return new ProgrammingExerciseResponseDTO(exercise.id(), TYPE, exercise.title(), exercise.shortName(), settings.channelName(), exercise.problemStatement(),
                relations.categories(), exercise.difficulty(), exercise.mode(), exercise.teamMode(), settings.teamAssignmentConfig(), exercise.maxPoints(), exercise.bonusPoints(),
                exercise.includedInOverallScore(), exercise.releaseDate(), exercise.startDate(), exercise.dueDate(), exercise.assessmentDueDate(),
                exercise.exampleSolutionPublicationDate(), exercise.buildAndTestStudentSubmissionsAfterDueDate(), exercise.assessmentType(),
                exercise.allowComplaintsForAutomaticAssessments(), exercise.presentationScoreEnabled(), exercise.secondCorrectionEnabled(), exercise.gradingInstructions(),
                relations.gradingCriteria(), relations.competencyLinks(), settings.plagiarismDetectionConfig(), exercise.programmingLanguage(), exercise.packageName(),
                exercise.projectType(), exercise.projectKey(), exercise.testRepositoryUri(), exercise.staticCodeAnalysisEnabled(), exercise.maxStaticCodeAnalysisPenalty(),
                exercise.showTestNamesToStudents(), exercise.releaseTestsWithExampleSolution(), exercise.testCasesChanged(), exercise.allowOnlineEditor(),
                exercise.allowOfflineIde(), exercise.allowOnlineIde(), gradingInstructionFeedbackUsed, buildConfig, submissionPolicy, exercise.course(), exercise.exerciseGroup(),
                relations.templateParticipation(), relations.solutionParticipation(), exercise.exerciseVariantGroup(), relations.studentParticipations(),
                relations.auxiliaryRepositories(), ExerciseType.PROGRAMMING, exercise.visibleToStudents(), exercise.defaultTestCaseVisibility());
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
