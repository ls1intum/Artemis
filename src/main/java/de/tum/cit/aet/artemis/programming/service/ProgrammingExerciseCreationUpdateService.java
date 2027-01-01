package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.programming.domain.build.BuildPlanType.SOLUTION;
import static de.tum.cit.aet.artemis.programming.domain.build.BuildPlanType.TEMPLATE;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.atlas.dto.metrics.ExerciseProgressSnapshotDTO;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.ModuleFeatureService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.InitialCommitAuthorDTO;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.CompetencyExerciseLinkService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.localci.service.AutomaticAfterDueDateService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.RepositoryReopenService;
import de.tum.cit.aet.artemis.localvc.service.StaffGitTokenService;
import de.tum.cit.aet.artemis.localvc.service.vcs.VersionControlService;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseTimelineUpdateDTO;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;
import de.tum.cit.aet.artemis.programming.repository.TemplateProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.structureoraclegenerator.OracleGenerator;

@Service
@Profile(PROFILE_CORE)
@Lazy
public class ProgrammingExerciseCreationUpdateService {

    private static final Logger log = LoggerFactory.getLogger(ProgrammingExerciseCreationUpdateService.class);

    @Value("${artemis.version-control.default-branch:main}")
    private String defaultBranch;

    private final ProgrammingExerciseRepositoryService programmingExerciseRepositoryService;

    private final ProgrammingSubmissionService programmingSubmissionService;

    private final ExerciseService exerciseService;

    private final ChannelService channelService;

    private final ProgrammingExerciseTaskService programmingExerciseTaskService;

    private final ProgrammingExerciseBuildPlanService programmingExerciseBuildPlanService;

    private final ProgrammingExerciseCreationScheduleService programmingExerciseCreationScheduleService;

    private final ProgrammingExerciseAtlasIrisService programmingExerciseAtlasIrisService;

    private final ModuleFeatureService moduleFeatureService;

    private final Optional<VersionControlService> versionControlService;

    private final GitService gitService;

    private final ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    private final UserRepository userRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final TemplateProgrammingExerciseParticipationRepository templateProgrammingExerciseParticipationRepository;

    private final SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository;

    private final AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    private final CompetencyExerciseLinkService competencyExerciseLinkService;

    private final Optional<AutomaticAfterDueDateService> automaticAfterDueDateService;

    private final StaffGitTokenService staffGitTokenService;

    private final TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    private final PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    private final ExerciseConfigurationService exerciseConfigurationService;

    private final CourseConfigurationRepository courseConfigurationRepository;

    private final ParticipationRepository participationRepository;

    private final RepositoryReopenService repositoryReopenService;

    private final SubmissionPolicyRepository submissionPolicyRepository;

    private static final int MAX_PROBLEM_STATEMENT_LENGTH = 100_000;

    /**
     * Computes the automatic build-and-test date without persisting or scheduling anything. Timeline owners use this
     * before saving related entities so their validation agrees with the subsequent programming-exercise update.
     *
     * @param programmingExercise the exercise with the proposed timeline and its build configuration
     * @param buildAndTestOffset  the offset captured before changing the due date, or {@code null} to use LocalCI's default
     * @return the computed date, or {@code null} when no automatic after-due-date phase is configured
     */
    public @Nullable ZonedDateTime computeBuildAndTestDateForTimelineValidation(ProgrammingExercise programmingExercise, @Nullable Duration buildAndTestOffset) {
        if (automaticAfterDueDateService.isEmpty()) {
            return programmingExercise.getDueDate() == null || buildAndTestOffset == null ? null : programmingExercise.getDueDate().plus(buildAndTestOffset);
        }
        var buildConfig = programmingExerciseBuildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(programmingExercise.getId());
        try {
            return automaticAfterDueDateService.orElseThrow().computeBuildAndTestDate(programmingExercise, buildConfig, buildAndTestOffset);
        }
        catch (JacksonException e) {
            throw new BadRequestAlertException("The build plan configuration is invalid for exercise " + programmingExercise.getId(), "programmingExercise",
                    "invalidBuildPlanConfiguration");
        }
    }

    public ProgrammingExerciseCreationUpdateService(ProgrammingExerciseRepositoryService programmingExerciseRepositoryService,
            ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository, ProgrammingSubmissionService programmingSubmissionService,
            UserRepository userRepository, ExerciseService exerciseService, ProgrammingExerciseRepository programmingExerciseRepository, ChannelService channelService,
            ProgrammingExerciseTaskService programmingExerciseTaskService, ProgrammingExerciseBuildPlanService programmingExerciseBuildPlanService,
            ProgrammingExerciseCreationScheduleService programmingExerciseCreationScheduleService, ProgrammingExerciseAtlasIrisService programmingExerciseAtlasIrisService,
            ModuleFeatureService moduleFeatureService, TemplateProgrammingExerciseParticipationRepository templateProgrammingExerciseParticipationRepository,
            SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository, AuxiliaryRepositoryRepository auxiliaryRepositoryRepository,
            Optional<VersionControlService> versionControlService, GitService gitService, CompetencyExerciseLinkService competencyExerciseLinkService,
            Optional<AutomaticAfterDueDateService> automaticAfterDueDateService, StaffGitTokenService staffGitTokenService,
            TeamAssignmentConfigRepository teamAssignmentConfigRepository, PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository,
            ExerciseConfigurationService exerciseConfigurationService, CourseConfigurationRepository courseConfigurationRepository, RepositoryReopenService repositoryReopenService,
            SubmissionPolicyRepository submissionPolicyRepository, ParticipationRepository participationRepository) {
        this.participationRepository = participationRepository;
        this.courseConfigurationRepository = courseConfigurationRepository;
        this.repositoryReopenService = repositoryReopenService;
        this.submissionPolicyRepository = submissionPolicyRepository;
        this.teamAssignmentConfigRepository = teamAssignmentConfigRepository;
        this.plagiarismDetectionConfigRepository = plagiarismDetectionConfigRepository;
        this.exerciseConfigurationService = exerciseConfigurationService;
        this.programmingExerciseRepositoryService = programmingExerciseRepositoryService;
        this.programmingExerciseBuildConfigRepository = programmingExerciseBuildConfigRepository;
        this.programmingSubmissionService = programmingSubmissionService;
        this.userRepository = userRepository;
        this.exerciseService = exerciseService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.channelService = channelService;
        this.programmingExerciseTaskService = programmingExerciseTaskService;
        this.programmingExerciseBuildPlanService = programmingExerciseBuildPlanService;
        this.programmingExerciseCreationScheduleService = programmingExerciseCreationScheduleService;
        this.programmingExerciseAtlasIrisService = programmingExerciseAtlasIrisService;
        this.moduleFeatureService = moduleFeatureService;
        this.templateProgrammingExerciseParticipationRepository = templateProgrammingExerciseParticipationRepository;
        this.solutionProgrammingExerciseParticipationRepository = solutionProgrammingExerciseParticipationRepository;
        this.auxiliaryRepositoryRepository = auxiliaryRepositoryRepository;
        this.versionControlService = versionControlService;
        this.gitService = gitService;
        this.competencyExerciseLinkService = competencyExerciseLinkService;
        this.automaticAfterDueDateService = automaticAfterDueDateService;
        this.staffGitTokenService = staffGitTokenService;
    }

    /**
     * The setting of the course of the exercise that says who authors the first commit of its repositories.
     *
     * @param programmingExercise the exercise that is created
     * @return the setting, or null if the course cannot be resolved or has no configuration, which leaves the exercise creator as the author
     */
    @Nullable
    private InitialCommitAuthorDTO findInitialCommitAuthor(ProgrammingExercise programmingExercise) {
        Course course = programmingExercise.getCourseViaExerciseGroupOrCourseMember();
        if (course == null || course.getId() == null) {
            return null;
        }
        return courseConfigurationRepository.findByCourseId(course.getId()).map(InitialCommitAuthorDTO::of).orElse(null);
    }

    /**
     * Setups the context of a new programming exercise with optional repository cleanup for AI generation.
     *
     * @param programmingExercise The programmingExercise that should be setup
     * @param buildConfig         Its build configuration, which is stored as a row of its own
     * @param submissionPolicy    Its submission policy, which is stored as a row of its own, or null if it has none
     * @param settings            The requested team assignment, plagiarism detection and channel settings, which are stored outside the exercise
     * @param emptyRepositories   if true, clear sources in template, solution, and test repositories after setup
     * @return The new setup exercise
     * @throws GitAPIException If something during the communication with the remote git repository went wrong
     * @throws IOException     If the template files couldn't be read
     */
    public ProgrammingExercise createProgrammingExercise(ProgrammingExercise programmingExercise, ProgrammingExerciseBuildConfig buildConfig,
            @Nullable SubmissionPolicy submissionPolicy, ExerciseSettingsDTO settings, boolean emptyRepositories) throws GitAPIException, IOException {
        return createProgrammingExercise(programmingExercise, buildConfig, submissionPolicy, settings, emptyRepositories, false);
    }

    /**
     * Setups the context of a new programming exercise with optional repository cleanup for AI generation.
     *
     * @param programmingExercise           The programmingExercise that should be setup
     * @param buildConfig                   Its build configuration, which is stored as a row of its own
     * @param submissionPolicy              Its submission policy, which is stored as a row of its own, or null if it has none
     * @param settings                      The requested team assignment, plagiarism detection and channel settings, which are stored outside the exercise
     * @param emptyRepositories             if true, clear sources in template, solution, and test repositories after setup
     * @param skipRepositoryAndBuildTrigger if true, skip repository setups, initial submissions, and build plan setup
     * @return The new setup exercise
     * @throws GitAPIException If something during the communication with the remote git repository went wrong
     * @throws IOException     If the template files couldn't be read
     */
    public ProgrammingExercise createProgrammingExercise(ProgrammingExercise programmingExercise, ProgrammingExerciseBuildConfig buildConfig,
            @Nullable SubmissionPolicy submissionPolicy, ExerciseSettingsDTO settings, boolean emptyRepositories, boolean skipRepositoryAndBuildTrigger)
            throws GitAPIException, IOException {
        if (programmingExercise == null) {
            throw new BadRequestAlertException("ProgrammingExercise must not be null", "ProgrammingExercise", "programmingExerciseNull");
        }
        if (buildConfig == null) {
            throw new BadRequestAlertException("ProgrammingExercise build config must not be null", "ProgrammingExercise", "buildConfigMissing");
        }
        validateProblemStatementLength(programmingExercise.getProblemStatement());
        if (emptyRepositories) {
            validateAiGenerationPreconditions(programmingExercise);
        }
        final User exerciseCreator = userRepository.getUser();

        // The client sends a solution and template participation object (filled with null values) when creating a programming exercise.
        // When saving the object leads to an exception at runtime.
        // As the participations objects are just dummy values representing the data structure in the client, we set this to null.
        // See https://github.com/ls1intum/Artemis/pull/7451/files#r1459228917
        programmingExercise.setSolutionParticipation(null);
        programmingExercise.setTemplateParticipation(null);
        buildConfig.setId(null);

        programmingExerciseBuildPlanService.addDefaultBuildPlanConfigForLocalCI(programmingExercise, buildConfig);
        if (programmingExercise.isCourseExercise()) {
            prepareAndValidateTimelineForUpdate(programmingExercise, buildConfig, null);
        }
        else {
            programmingExercise.validateDates();
        }

        // Extract competency links before first save - they require the exercise ID which doesn't exist yet
        var competencyLinks = competencyExerciseLinkService.extractCompetencyLinksForCreation(programmingExercise);

        // These values only depend on the course and short name, so persist them with the initial insert.
        programmingExercise.generateAndSetProjectKey();
        setURLsForAuxiliaryRepositoriesOfExercise(programmingExercise);

        // We save once in order to generate an id for the programming exercise. The build configuration names the
        // exercise, so it is written afterwards rather than before.
        var savedProgrammingExercise = programmingExerciseRepository.save(programmingExercise);
        // Like the build configuration, the team assignment and plagiarism detection configuration and the submission policy
        // name the exercise, so they are written afterwards.
        exerciseConfigurationService.initialize(savedProgrammingExercise, settings);
        if (submissionPolicy != null) {
            submissionPolicyRepository.createFor(savedProgrammingExercise, submissionPolicy);
        }

        buildConfig.setBranch(defaultBranch);
        var savedBuildConfig = programmingExerciseBuildConfigRepository.saveForExercise(buildConfig, savedProgrammingExercise);

        programmingExerciseRepositoryService.createRepositoriesForNewExercise(savedProgrammingExercise);
        initParticipations(savedProgrammingExercise);

        setURLsAndBuildPlanIDsForNewExercise(savedProgrammingExercise);

        connectBaseParticipationsToExerciseAndSave(savedProgrammingExercise);

        programmingExerciseRepository.updateRepositoryMetadataForCreation(savedProgrammingExercise);

        connectAuxiliaryRepositoriesToExercise(savedProgrammingExercise);

        channelService.createExerciseChannel(savedProgrammingExercise, Optional.ofNullable(settings.channelName()));

        if (!skipRepositoryAndBuildTrigger) {
            programmingExerciseRepositoryService.setupExerciseTemplate(savedProgrammingExercise, savedBuildConfig, exerciseCreator,
                    findInitialCommitAuthor(savedProgrammingExercise), emptyRepositories);
            savedProgrammingExercise = setupBuildPlansAndTriggerInitialBuilds(savedProgrammingExercise);
        }

        // The tasks are written by the task service itself and nothing on the exercise has changed since it was last saved or read, so there is nothing to save and read back here.
        programmingExerciseTaskService.updateTasksFromProblemStatement(savedProgrammingExercise);

        if (automaticAfterDueDateService.isPresent()) {
            final ZonedDateTime computedBuildAndTestDate = automaticAfterDueDateService.orElseThrow().computeBuildAndTestDate(savedProgrammingExercise, savedBuildConfig);
            final boolean buildAndTestDateChanged = !Objects.equals(savedProgrammingExercise.getBuildAndTestStudentSubmissionsAfterDueDate(), computedBuildAndTestDate);
            setBuildAndTestDate(savedProgrammingExercise, computedBuildAndTestDate);
            if (buildAndTestDateChanged) {
                savedProgrammingExercise = programmingExerciseRepository.saveForCreation(savedProgrammingExercise);
            }
        }

        programmingExerciseCreationScheduleService.performScheduleOperationsAndCheckNotifications(savedProgrammingExercise);
        programmingExerciseAtlasIrisService.updateCompetencyProgressOnCreation(savedProgrammingExercise);

        var resolvedLinks = competencyExerciseLinkService.resolveCompetencyLinksForCreation(savedProgrammingExercise, competencyLinks);
        ProgrammingExercise createdProgrammingExercise = savedProgrammingExercise;
        if (!resolvedLinks.isEmpty()) {
            programmingExerciseRepository.addLinksToNewExercise(savedProgrammingExercise.getId(), resolvedLinks);
            createdProgrammingExercise = programmingExerciseRepository.findForCreationByIdElseThrow(savedProgrammingExercise.getId());
        }

        // Pre-provision repository-scoped VCS access tokens for all current course staff for the exercise's base repositories. Done asynchronously (after the exercise is saved) so
        // exercise creation does not block on token generation for potentially many staff members; the clone-dialog lazy fallback covers the brief window before the tokens exist.
        staffGitTokenService.ensureTokensForExerciseAsync(createdProgrammingExercise.getId());

        return createdProgrammingExercise;
    }

    /**
     * Creates initial submissions and build plans for an exercise whose repositories were initialized outside the regular creation flow.
     *
     * @param programmingExercise the programming exercise with initialized repositories
     * @return the programming exercise with build plans created
     */
    public ProgrammingExercise setupBuildPlansAndTriggerInitialBuilds(ProgrammingExercise programmingExercise) {
        programmingSubmissionService.createInitialSubmissions(programmingExercise);
        programmingExerciseBuildPlanService.setupBuildPlansForNewExercise(programmingExercise);
        return programmingExerciseRepository.findForCreationByIdElseThrow(programmingExercise.getId());
    }

    private void validateAiGenerationPreconditions(ProgrammingExercise programmingExercise) {
        if (!moduleFeatureService.isHyperionEnabled()) {
            throw new BadRequestAlertException("Hyperion is disabled on this server", "ProgrammingExercise", "hyperionDisabled");
        }
        if (programmingExercise.getProgrammingLanguage() != ProgrammingLanguage.JAVA) {
            throw new BadRequestAlertException("AI generation is only supported for Java", "ProgrammingExercise", "aiGenerationUnsupportedLanguage");
        }
    }

    /**
     * This method connects the new programming exercise with the template and solution participation
     *
     * @param programmingExercise the new programming exercise
     */
    public void connectBaseParticipationsToExerciseAndSave(ProgrammingExercise programmingExercise) {
        var templateParticipation = programmingExercise.getTemplateParticipationElseThrow();
        var solutionParticipation = programmingExercise.getSolutionParticipationElseThrow();
        templateParticipation.setProgrammingExercise(programmingExercise);
        solutionParticipation.setProgrammingExercise(programmingExercise);
        templateParticipation = templateProgrammingExerciseParticipationRepository.save(templateParticipation);
        solutionParticipation = solutionProgrammingExerciseParticipationRepository.save(solutionParticipation);
        programmingExercise.setTemplateParticipation(templateParticipation);
        programmingExercise.setSolutionParticipation(solutionParticipation);
    }

    private void connectAuxiliaryRepositoriesToExercise(ProgrammingExercise exercise) {
        Set<AuxiliaryRepository> savedRepositories = new LinkedHashSet<>(exercise.getAuxiliaryRepositories().stream().filter(repo -> repo.getId() != null).toList());
        exercise.getAuxiliaryRepositories().stream().filter(repository -> repository.getId() == null).forEach(repository -> {
            repository.setExercise(exercise);
            savedRepositories.add(auxiliaryRepositoryRepository.save(repository));
        });
        exercise.setAuxiliaryRepositories(savedRepositories);
    }

    private void setURLsAndBuildPlanIDsForNewExercise(ProgrammingExercise programmingExercise) {
        final var projectKey = programmingExercise.getProjectKey();
        final var templateParticipation = programmingExercise.getTemplateParticipation();
        final var solutionParticipation = programmingExercise.getSolutionParticipation();
        final var templatePlanId = programmingExercise.generateBuildPlanId(TEMPLATE);
        final var solutionPlanId = programmingExercise.generateBuildPlanId(SOLUTION);
        final var exerciseRepoName = programmingExercise.generateRepositoryName(RepositoryType.TEMPLATE);
        final var solutionRepoName = programmingExercise.generateRepositoryName(RepositoryType.SOLUTION);
        final var testRepoName = programmingExercise.generateRepositoryName(RepositoryType.TESTS);

        VersionControlService versionControl = versionControlService.orElseThrow();
        templateParticipation.setBuildPlanId(templatePlanId); // Set build plan id to newly created BaseBuild plan
        templateParticipation.setRepositoryUri(versionControl.getCloneRepositoryUri(projectKey, exerciseRepoName).toString());
        solutionParticipation.setBuildPlanId(solutionPlanId);
        solutionParticipation.setRepositoryUri(versionControl.getCloneRepositoryUri(projectKey, solutionRepoName).toString());
        programmingExercise.setTestRepositoryUri(versionControl.getCloneRepositoryUri(projectKey, testRepoName).toString());
    }

    private void setURLsForAuxiliaryRepositoriesOfExercise(ProgrammingExercise programmingExercise) {
        programmingExercise.getAuxiliaryRepositories().forEach(repo -> repo.setRepositoryUri(versionControlService.orElseThrow()
                .getCloneRepositoryUri(programmingExercise.getProjectKey(), programmingExercise.generateRepositoryName(repo.getName())).toString()));
    }

    /**
     * @param updatedProgrammingExercise     the changed programming exercise with its new values
     * @param updatedBuildConfig             the build configuration the update carries, which is stored as a row of its own
     * @param updatedSettings                the plagiarism detection settings and the channel name the update carries, which are stored outside the exercise; a missing one is kept
     * @param notificationText               optional text about the changes for a notification
     * @param originalProgress               mastery inputs before the update
     * @param originalBuildPlanConfiguration the build plan configuration before the update (for change detection)
     * @param originalReleaseDate            the release date before the update (for notification change detection)
     * @param originalAssessmentDueDate      the assessment due date before the update (for notification change detection)
     * @param buildAndTestOffset             how much the build and test date should be set after, can be left null if the build and test already set or not in localCI
     * @param originalProblemStatement       the problem statement before the update (for notification change detection)
     * @return the updated programming exercise from the database
     */
    public ProgrammingExercise updateProgrammingExercise(ProgrammingExercise updatedProgrammingExercise, ProgrammingExerciseBuildConfig updatedBuildConfig,
            ExerciseSettingsDTO updatedSettings, @Nullable String notificationText, ExerciseProgressSnapshotDTO originalProgress, @Nullable String originalBuildPlanConfiguration,
            @Nullable ZonedDateTime originalReleaseDate, @Nullable ZonedDateTime originalAssessmentDueDate, @Nullable Duration buildAndTestOffset,
            @Nullable String originalProblemStatement) {
        validateProblemStatementLength(updatedProgrammingExercise.getProblemStatement());
        setURLsForAuxiliaryRepositoriesOfExercise(updatedProgrammingExercise);
        connectAuxiliaryRepositoriesToExercise(updatedProgrammingExercise);

        prepareAndValidateTimelineForUpdate(updatedProgrammingExercise, updatedBuildConfig, buildAndTestOffset);
        programmingExerciseBuildPlanService.updateBuildPlanForExercise(originalBuildPlanConfiguration, updatedProgrammingExercise, updatedBuildConfig);

        channelService.updateExerciseChannel(updatedProgrammingExercise.getId(), updatedSettings.channelName());

        String problemStatementWithTestNames = updatedProgrammingExercise.getProblemStatement();
        programmingExerciseTaskService.replaceTestNamesWithIds(updatedProgrammingExercise);
        programmingExerciseBuildConfigRepository.saveForExercise(updatedBuildConfig, updatedProgrammingExercise);

        ProgrammingExercise savedProgrammingExercise = programmingExerciseRepository.save(updatedProgrammingExercise);

        // Provision repository-scoped VCS access tokens for newly added base repositories (e.g. auxiliary repositories) for the course's staff. Done asynchronously (after the
        // save)
        // so updating an exercise does not block on token generation; the clone-dialog lazy fallback covers the brief window before the tokens exist.
        staffGitTokenService.ensureTokensForExerciseAsync(savedProgrammingExercise.getId());

        // The returned value should use test case names since it gets send back to the client
        savedProgrammingExercise.setProblemStatement(problemStatementWithTestNames);
        // Team mode and its configuration are fixed at creation, so an update only adds the default row an incomplete creation
        // left out. The plagiarism detection configuration is stored when the update carried one and kept otherwise.
        teamAssignmentConfigRepository.ensureExistsFor(savedProgrammingExercise.getId());
        plagiarismDetectionConfigRepository.applyTo(savedProgrammingExercise.getId(), updatedSettings.plagiarismDetectionConfig());

        programmingExerciseTaskService.updateTasksFromProblemStatement(savedProgrammingExercise);

        programmingExerciseCreationScheduleService.scheduleOperations(updatedProgrammingExercise.getId());

        // Use scalar-based overload since the "before" entity is the same L1-cached object
        exerciseService.notifyAboutExerciseChanges(originalReleaseDate, originalAssessmentDueDate, originalProblemStatement, updatedProgrammingExercise, notificationText);

        programmingExerciseAtlasIrisService.updateCompetencyProgressOnExerciseUpdate(originalProgress, savedProgrammingExercise);

        return savedProgrammingExercise;
    }

    /**
     * Computes the effective build and test date and validates the resulting timeline.
     *
     * @param programmingExercise the exercise to prepare
     * @param buildConfig         its build configuration, which is stored separately and read by the caller
     * @param buildAndTestOffset  the original offset from the due date, or {@code null} when no offset should be preserved
     */
    public void prepareAndValidateTimelineForUpdate(ProgrammingExercise programmingExercise, ProgrammingExerciseBuildConfig buildConfig, @Nullable Duration buildAndTestOffset) {
        if (automaticAfterDueDateService.isPresent()) {
            final ZonedDateTime computedBuildAndTestDate = automaticAfterDueDateService.orElseThrow().computeBuildAndTestDate(programmingExercise, buildConfig, buildAndTestOffset);
            setBuildAndTestDate(programmingExercise, computedBuildAndTestDate);
        }
        programmingExercise.validateDates();
    }

    /**
     * These methods set the values (initialization date and initialization state) of the template and solution participation.
     * If either participation is null, a new one will be created.
     *
     * @param programmingExercise The programming exercise
     */
    public void initParticipations(ProgrammingExercise programmingExercise) {
        var solutionParticipation = programmingExercise.getSolutionParticipation();
        var templateParticipation = programmingExercise.getTemplateParticipation();

        if (templateParticipation == null) {
            templateParticipation = new TemplateProgrammingExerciseParticipation();
            programmingExercise.setTemplateParticipation(templateParticipation);
        }
        if (solutionParticipation == null) {
            solutionParticipation = new SolutionProgrammingExerciseParticipation();
            programmingExercise.setSolutionParticipation(solutionParticipation);
        }

        solutionParticipation.setInitializationState(InitializationState.INITIALIZED);
        templateParticipation.setInitializationState(InitializationState.INITIALIZED);
        solutionParticipation.setInitializationDate(ZonedDateTime.now());
        templateParticipation.setInitializationDate(ZonedDateTime.now());
    }

    /**
     * Loads the exercise and updates its timeline. Callers that already hold the exercise's mutation lease must load it
     * themselves and use the overload taking the exercise, so the read happens inside the lease.
     *
     * @param timelineUpdateDTO containing the timeline changes that have to be saved
     * @param notificationText  optional text for a notification to all students about the update
     * @return the updated ProgrammingExercise object.
     */
    public ProgrammingExercise updateTimeline(ProgrammingExerciseTimelineUpdateDTO timelineUpdateDTO, @Nullable String notificationText) {
        ProgrammingExercise programmingExercise = programmingExerciseRepository.findByIdElseThrow(timelineUpdateDTO.id());
        final Duration originalBuildAndTestOffset = automaticAfterDueDateService.map(service -> service.getOriginalBuildAndTestOffset(programmingExercise)).orElse(null);
        return updateTimeline(timelineUpdateDTO, notificationText, originalBuildAndTestOffset, programmingExercise);
    }

    /**
     * Updates the timeline attributes while preserving a build-and-test offset captured before an owning variant group
     * changed the exercise's due date.
     *
     * @param timelineUpdateDTO          containing the timeline changes that have to be saved
     * @param notificationText           optional text for a notification to all students about the update
     * @param originalBuildAndTestOffset the build-and-test offset from the exercise's previous due date
     * @return the updated programming exercise
     */
    public ProgrammingExercise updateTimeline(ProgrammingExerciseTimelineUpdateDTO timelineUpdateDTO, @Nullable String notificationText,
            @Nullable Duration originalBuildAndTestOffset) {
        ProgrammingExercise programmingExercise = programmingExerciseRepository.findByIdElseThrow(timelineUpdateDTO.id());
        return updateTimeline(timelineUpdateDTO, notificationText, originalBuildAndTestOffset, programmingExercise);
    }

    /**
     * Updates the timeline attributes of the given programming exercise with the values from the DTO.
     *
     * @param programmingExercise the current exercise loaded while holding its mutation lease
     * @param timelineUpdateDTO   containing the timeline changes that have to be saved
     * @param notificationText    optional text for a notification to all students about the update
     * @return the updated ProgrammingExercise object.
     */
    public ProgrammingExercise updateTimeline(ProgrammingExercise programmingExercise, ProgrammingExerciseTimelineUpdateDTO timelineUpdateDTO, @Nullable String notificationText) {
        final Duration originalBuildAndTestOffset = automaticAfterDueDateService.map(service -> service.getOriginalBuildAndTestOffset(programmingExercise)).orElse(null);
        return updateTimeline(timelineUpdateDTO, notificationText, originalBuildAndTestOffset, programmingExercise);
    }

    private ProgrammingExercise updateTimeline(ProgrammingExerciseTimelineUpdateDTO timelineUpdateDTO, @Nullable String notificationText,
            @Nullable Duration originalBuildAndTestOffset, ProgrammingExercise programmingExercise) {
        // create slim copy of programmingExercise before the update - needed for notifications (only release date needed)
        ProgrammingExercise programmingExerciseBeforeUpdate = new ProgrammingExercise();
        programmingExerciseBeforeUpdate.setReleaseDate(programmingExercise.getReleaseDate());
        programmingExerciseBeforeUpdate.setStartDate(programmingExercise.getStartDate());
        programmingExerciseBeforeUpdate.setAssessmentDueDate(programmingExercise.getAssessmentDueDate());
        var originalDueDate = programmingExercise.getDueDate();
        // Apply the DTO values to the existing exercise
        timelineUpdateDTO.applyTo(programmingExercise);

        if (automaticAfterDueDateService.isPresent()) {
            try {
                var buildConfig = programmingExerciseBuildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(programmingExercise.getId());
                final ZonedDateTime computedBuildAndTestDate = automaticAfterDueDateService.orElseThrow().computeBuildAndTestDate(programmingExercise, buildConfig,
                        originalBuildAndTestOffset);
                setBuildAndTestDate(programmingExercise, computedBuildAndTestDate);
            }
            catch (JacksonException e) {
                throw new BadRequestAlertException("The build plan configuration is invalid for exercise " + programmingExercise.getId(), "programmingExercise",
                        "invalidBuildPlanConfiguration");
            }
        }
        programmingExercise.validateDates();
        validateBuildTimeWindowFitsDates(programmingExercise);

        // A due date that moves into the future makes archived repositories writable again. The exercise form restores them after the instructor confirmed. This covers
        // the saves that have no such step: the dates of several exercises at once, the dates of a variant group, and a client of the REST API.
        repositoryReopenService.reopenForExerciseDueDate(programmingExercise.getId(), programmingExercise.getDueDate(), false);

        ProgrammingExercise savedProgrammingExercise = programmingExerciseRepository.save(programmingExercise);
        handleDueDateChange(savedProgrammingExercise, originalDueDate);
        programmingExerciseCreationScheduleService.scheduleOperations(savedProgrammingExercise.getId());
        programmingExerciseCreationScheduleService.createNotificationsOnUpdate(programmingExerciseBeforeUpdate, savedProgrammingExercise, notificationText);
        return savedProgrammingExercise;
    }

    /**
     * Applies the same deadline rules to form saves, re-evaluations and timeline updates.
     * Remove superseded extensions before rechecking the repositories against the saved dates.
     *
     * @param exercise        the saved exercise
     * @param originalDueDate its due date before the update
     */
    public void handleDueDateChange(ProgrammingExercise exercise, @Nullable ZonedDateTime originalDueDate) {
        if (exercise.isCourseExercise() && !Objects.equals(originalDueDate, exercise.getDueDate())) {
            participationRepository.removeIndividualDueDatesIfBeforeDueDate(exercise, originalDueDate);
            repositoryReopenService.reopenAfterDateChange(exercise.getId(), null);
        }
    }

    /**
     * Rejects a date change that would leave the build time window of the exercise (if any) outside of its new dates, as no push would be built then.
     * Callers that change several exercises call this before they persist anything.
     *
     * @param programmingExercise the exercise with its new dates
     * @throws BadRequestAlertException if the stored window does not lie between the start (or release) date and the due date
     */
    public void validateBuildTimeWindowFitsDates(ProgrammingExercise programmingExercise) {
        var window = programmingExerciseBuildConfigRepository.getBuildTimeWindowByProgrammingExerciseId(programmingExercise.getId());
        ZonedDateTime earliest = programmingExercise.getStartDate() != null ? programmingExercise.getStartDate() : programmingExercise.getReleaseDate();
        if (window != null && !window.isWithin(earliest, programmingExercise.getDueDate())) {
            throw new BadRequestAlertException("The build time window must lie between the start (or release) date and the due date of the exercise", "programmingExercise",
                    "buildTimeWindowOutsideExerciseDates");
        }
    }

    /**
     * Updates the problem statement of the given programming exercise.
     *
     * @param programmingExercise The ProgrammingExercise of which the problem statement is updated.
     * @param problemStatement    markdown of the problem statement.
     * @param notificationText    optional text for a notification to all students about the update
     * @return the updated ProgrammingExercise object.
     * @throws EntityNotFoundException if there is no ProgrammingExercise for the given id.
     */
    public ProgrammingExercise updateProblemStatement(ProgrammingExercise programmingExercise, String problemStatement, @Nullable String notificationText)
            throws EntityNotFoundException {
        validateProblemStatementLength(problemStatement);
        String oldProblemStatement = programmingExercise.getProblemStatement();
        // Trim the problem statement and convert whitespace-only strings to null
        String trimmedProblemStatement = problemStatement != null ? problemStatement.trim() : null;
        programmingExercise.setProblemStatement(trimmedProblemStatement != null && !trimmedProblemStatement.isEmpty() ? trimmedProblemStatement : null);
        programmingExerciseTaskService.replaceTestNamesWithIds(programmingExercise);
        ProgrammingExercise updatedProgrammingExercise = programmingExerciseRepository.save(programmingExercise);

        // Set the old problem statement again for notifyAboutExerciseChanges method, but don't save it
        programmingExercise.setProblemStatement(oldProblemStatement);

        programmingExerciseTaskService.updateTasksFromProblemStatement(updatedProgrammingExercise);

        exerciseService.notifyAboutExerciseChanges(programmingExercise, updatedProgrammingExercise, notificationText);

        return updatedProgrammingExercise;
    }

    /**
     * This method calls the StructureOracleGenerator, generates the string out of the JSON representation of the structure oracle of the programming exercise and returns true if
     * the file was updated or generated, false otherwise. This can happen if the contents of the file have not changed.
     *
     * @param solutionRepoUri The LocalVC URI of the solution repository.
     * @param exerciseRepoUri The LocalVC URI of the exercise repository.
     * @param testRepoUri     The LocalVC URI of the tests' repository.
     * @param testsPath       The path to the tests' folder, e.g. the path inside the repository where the structure oracle file will be saved in.
     * @param user            The user who has initiated the action
     * @return True, if the structure oracle was successfully generated or updated, false if no changes to the file were made.
     * @throws IOException     If the URLs cannot be converted to actual {@link Path paths}
     * @throws GitAPIException If the checkout fails
     */
    public boolean generateStructureOracleFile(LocalVCRepositoryUri solutionRepoUri, LocalVCRepositoryUri exerciseRepoUri, LocalVCRepositoryUri testRepoUri, String testsPath,
            User user) throws IOException, GitAPIException {
        Repository solutionRepository = gitService.getOrCheckoutRepository(solutionRepoUri, true, true);
        Repository exerciseRepository = gitService.getOrCheckoutRepository(exerciseRepoUri, true, true);
        Repository testRepository = gitService.getOrCheckoutRepository(testRepoUri, true, true);

        gitService.resetToOriginHead(solutionRepository);
        gitService.pullIgnoreConflicts(solutionRepository);
        gitService.resetToOriginHead(exerciseRepository);
        gitService.pullIgnoreConflicts(exerciseRepository);
        gitService.resetToOriginHead(testRepository);
        gitService.pullIgnoreConflicts(testRepository);

        Path solutionRepositoryPath = solutionRepository.getLocalPath().toRealPath();
        Path exerciseRepositoryPath = exerciseRepository.getLocalPath().toRealPath();
        Path structureOraclePath = Path.of(testRepository.getLocalPath().toRealPath().toString(), testsPath, "test.json");

        String structureOracleJSON = OracleGenerator.generateStructureOracleJSON(solutionRepositoryPath, exerciseRepositoryPath);
        return saveAndPushStructuralOracle(user, testRepository, structureOraclePath, structureOracleJSON);
    }

    private boolean saveAndPushStructuralOracle(User user, Repository testRepository, Path structureOraclePath, String structureOracleJSON) throws IOException {
        // If the oracle file does not already exist, then save the generated string to the file.
        // If it does, check if the contents of the existing file are the same as the generated one.
        // If they are, do not push anything and inform the user about it.
        // If not, then update the oracle file by rewriting it and push the changes.
        if (!Files.exists(structureOraclePath)) {
            try {
                FileUtils.writeStringToFile(structureOraclePath.toFile(), structureOracleJSON, StandardCharsets.UTF_8);
                gitService.stageAllChanges(testRepository);
                gitService.commitAndPush(testRepository, "Generate the structure oracle file.", true, user);
                return true;
            }
            catch (GitAPIException e) {
                log.error("An exception occurred while pushing the structure oracle file to the test repository.", e);
                return false;
            }
        }
        else {
            Byte[] existingContents = ArrayUtils.toObject(Files.readAllBytes(structureOraclePath));
            Byte[] newContents = ArrayUtils.toObject(structureOracleJSON.getBytes());

            if (Arrays.deepEquals(existingContents, newContents)) {
                log.info("No changes to the oracle detected.");
                return false;
            }
            else {
                try {
                    FileUtils.writeStringToFile(structureOraclePath.toFile(), structureOracleJSON, StandardCharsets.UTF_8);
                    gitService.stageAllChanges(testRepository);
                    gitService.commitAndPush(testRepository, "Update the structure oracle file.", true, user);
                    return true;
                }
                catch (GitAPIException e) {
                    log.error("An exception occurred while pushing the structure oracle file to the test repository.", e);
                    return false;
                }
            }
        }
    }

    /**
     * Refuses an update of the exercise that changes the name of its channel to one that the channel does not accept. The update itself refuses it only after it has done other
     * work, so a request that shares the update with other changes asks for this first. Nothing is changed.
     *
     * @param exerciseId  the id of the exercise
     * @param channelName the name the update requests for the channel, or null to keep the current one
     */
    public void validateChannelNameOfUpdate(long exerciseId, @Nullable String channelName) {
        channelService.validateExerciseChannelUpdate(exerciseId, channelName);
    }

    /**
     * Refuses a problem statement that is longer than the maximum length.
     *
     * @param problemStatement the problem statement, which may be absent
     */
    public void validateProblemStatementLength(@Nullable String problemStatement) {
        if (problemStatement != null && problemStatement.length() > MAX_PROBLEM_STATEMENT_LENGTH) {
            throw new BadRequestAlertException("The problem statement must not exceed " + MAX_PROBLEM_STATEMENT_LENGTH + " characters", "ProgrammingExercise",
                    "problemStatementTooLong");
        }
    }

    private void setBuildAndTestDate(ProgrammingExercise programmingExercise, @Nullable ZonedDateTime computedBuildAndTestDate) {
        programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(computedBuildAndTestDate);
    }
}
