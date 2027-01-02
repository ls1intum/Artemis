package de.tum.cit.aet.artemis.localci.service;

import static de.tum.cit.aet.artemis.core.config.Constants.ASSIGNMENT_REPO_NAME;
import static de.tum.cit.aet.artemis.core.config.Constants.LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALCI;
import static de.tum.cit.aet.artemis.core.config.Constants.SOLUTION_REPO_NAME;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository;
import de.tum.cit.aet.artemis.localci.service.ci.BulkTriggerThrottle;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationTriggerService;
import de.tum.cit.aet.artemis.localci.service.ci.SharedBuildTriggerData;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildStatistics;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.Dispatch;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerRepositoryDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildStatisticsRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseBuildConfigService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingLanguageFeature;
import de.tum.cit.aet.artemis.programming.service.TestRepositoryPushService;

/**
 * Service for triggering builds on the local CI system.
 */
@Lazy
@Service
@Profile(PROFILE_LOCALCI)
public class LocalCITriggerService implements ContinuousIntegrationTriggerService {

    public static final int PRIORITY_ALL_BUILDS = 4;

    public static final int PRIORITY_REPEATED_TIMEOUTS = 4;

    public static final int PRIORITY_OPTIONAL_EXERCISE = 3;

    public static final int PRIORITY_PRACTICE = 3;

    public static final int PRIORITY_NORMAL = 2;

    public static final int PRIORITY_EXAM_CONDUCTION = 1;

    public static final int TESTCOURSE_PRIORITY_PENALTY = 5;

    /** Builds with these statuses do not show whether a submission times out. */
    private static final Set<BuildStatus> INCONCLUSIVE_STATUSES = Set.of(BuildStatus.QUEUED, BuildStatus.BUILDING, BuildStatus.CANCELLED, BuildStatus.MISSING);

    // The durable job identifier preserves the restricted policy when a missing job is reconstructed from the database.
    static final String RESTRICTED_BUILD_PREFIX = "hyperion-sync-";

    // A daemon keeps its startup JAVA_TOOL_OPTIONS even when a later wrapper invocation supplies different options.
    // Keep each generation of the split template intact. Mixing phases could change which JVM runs a test.
    private static final String TUNED_GRADLE = "chmod +x ./gradlew\nJAVA_TOOL_OPTIONS=\"${JAVA_TOOL_OPTIONS:-" + BuildConfig.GRADLE_PREWARM_JVM_OPTIONS + "}\" ./gradlew ";

    private static final Map<String, String> PREWARM_PHASE_SCRIPTS = Map.of("compile", TUNED_GRADLE + "clean compileJava compileTestJava", "test", TUNED_GRADLE + "test",
            "static_code_analysis", TUNED_GRADLE + "check -x test");

    private static final Map<String, String> EARLIER_GRADLE_SCRIPTS = Map.of("compile", "chmod +x ./gradlew\n./gradlew clean compileJava compileTestJava", "test", "./gradlew test",
            "static_code_analysis", "./gradlew check -x test");

    private static final Logger log = LoggerFactory.getLogger(LocalCITriggerService.class);

    /**
     * The share of the build slots in percent that running and queued builds may take before a bulk trigger waits, see {@link LocalCIBulkTriggerThrottle}. 0 disables the wait.
     */
    private final int bulkTriggerMaxBuildSlotSharePercent;

    /**
     * The longest a single bulk trigger waits for free build slots in total, after which it queues the rest without waiting.
     */
    private final int bulkTriggerMaxWaitMinutes;

    private final DistributedDataAccessService distributedDataAccessService;

    private final BuildPhasesTemplateService buildPhasesTemplateService;

    private final BuildScriptProviderService buildScriptProviderService;

    private final AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    private final LocalCIProgrammingLanguageFeatureService programmingLanguageFeatureService;

    private final SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository;

    private final LocalCIBuildConfigurationService localCIBuildConfigurationService;

    private final LegacyBuildPlanConverterService legacyBuildPlanConverterService;

    private final GitService gitService;

    private final ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    private final ProgrammingExerciseBuildStatisticsRepository programmingExerciseBuildStatisticsRepository;

    private final ExerciseDateService exerciseDateService;

    private final ProgrammingExerciseBuildConfigService programmingExerciseBuildConfigService;

    private final TestRepositoryPushService testPushService;

    private final BuildJobRepository buildJobRepository;

    private final BuildPhaseEvaluationService buildPhaseEvaluationService;

    private final BuildJobCloneTokenService buildJobCloneTokenService;

    private static final int DEFAULT_BUILD_DURATION = 17;

    // Arbitrary value to ensure that the build duration is always a bit higher than the actual build duration
    private static final double BUILD_DURATION_SAFETY_FACTOR = 1.1;

    /**
     * Only report the stage breakdown of a build trigger when it took at least this long, so a healthy system stays quiet.
     */
    private static final long SLOW_TRIGGER_LOG_THRESHOLD_MILLIS = 200;

    public LocalCITriggerService(DistributedDataAccessService distributedDataAccessService, BuildPhasesTemplateService buildPhasesTemplateService,
            AuxiliaryRepositoryRepository auxiliaryRepositoryRepository, LocalCIProgrammingLanguageFeatureService programmingLanguageFeatureService, GitService gitService,
            ExerciseDateService exerciseDateService, SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository,
            LocalCIBuildConfigurationService localCIBuildConfigurationService, LegacyBuildPlanConverterService legacyBuildPlanConverterService,
            ProgrammingExerciseBuildStatisticsRepository programmingExerciseBuildStatisticsRepository,
            ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository, BuildScriptProviderService buildScriptProviderService,
            ProgrammingExerciseBuildConfigService programmingExerciseBuildConfigService, BuildJobRepository buildJobRepository, TestRepositoryPushService testPushService,
            BuildPhaseEvaluationService buildPhaseEvaluationService, BuildJobCloneTokenService buildJobCloneTokenService,
            @Value("${artemis.continuous-integration.bulk-trigger.max-build-slot-share-percent:80}") int bulkTriggerMaxBuildSlotSharePercent,
            @Value("${artemis.continuous-integration.bulk-trigger.max-wait-minutes:180}") int bulkTriggerMaxWaitMinutes) {
        // Only 0 switches the wait off. A negative value would do so (limit) or silently remove the pacing (wait time) by accident.
        if (bulkTriggerMaxBuildSlotSharePercent < 0 || bulkTriggerMaxBuildSlotSharePercent > 100) {
            throw new IllegalArgumentException(
                    "artemis.continuous-integration.bulk-trigger.max-build-slot-share-percent must be between 1 and 100, use 0 to turn the wait off, but was "
                            + bulkTriggerMaxBuildSlotSharePercent);
        }
        if (bulkTriggerMaxWaitMinutes < 0) {
            throw new IllegalArgumentException(
                    "artemis.continuous-integration.bulk-trigger.max-wait-minutes must not be negative, use max-build-slot-share-percent: 0 to turn the wait off, but was "
                            + bulkTriggerMaxWaitMinutes);
        }
        this.bulkTriggerMaxBuildSlotSharePercent = bulkTriggerMaxBuildSlotSharePercent;
        this.bulkTriggerMaxWaitMinutes = bulkTriggerMaxWaitMinutes;
        this.buildJobCloneTokenService = buildJobCloneTokenService;
        this.distributedDataAccessService = distributedDataAccessService;
        this.buildPhasesTemplateService = buildPhasesTemplateService;
        this.auxiliaryRepositoryRepository = auxiliaryRepositoryRepository;
        this.programmingLanguageFeatureService = programmingLanguageFeatureService;
        this.solutionProgrammingExerciseParticipationRepository = solutionProgrammingExerciseParticipationRepository;
        this.localCIBuildConfigurationService = localCIBuildConfigurationService;
        this.legacyBuildPlanConverterService = legacyBuildPlanConverterService;
        this.gitService = gitService;
        this.programmingExerciseBuildConfigRepository = programmingExerciseBuildConfigRepository;
        this.exerciseDateService = exerciseDateService;
        this.buildScriptProviderService = buildScriptProviderService;
        this.programmingExerciseBuildConfigService = programmingExerciseBuildConfigService;
        this.programmingExerciseBuildStatisticsRepository = programmingExerciseBuildStatisticsRepository;
        this.testPushService = testPushService;
        this.buildJobRepository = buildJobRepository;
        this.buildPhaseEvaluationService = buildPhaseEvaluationService;
    }

    /**
     * Add a new build job to the queue managed by the ExecutorService and process the returned result.
     *
     * @param participation the participation of the repository which should be built and tested.
     * @param triggerAll    true if this build was triggered as part of a trigger all request. Currently only used for Local CI.
     * @throws LocalCIException if the build job could not be added to the queue.
     */
    @Override
    public void triggerBuild(ProgrammingExerciseParticipation participation, boolean triggerAll) throws LocalCIException {
        triggerBuild(participation, triggerAll, SharedBuildTriggerData.NONE);
    }

    @Override
    public void triggerBuild(ProgrammingExerciseParticipation participation, boolean triggerAll, SharedBuildTriggerData sharedData) throws LocalCIException {
        triggerBuild(participation, null, null, new BuildOptions(triggerAll, sharedData, 0, false), null);
    }

    /**
     * Resolves the head commit of the exercise's test repository and the exercise's build statistics, which every
     * participation of this exercise would otherwise resolve for itself.
     *
     * @param exercise the exercise whose participations are about to be triggered
     * @return the inputs shared by every participation of that exercise
     */
    @Override
    public SharedBuildTriggerData prepareSharedTriggerData(ProgrammingExercise exercise) {
        return SharedBuildTriggerData.of(getCommitHashOrNull(exercise.getVcsTestRepositoryUri(), "test repository"), loadBuildStatistics(exercise), loadBuildConfig(exercise));
    }

    /**
     * Creates the throttle that keeps one bulk run from taking more than its share of the build slots, see
     * {@link LocalCIBulkTriggerThrottle}. A share of 0 % switches the throttle off.
     *
     * @return a throttle for one run, or one that never waits if the throttle is switched off
     */
    @Override
    public BulkTriggerThrottle createBulkTriggerThrottle() {
        if (bulkTriggerMaxBuildSlotSharePercent <= 0) {
            return BulkTriggerThrottle.NONE;
        }
        return new LocalCIBulkTriggerThrottle(distributedDataAccessService, bulkTriggerMaxBuildSlotSharePercent, Duration.ofMinutes(bulkTriggerMaxWaitMinutes));
    }

    /**
     * Add a new build job item containing all relevant information necessary for the execution to the distributed build job queue.
     *
     * @param participation     the participation of the repository which should be built and tested
     * @param commitHashToBuild the commit hash of the commit that triggers the build. If it is null, the latest commit of the default branch will be built.
     * @param triggeredByPushTo type of the repository that was pushed to and triggered the build job
     * @throws LocalCIException if the build job could not be added to the queue.
     */
    @Override
    public void triggerBuild(ProgrammingExerciseParticipation participation, String commitHashToBuild, RepositoryType triggeredByPushTo) throws LocalCIException {
        triggerBuild(participation, commitHashToBuild, triggeredByPushTo, BuildOptions.single(0, false), null);
    }

    @Override
    public void triggerRestrictedBuild(ProgrammingExerciseParticipation participation, String commitHashToBuild, RepositoryType triggeredByPushTo) throws LocalCIException {
        triggerBuild(participation, commitHashToBuild, triggeredByPushTo, BuildOptions.single(0, true), null);
    }

    @Override
    public void triggerTestBuild(ProgrammingExerciseParticipation participation, String commitHash, TestPushBuildContext context, boolean restricted) {
        triggerBuild(participation, commitHash, RepositoryType.TESTS, BuildOptions.single(0, restricted), context);
    }

    /**
     * Retry a missing job, preserving its restrictions and any tests push that triggered it.
     *
     * @param buildJob      missing job to retry
     * @param participation participation of the original job
     */
    public void retryBuildJob(BuildJob buildJob, ProgrammingExerciseParticipation participation) throws LocalCIException {
        log.info("Retrying build for missing build job with id {} (retry count: {})", buildJob.getBuildJobId(), buildJob.getRetryCount() + 1);
        TestPushBuildContext context = buildJob.getTriggeredByPushTo() == RepositoryType.TESTS
                ? testPushService.context(participation.getProgrammingExercise().getId(), buildJob.getBuildJobId())
                : null;
        var options = BuildOptions.single(buildJob.getRetryCount() + 1, buildJob.getBuildJobId().startsWith(RESTRICTED_BUILD_PREFIX));
        triggerBuild(participation, buildJob.getCommitHash(), buildJob.getTriggeredByPushTo(), options, context);
    }

    /**
     * Add a new build job item containing all relevant information necessary for the execution to the distributed build job queue.
     *
     * @param participation     the participation of the repository which should be built and tested
     * @param commitHashToBuild the commit hash of the commit that triggers the build. If it is null, the latest commit of the default branch will be built.
     * @param triggeredByPushTo type of the repository that was pushed to and triggered the build job
     * @param retryCount        how often the build has been retried after it went missing
     * @throws LocalCIException if the build job could not be added to the queue.
     */
    public void triggerBuild(ProgrammingExerciseParticipation participation, String commitHashToBuild, RepositoryType triggeredByPushTo, int retryCount) throws LocalCIException {
        triggerBuild(participation, commitHashToBuild, triggeredByPushTo, BuildOptions.single(retryCount, false), null);
    }

    private record BuildOptions(boolean triggerAll, SharedBuildTriggerData sharedData, int retryCount, boolean restricted) {

        static BuildOptions single(int retryCount, boolean restricted) {
            return new BuildOptions(false, SharedBuildTriggerData.NONE, retryCount, restricted);
        }
    }

    private void triggerBuild(ProgrammingExerciseParticipation participation, String commitHashToBuild, RepositoryType triggeredByPushTo, BuildOptions options,
            @Nullable TestPushBuildContext context) throws LocalCIException {
        log.info("Triggering build for participation {} and commit hash {}", participation.getId(), commitHashToBuild);
        long stageStart = System.nanoTime();
        TestsDispatch dispatch = null;
        try {
            BuildCommits commits = resolveBuildCommits(participation, commitHashToBuild, triggeredByPushTo, options.sharedData());
            long commitHashNanos = System.nanoTime() - stageStart;
            if (context != null) {
                // The editor requests the latest tests revision. Keep the same snapshot for every container, even if dispatch is skipped.
                dispatch = new TestsDispatch(context, commits.testCommitHash(), new HashMap<>());
            }
            prepareBuildJobs(participation, commits, triggeredByPushTo, options, dispatch, commitHashNanos);
        }
        catch (RuntimeException ex) {
            if (context != null && (dispatch == null || dispatch.requests().isEmpty())) {
                // If Git itself failed, only an explicitly requested revision is known.
                recordUnstartedBuild(context, participation, options.retryCount(), dispatch == null ? commitHashToBuild : dispatch.testsCommitHash(), Dispatch.FAILED);
            }
            throw ex;
        }
    }

    private void recordUnstartedBuild(TestPushBuildContext context, ProgrammingExerciseParticipation participation, int retryCount, @Nullable String testsCommitHash,
            Dispatch outcome) {
        var target = participation instanceof TemplateProgrammingExerciseParticipation ? RepositoryType.TEMPLATE : RepositoryType.SOLUTION;
        Long requestId = testPushService.request(context, target, retryCount, testsCommitHash, null);
        if (requestId != null) {
            testPushService.dispatched(requestId, outcome);
        }
    }

    private record TestsDispatch(TestPushBuildContext context, @Nullable String testsCommitHash, Map<String, Long> requests) {
    }

    private void prepareBuildJobs(ProgrammingExerciseParticipation participation, BuildCommits commits, RepositoryType triggeredByPushTo, BuildOptions options,
            @Nullable TestsDispatch dispatch, long commitHashNanos) {
        // If we couldn't retrieve commit hashes, skip the build - there's nothing to build yet
        if (commits.assignmentCommitHash() == null || commits.testCommitHash() == null) {
            if (dispatch != null) {
                recordUnstartedBuild(dispatch.context(), participation, options.retryCount(), dispatch.testsCommitHash(), Dispatch.SKIPPED);
            }
            log.info("Skipping build for participation {} - commit hashes not available yet", participation.getId());
            return;
        }

        long stageStart = System.nanoTime();

        ProgrammingExercise programmingExercise = participation.getProgrammingExercise();

        Course course = programmingExercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        long courseId = course.getId();

        // Exam exercises have highest priority, Exercises with due date in the past have lowest priority
        int priority = determinePriority(programmingExercise, participation, options.triggerAll());
        priority = addPenaltyIfTestCourse(course, priority);

        ZonedDateTime submissionDate = ZonedDateTime.now();

        String buildJobId = (options.restricted() ? RESTRICTED_BUILD_PREFIX : "") + participation.getId() + submissionDate.toInstant().toEpochMilli();

        var sharedData = options.sharedData();
        var programmingExerciseBuildConfig = sharedData.resolved() ? sharedData.buildConfig() : loadBuildConfig(programmingExercise);

        var buildStatistics = sharedData.resolved() ? sharedData.buildStatistics() : loadBuildStatistics(programmingExercise);

        long estimatedDuration = (buildStatistics != null && buildStatistics.getBuildDurationSeconds() > 0) ? buildStatistics.getBuildDurationSeconds() : DEFAULT_BUILD_DURATION;
        estimatedDuration = Math.round(estimatedDuration * BUILD_DURATION_SAFETY_FACTOR);

        JobTimingInfo jobTimingInfo = new JobTimingInfo(submissionDate, null, null, null, estimatedDuration);

        BuildPlanPhasesDTO buildPlanPhases = parseBuildPlan(programmingExerciseBuildConfig);

        RepositoryInfo repositoryInfo = getRepositoryInfo(participation, triggeredByPushTo, programmingExerciseBuildConfig);

        List<ContainerBuild> containerBuilds = resolveContainerBuilds(
                new ContainerBuildInputs(participation, buildPlanPhases, commits, programmingExerciseBuildConfig, options.restricted()));

        boolean multiContainerBuild = containerBuilds.size() > 1;

        BuildAgentDTO buildAgent = new BuildAgentDTO(null, null, null);
        long buildJobDataNanos = System.nanoTime() - stageStart;
        stageStart = System.nanoTime();

        // Save every job before publishing any: finalizeCompletedBuildGroups treats a group as complete once all of its
        // jobs in the database have finished, so a sibling whose row did not exist yet would be left out. A job saved but
        // never published stays QUEUED, which the missing-job check retries.
        List<BuildJobQueueItem> queueItems = new ArrayList<>(containerBuilds.size());
        for (int containerIndex = 0; containerIndex < containerBuilds.size(); containerIndex++) {
            ContainerBuild containerBuild = containerBuilds.get(containerIndex);
            BuildConfig buildConfig = containerBuild.buildConfig();
            String containerName = containerBuild.containerName();
            // The group id is this trigger's build id, so a retry or a re-push of the same commit opens a new group instead
            // of joining one that is still merging.
            BuildJobQueueItem.BuildGroupMembership buildGroup = containerName != null
                    ? new BuildJobQueueItem.BuildGroupMembership(buildJobId, containerBuilds.size(), containerName)
                    : null;

            RepositoryInfo scopedRepositoryInfo = scopeRepositoryInfo(repositoryInfo, containerBuild.container());

            String jobId = multiContainerBuild ? buildJobId + "-" + containerIndex : buildJobId;

            // The credential the agent that claims this job will clone with. Scoped to this job's repositories and valid
            // only while the job is in the processing list, so it replaces the installation-wide build agent password
            // rather than adding to it.
            String cloneToken = buildJobCloneTokenService.generateCloneToken();

            BuildJobQueueItem buildJobQueueItem = new BuildJobQueueItem(jobId, participation.getBuildPlanId(), buildAgent, participation.getId(), courseId,
                    programmingExercise.getId(), options.retryCount(), priority, null, scopedRepositoryInfo, jobTimingInfo, buildConfig, null, buildGroup, cloneToken);

            // Save the build job before adding it to the queue to ensure it exists in the database.
            // This prevents potential race conditions where a build agent pulls the job from the queue very quickly before it is persisted,
            // leading to a failed update operation due to a missing record.
            BuildJob job = buildJobRepository.save(new BuildJob(buildJobQueueItem, BuildStatus.QUEUED, null));
            if (dispatch != null) {
                Long requestId = testPushService.request(dispatch.context(), job.getRepositoryType(), job.getRetryCount(), dispatch.testsCommitHash(), job);
                dispatch.requests().put(jobId, requestId);
            }
            queueItems.add(buildJobQueueItem);
        }
        publishBuildJobs(queueItems, programmingExercise, participation, priority, jobTimingInfo, dispatch);

        long persistAndEnqueueNanos = System.nanoTime() - stageStart;
        // Queueing a build was measured as effectively the whole latency of a git push under exam load, while each
        // individual step is a few milliseconds when uncontended. Report the breakdown when a call is slow, so a
        // regression can be attributed to a step rather than guessed at.
        logIfSlow(participation.getId(), commitHashNanos, buildJobDataNanos, persistAndEnqueueNanos);
    }

    private void publishBuildJobs(List<BuildJobQueueItem> queueItems, ProgrammingExercise programmingExercise, ProgrammingExerciseParticipation participation, int priority,
            JobTimingInfo jobTimingInfo, @Nullable TestsDispatch dispatch) {
        var buildJobQueue = distributedDataAccessService.getDistributedBuildJobQueue();
        for (BuildJobQueueItem buildJobQueueItem : queueItems) {
            boolean added = buildJobQueue.add(buildJobQueueItem);
            Long requestId = dispatch == null ? null : dispatch.requests().get(buildJobQueueItem.id());
            if (requestId != null) {
                testPushService.dispatched(requestId, added ? Dispatch.SUBMITTED : Dispatch.FAILED);
            }
            log.info("Added build job {} for exercise {} and participation {} and container {} with priority {} to the queue", buildJobQueueItem.id(),
                    programmingExercise.getShortName(), participation.getId(), buildJobQueueItem.buildGroup() == null ? null : buildJobQueueItem.buildGroup().containerName(),
                    priority);

            distributedDataAccessService.getDistributedDockerImageCleanupInfo().put(buildJobQueueItem.buildConfig().dockerImage(), jobTimingInfo.submissionDate());
        }
    }

    private void logIfSlow(long participationId, long commitHashNanos, long buildJobDataNanos, long persistAndEnqueueNanos) {
        long totalMillis = (commitHashNanos + buildJobDataNanos + persistAndEnqueueNanos) / 1_000_000;
        if (totalMillis >= SLOW_TRIGGER_LOG_THRESHOLD_MILLIS) {
            log.info("Slow build trigger for participation {}: {} ms total (commit hashes {} ms, build job data {} ms, persist and enqueue {} ms)", participationId, totalMillis,
                    commitHashNanos / 1_000_000, buildJobDataNanos / 1_000_000, persistAndEnqueueNanos / 1_000_000);
        }
    }

    /**
     * The commits a build checks out: the one that triggered it and the heads of the assignment and test repositories.
     *
     * @return the resolved revisions, with null for a repository that has no commit yet
     */
    private BuildCommits resolveBuildCommits(ProgrammingExerciseParticipation participation, @Nullable String triggeringCommitHash, @Nullable RepositoryType triggeredByPushTo,
            SharedBuildTriggerData sharedData) {
        String commitHashToBuild = triggeringCommitHash;
        // Commit hash related to the repository that will be tested
        String assignmentCommitHash;

        // Commit hash related to the test repository
        String testCommitHash;

        if (triggeredByPushTo == null || triggeredByPushTo.equals(RepositoryType.AUXILIARY)) {
            assignmentCommitHash = getCommitHashOrNull(participation.getVcsRepositoryUri(), "assignment repository");
            testCommitHash = testCommitHashFrom(sharedData, participation);
        }
        else if (triggeredByPushTo.equals(RepositoryType.TESTS)) {
            assignmentCommitHash = getCommitHashOrNull(participation.getVcsRepositoryUri(), "assignment repository");
            if (commitHashToBuild == null) {
                commitHashToBuild = testCommitHashFrom(sharedData, participation);
            }
            testCommitHash = commitHashToBuild;
        }
        else {
            assignmentCommitHash = commitHashToBuild;
            testCommitHash = testCommitHashFrom(sharedData, participation);
        }

        return new BuildCommits(commitHashToBuild, assignmentCommitHash, testCommitHash);
    }

    /**
     * The commits a build checks out.
     *
     * @param commitHashToBuild    the commit that triggered the build, if it was triggered by one
     * @param assignmentCommitHash the commit of the assignment repository
     * @param testCommitHash       the commit of the test repository
     */
    private record BuildCommits(@Nullable String commitHashToBuild, @Nullable String assignmentCommitHash, @Nullable String testCommitHash) {
    }

    /**
     * What every container of a build is configured from.
     *
     * @param participation the participation that is built
     * @param buildPlan     the build plan of the exercise
     * @param commits       the commits the build checks out
     * @param buildConfig   the build configuration of the exercise
     * @param restricted    whether the build runs under the restricted policy
     */
    private record ContainerBuildInputs(ProgrammingExerciseParticipation participation, BuildPlanPhasesDTO buildPlan, BuildCommits commits,
            ProgrammingExerciseBuildConfig buildConfig, boolean restricted) {
    }

    private record ContainerBuild(@Nullable String containerName, BuildConfig buildConfig, BuildContainerDTO container) {
    }

    // -------Helper methods for triggerBuild()-------

    /**
     * Collects all necessary information regarding the repositories involved in the build job processing.
     *
     * @param participation     the participation for which to get the repository information
     * @param triggeredByPushTo type of the repository that was pushed to and triggered the build job
     * @return the repository information for the given participation
     */
    private RepositoryInfo getRepositoryInfo(ProgrammingExerciseParticipation participation, RepositoryType triggeredByPushTo, ProgrammingExerciseBuildConfig buildConfig) {

        ProgrammingExercise programmingExercise = participation.getProgrammingExercise();

        Collection<AuxiliaryRepository> auxiliaryRepositories;

        // If the auxiliary repositories are not initialized, we need to fetch them from the database.
        if (Hibernate.isInitialized(participation.getProgrammingExercise().getAuxiliaryRepositories())) {
            auxiliaryRepositories = programmingExercise.getAuxiliaryRepositories();
        }
        else {
            auxiliaryRepositories = auxiliaryRepositoryRepository.findByExerciseId(participation.getProgrammingExercise().getId());
        }

        String assignmentRepositoryUri = participation.getRepositoryUri();
        String testRepositoryUri = programmingExercise.getTestRepositoryUri();
        String solutionRepositoryUri = null;
        String[] auxiliaryRepositoryUris = auxiliaryRepositories.stream().map(AuxiliaryRepository::getRepositoryUri).toArray(String[]::new);
        String[] auxiliaryRepositoryCheckoutDirectories1 = auxiliaryRepositories.stream().map(AuxiliaryRepository::getCheckoutDirectory).toArray(String[]::new);

        if (buildConfig.getCheckoutSolutionRepository()) {
            ProgrammingLanguageFeature programmingLanguageFeature = programmingLanguageFeatureService.getProgrammingLanguageFeatures(programmingExercise.getProgrammingLanguage());
            if (programmingLanguageFeature.checkoutSolutionRepositoryAllowed()) {
                var solutionParticipation = solutionProgrammingExerciseParticipationRepository.findByProgrammingExerciseId(participation.getProgrammingExercise().getId());
                if (solutionParticipation.isPresent()) {
                    solutionRepositoryUri = solutionParticipation.get().getRepositoryUri();
                }
            }
        }

        LocalVCRepositoryUri vcsRepositoryUri = participation.getVcsRepositoryUri();
        if (vcsRepositoryUri == null) {
            throw new LocalCIException("The repository uri of participation " + participation.getId() + " is missing or invalid");
        }

        String repositoryTypeOrUserName = vcsRepositoryUri.repositoryNameWithoutProjectKey();

        String repositoryName = vcsRepositoryUri.repositorySlug();

        RepositoryType repositoryType;
        // Only template, solution and user repositories are build
        if (repositoryTypeOrUserName.equals("exercise")) {
            repositoryType = RepositoryType.TEMPLATE;
        }
        else if (repositoryTypeOrUserName.equals("solution")) {
            repositoryType = RepositoryType.SOLUTION;
        }
        else {
            repositoryType = RepositoryType.USER;
        }

        // if the build is not triggered by a push to the test or an auxiliary repository, it was triggered by a push to its own repository
        if (triggeredByPushTo == null) {
            triggeredByPushTo = repositoryType;
        }

        return new RepositoryInfo(repositoryName, repositoryType, triggeredByPushTo, assignmentRepositoryUri, testRepositoryUri, solutionRepositoryUri, auxiliaryRepositoryUris,
                auxiliaryRepositoryCheckoutDirectories1);

    }

    private BuildPlanPhasesDTO parseBuildPlan(ProgrammingExerciseBuildConfig buildConfig) throws LocalCIException {
        try {
            return BuildPlanPhasesDTO.fromBuildPlanConfiguration(buildConfig.getBuildPlanConfiguration());
        }
        catch (JacksonException e) {
            throw new LocalCIException("The build plan configuration is invalid for build config " + buildConfig.getId(), e);
        }
    }

    /**
     * Restricts the repositories provisioned into a container to the ones it lists, so a container that does not list
     * the test repository never receives the instructor's tests. The participation's own repository is always provided.
     *
     * @param full      the full repository information of the participation
     * @param container the container to scope for; a container without a repository list receives every repository
     * @return the repository information restricted to what the container lists
     */
    private RepositoryInfo scopeRepositoryInfo(RepositoryInfo full, BuildContainerDTO container) {
        if (container.repositories() == null) {
            return full;
        }
        Set<RepositoryType> types = container.repositories().stream().map(BuildContainerRepositoryDTO::type).collect(Collectors.toSet());
        String testRepositoryUri = types.contains(RepositoryType.TESTS) ? full.testRepositoryUri() : null;
        String solutionRepositoryUri = types.contains(RepositoryType.SOLUTION) ? full.solutionRepositoryUri() : null;
        boolean includeAuxiliary = types.contains(RepositoryType.AUXILIARY);
        String[] auxiliaryRepositoryUris = includeAuxiliary ? full.auxiliaryRepositoryUris() : new String[0];
        String[] auxiliaryRepositoryCheckoutDirectories = includeAuxiliary ? full.auxiliaryRepositoryCheckoutDirectories() : new String[0];
        return new RepositoryInfo(full.repositoryName(), full.repositoryType(), full.triggeredByPushTo(), full.assignmentRepositoryUri(), testRepositoryUri, solutionRepositoryUri,
                auxiliaryRepositoryUris, auxiliaryRepositoryCheckoutDirectories);
    }

    private List<ContainerBuild> resolveContainerBuilds(ContainerBuildInputs inputs) {
        final List<BuildContainerDTO> containers = inputs.buildPlan().effectiveContainers();

        if (containers.size() <= 1) {
            final BuildContainerDTO container = containers.isEmpty() ? defaultContainer(inputs) : containers.getFirst();
            BuildConfig config = buildConfigForContainer(inputs, container);
            return List.of(new ContainerBuild(null, config, container));
        }

        List<ContainerBuild> containerBuilds = new ArrayList<>(containers.size());
        for (BuildContainerDTO container : containers) {
            BuildConfig config = buildConfigForContainer(inputs, container);
            containerBuilds.add(new ContainerBuild(container.name(), config, container));
        }
        return containerBuilds;
    }

    /**
     * The container a build plan without any phase is built in: it runs the default phases of the exercise in the image of
     * the plan and scopes no repositories.
     *
     * @param inputs the inputs of the build
     * @return the default container of the exercise
     */
    private BuildContainerDTO defaultContainer(ContainerBuildInputs inputs) {
        return new BuildContainerDTO(BuildContainerDTO.DEFAULT_CONTAINER_NAME, inputs.buildPlan().dockerImage(),
                buildPhasesTemplateService.getDefaultBuildPlanPhasesFor(inputs.participation().getProgrammingExerciseElseThrow(), inputs.buildConfig()));
    }

    private BuildConfig buildConfigForContainer(ContainerBuildInputs inputs, BuildContainerDTO container) {
        ProgrammingExerciseParticipation participation = inputs.participation();
        ProgrammingExerciseBuildConfig buildConfig = inputs.buildConfig();
        ProgrammingExercise programmingExercise = participation.getProgrammingExercise();
        String branch = participation instanceof ProgrammingExerciseStudentParticipation studentParticipation ? studentParticipation.getBranch() : buildConfig.getBranch();
        ProgrammingLanguage programmingLanguage = programmingExercise.getProgrammingLanguage();
        ProjectType projectType = programmingExercise.getProjectType();
        boolean staticCodeAnalysisEnabled = programmingExercise.isStaticCodeAnalysisEnabled();
        boolean sequentialTestRunsEnabled = buildConfig.hasSequentialTestRuns();

        final List<BuildPhaseDTO> phases = container.phases();
        final String dockerImage = container.dockerImage() == null ? buildPhasesTemplateService.getDefaultDockerImageFor(programmingExercise) : container.dockerImage();
        // the container's Docker flags override the exercise's for its job, see BuildContainerDockerFlagsDTO
        DockerRunConfig dockerRunConfig = programmingExerciseBuildConfigService.getDockerRunConfig(buildConfig, programmingExercise, container.dockerFlags());
        if (inputs.restricted()) {
            dockerRunConfig = restrictedRunConfig(dockerRunConfig);
        }

        final List<BuildPhaseDTO> activePhases = buildPhaseEvaluationService.determineActiveBuildPhases(phases, participation);

        final Set<String> resultPathsSet = BuildPhaseEvaluationService.gatherResultPaths(activePhases);
        final List<String> resultPaths = finalizeResultPaths(buildConfig, resultPathsSet.stream());

        boolean prewarmEligible = usesPrewarmedGradleProfile(programmingLanguage, projectType, buildConfig, activePhases);
        final String buildScript = localCIBuildConfigurationService.createBuildScriptFromActivePhases(buildConfig, activePhases, prewarmEligible);

        final int timeoutSeconds = timeoutSecondsOf(container, buildConfig.getTimeoutSeconds());

        return new BuildConfig(buildScript, dockerImage, inputs.commits().commitHashToBuild(), inputs.commits().assignmentCommitHash(), inputs.commits().testCommitHash(), branch,
                programmingLanguage, projectType, staticCodeAnalysisEnabled, sequentialTestRunsEnabled, resultPaths, timeoutSeconds, buildConfig.getAssignmentCheckoutPath(),
                buildConfig.getTestCheckoutPath(), buildConfig.getSolutionCheckoutPath(), dockerRunConfig);
    }

    /**
     * The timeout of a container's build job: the container's own if it sets one, otherwise the exercise's. A container
     * timeout tightens the exercise timeout, which has to cover the slowest container, so it is capped at it. The
     * validator rejects a larger container timeout on save; the cap covers a plan stored before that rule. An exercise
     * timeout of 0 means the instance default, which the agent applies as the bound of every job anyway.
     *
     * @param container              the container to build
     * @param exerciseTimeoutSeconds the timeout configured on the exercise, 0 for the instance default
     * @return the timeout of the job in seconds
     */
    private static int timeoutSecondsOf(BuildContainerDTO container, int exerciseTimeoutSeconds) {
        if (container.timeoutSeconds() == null) {
            return exerciseTimeoutSeconds;
        }
        if (exerciseTimeoutSeconds <= 0) {
            return container.timeoutSeconds();
        }
        return Math.min(container.timeoutSeconds(), exerciseTimeoutSeconds);
    }

    static boolean usesPrewarmedGradleProfile(ProgrammingLanguage language, @Nullable ProjectType projectType, ProgrammingExerciseBuildConfig settings,
            List<BuildPhaseDTO> activePhases) {
        return language == ProgrammingLanguage.JAVA && projectType != null && projectType.isGradle() && !settings.hasSequentialTestRuns()
                && isDefaultCheckout(settings.getTestCheckoutPath(), "") && isDefaultCheckout(settings.getAssignmentCheckoutPath(), ASSIGNMENT_REPO_NAME)
                && isDefaultCheckout(settings.getSolutionCheckoutPath(), SOLUTION_REPO_NAME)
                && (matchesGradlePlan(activePhases, PREWARM_PHASE_SCRIPTS) || matchesGradlePlan(activePhases, EARLIER_GRADLE_SCRIPTS));
    }

    private static boolean matchesGradlePlan(List<BuildPhaseDTO> phases, Map<String, String> scripts) {
        if (phases.size() != 2 && phases.size() != 3) {
            return false;
        }
        return "compile".equals(phases.getFirst().name()) && !phases.getFirst().forceRun() && "test".equals(phases.get(1).name()) && !phases.get(1).forceRun()
                && (phases.size() == 2 || ("static_code_analysis".equals(phases.getLast().name()) && phases.getLast().forceRun()))
                && phases.stream().allMatch(phase -> phase.script() != null && phase.script().replace("\r\n", "\n").strip().equals(scripts.get(phase.name())));
    }

    private static boolean isDefaultCheckout(String path, String defaultPath) {
        return StringUtils.isBlank(path) || defaultPath.equals(StringUtils.strip(path, "/"));
    }

    static DockerRunConfig restrictedRunConfig(@Nullable DockerRunConfig original) {
        return original == null ? new DockerRunConfig(List.of(), "none", 0, 0, 0)
                : new DockerRunConfig(List.of(), "none", original.cpuCount(), original.memory(), original.memorySwap());
    }

    private List<String> finalizeResultPaths(final ProgrammingExerciseBuildConfig buildConfig, final Stream<String> resultPaths) {
        List<String> resultPathsList = resultPaths.map(path -> LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/testing-dir/" + path).toList();
        resultPathsList = buildScriptProviderService.replaceResultPathsPlaceholders(resultPathsList, buildConfig);
        return resultPathsList;
    }

    private ProgrammingExerciseBuildConfig loadBuildConfig(ProgrammingExercise programmingExercise) {
        return programmingExerciseBuildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(programmingExercise.getId());
    }

    /**
     * @param sharedData    the inputs the caller resolved for the whole exercise
     * @param participation the participation being triggered
     * @return the head commit of the exercise's test repository, taken from the caller when it resolved it and read
     *         from the repository otherwise
     */
    private String testCommitHashFrom(SharedBuildTriggerData sharedData, ProgrammingExerciseParticipation participation) {
        if (sharedData.resolved()) {
            return sharedData.testCommitHash();
        }
        return getCommitHashOrNull(participation.getProgrammingExerciseElseThrow().getVcsTestRepositoryUri(), "test repository");
    }

    private ProgrammingExerciseBuildStatistics loadBuildStatistics(ProgrammingExercise programmingExercise) {
        return programmingExerciseBuildStatisticsRepository.findByExerciseId(programmingExercise.getId()).orElse(null);
    }

    /**
     * Determines the priority of the build job.
     * Lower values indicate higher priority.
     */
    private int determinePriority(ProgrammingExercise programmingExercise, ProgrammingExerciseParticipation participation, boolean triggerAll) {
        // Use the lowest priority if the build is part of a trigger all action
        if (triggerAll) {
            return PRIORITY_ALL_BUILDS;
        }

        // Builds that probably time out again must not delay the builds of other students. Exams are excluded, because quick feedback matters more there.
        if (!programmingExercise.isExamExercise() && participation instanceof StudentParticipation && haveLastBuildsTimedOut(participation.getId())) {
            return PRIORITY_REPEATED_TIMEOUTS;
        }

        // Check for practice exams and exam test runs
        if (programmingExercise.isExamExercise()) {
            if (!programmingExercise.getExam().getExamMode().isReal()) {
                return PRIORITY_NORMAL;
            }
            if (participation instanceof StudentParticipation sp && sp.isTestRun()) {
                return PRIORITY_NORMAL;
            }
        }

        // Submissions after the due date (e.g. practice mode or finished exams) have lowest priority
        if (exerciseDateService.isAfterDueDate(participation)) {
            return PRIORITY_PRACTICE;
        }

        // If the exercise is now an exam exercise, then the exam is currently ongoing
        // Here quick feedback is important, so we give it a higher priority
        if (programmingExercise.isExamExercise()) {
            return PRIORITY_EXAM_CONDUCTION;
        }

        // Reduce priority of optional exercises
        if (programmingExercise.getIncludedInOverallScore() == IncludedInOverallScore.NOT_INCLUDED) {
            return PRIORITY_OPTIONAL_EXERCISE;
        }

        return PRIORITY_NORMAL;
    }

    private boolean haveLastBuildsTimedOut(long participationId) {
        var lastBuilds = buildJobRepository.findTop3ByParticipationIdAndBuildStatusNotInOrderByBuildSubmissionDateDescIdDesc(participationId, INCONCLUSIVE_STATUSES);
        return lastBuilds.size() == 3 && lastBuilds.stream().allMatch(build -> build.getBuildStatus() == BuildStatus.TIMEOUT);
    }

    private int addPenaltyIfTestCourse(Course course, int priority) {
        return course.isTestCourse() ? priority + TESTCOURSE_PRIORITY_PENALTY : priority;
    }

    /**
     * Gets the commit hash from the repository or returns null if it cannot be retrieved.
     *
     * @param repositoryUri   the URI of the repository
     * @param repositoryLabel a human-readable label for the repository (used in log messages)
     * @return the commit hash as a string, or null if not available
     */
    @Nullable
    private String getCommitHashOrNull(LocalVCRepositoryUri repositoryUri, String repositoryLabel) {
        var commitHash = gitService.getLastCommitHash(repositoryUri);
        if (commitHash == null) {
            log.warn("Could not retrieve commit hash for {} - the repository may not have any commits yet", repositoryLabel);
            return null;
        }
        return commitHash;
    }
}
