package de.tum.cit.aet.artemis.sandbox.service;

import static de.tum.cit.aet.artemis.sandbox.service.SandboxConfigurationService.ENTITY_NAME;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository;
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.localci.service.ProgrammingExerciseFeedbackCreationService;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCPushProcessingService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.StagedContentValidator;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFile;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxConfigurationDTO;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryCheckout;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryFiles;

/**
 * Changes the exercise-tests repository of a programming exercise for the sandbox: in a private checkout, as one commit authored by the acting user, pushed
 * with a lease and processed like any other push. The commit is visible in the repository history and can be reverted there.
 */
@Conditional(SandboxEnabled.class)
@Lazy
@Service
public class SandboxTestRepositoryService {

    private static final Logger log = LoggerFactory.getLogger(SandboxTestRepositoryService.class);

    /** The error key of a change whose push was refused because the tests repository changed while the change was prepared. */
    public static final String CONCURRENT_CHANGE_ERROR_KEY = "sandboxConcurrentChange";

    private static final String COMMIT_TRAILER_KEY = "Changed-by";

    private static final String COMMIT_TRAILER_VALUE = "Artemis Sandbox";

    /** Marks the commits of this service whose push processing it runs itself, so a retry can tell an unprocessed change of its own from any other commit. */
    private static final String COMMIT_TRAILER = COMMIT_TRAILER_KEY + ": " + COMMIT_TRAILER_VALUE;

    /**
     * Records what a commit of this service did. Activating looks up the last deactivation by it, to restore the annotations as they were before. It is read
     * from the trailers of a commit only, because the message above them may be written by an instructor and say anything.
     */
    public static final String ACTION_TRAILER_KEY = "Sandbox-Action";

    private static final String ACTION_TRAILER = ACTION_TRAILER_KEY + ": ";

    /**
     * The sandbox commits whose push processing has not completed, by exercise id and commit hash. An entry is added before the commit is pushed and removed only
     * after the whole processing has returned, so a retry also resumes a processing that failed after it had already saved the solution submission.
     */
    private static final String PENDING_PROCESSING_MAP = "sandboxPendingProcessing";

    /**
     * The sandbox commits whose push processing completed, by exercise id and commit hash. It is the evidence that a retry must not process a commit again,
     * independently of LocalCI: with Jenkins, the processing only asks Jenkins to build, so no local build job or result exists until Jenkins reports back.
     */
    private static final String PROCESSED_MAP = "sandboxProcessedCommits";

    /** The changes accepted without a commit, see {@link #recordAcceptedWithoutCommit}. */
    private static final String ACCEPTED_WITHOUT_COMMIT_MAP = "sandboxAcceptedWithoutCommit";

    /** The prefix of the name of the lease that the processing of the sandbox commits of an exercise holds, see {@link #processingLease}. */
    private static final String PROCESSING_LEASE = "sandboxProcessing:";

    /** How long a retry can still resume a failed processing from the pending entry, and how long a completed processing is remembered. */
    private static final Duration PENDING_PROCESSING_TIME_TO_LIVE = Duration.ofDays(7);

    /**
     * The statuses of a saved build job that do not show that the job reached the build queue: LocalCI saves a job as QUEUED before it adds it to the queue,
     * and adding it can fail; MISSING marks a job that was found neither in the queue nor in processing.
     */
    private static final List<BuildStatus> NOT_ADMITTED_STATUSES = List.of(BuildStatus.QUEUED, BuildStatus.MISSING);

    /** How long a build agent may take from taking a job out of the queue to adding it to the jobs in processing, see {@link #isQueuedOrBuilding}. */
    static final Duration QUEUE_HANDOFF_GRACE = Duration.ofMillis(500);

    private final GitService gitService;

    private final BareGitRepositoryService bareGitRepositoryService;

    private final TempFileUtilService tempFileUtilService;

    private final Optional<LocalVCPushProcessingService> localVCPushProcessingService;

    private final SolutionProgrammingExerciseParticipationRepository solutionParticipationRepository;

    private final ProgrammingSubmissionRepository programmingSubmissionRepository;

    private final BuildJobRepository buildJobRepository;

    private final Optional<DistributedDataAccessService> distributedDataAccessService;

    private Duration queueHandoffGrace = QUEUE_HANDOFF_GRACE;

    private final DistributedDataProvider distributedDataProvider;

    private final SandboxConfigurationService configurationService;

    private final ProgrammingExerciseMutationGuardService mutationGuard;

    private final ProgrammingExerciseFeedbackCreationService feedbackCreationService;

    public SandboxTestRepositoryService(GitService gitService, BareGitRepositoryService bareGitRepositoryService, TempFileUtilService tempFileUtilService,
            Optional<LocalVCPushProcessingService> localVCPushProcessingService, SolutionProgrammingExerciseParticipationRepository solutionParticipationRepository,
            ProgrammingSubmissionRepository programmingSubmissionRepository, BuildJobRepository buildJobRepository,
            Optional<DistributedDataAccessService> distributedDataAccessService, DistributedDataProvider distributedDataProvider, SandboxConfigurationService configurationService,
            ProgrammingExerciseMutationGuardService mutationGuard, ProgrammingExerciseFeedbackCreationService feedbackCreationService) {
        this.mutationGuard = mutationGuard;
        this.feedbackCreationService = feedbackCreationService;
        this.gitService = gitService;
        this.bareGitRepositoryService = bareGitRepositoryService;
        this.tempFileUtilService = tempFileUtilService;
        this.localVCPushProcessingService = localVCPushProcessingService;
        this.solutionParticipationRepository = solutionParticipationRepository;
        this.programmingSubmissionRepository = programmingSubmissionRepository;
        this.buildJobRepository = buildJobRepository;
        this.distributedDataAccessService = distributedDataAccessService;
        this.distributedDataProvider = distributedDataProvider;
        this.configurationService = configurationService;
    }

    /**
     * Applies a change in a private checkout of the tests repository and pushes it. The shared working copy that the online editor uses is never touched,
     * so neither side can reset or commit the other's files. The push is leased on the commit the checkout started from: if someone pushed in between, it is
     * rejected, the request fails and nothing is overwritten.
     *
     * After the push, the push processing runs like after any other push: it triggers the template and solution builds, which then use the changed sandbox.
     *
     * @param exercise      the programming exercise
     * @param user          the acting user, who authors the commit
     * @param commitMessage the message of the commit
     * @param action        what the change does, recorded in the commit so a later activation can find the last deactivation
     * @param change        changes the files of the checkout
     * @return the configuration after the change
     * @throws AccessForbiddenException if the course has ended: like a push to the tests repository, see
     *                                      {@link de.tum.cit.aet.artemis.programming.service.RepositoryAccessService#checkCourseOpenElseThrow}, a change is
     *                                      refused until the end date of the course is extended
     */
    public SandboxConfigurationDTO changeTestRepository(ProgrammingExercise exercise, User user, String commitMessage, String action, Consumer<Repository> change) {
        return change(exercise, user, commitMessage, action, "", change, (repository, _) -> configurationAfter(exercise, repository));
    }

    /**
     * The configuration that the change leaves in the repository. If the branch moved past the checkout, e.g. because someone pushed while a retry resumed the
     * processing, the processing built the newer head, so the configuration of that head is returned instead of the one of the checkout.
     */
    private SandboxConfigurationDTO configurationAfter(ProgrammingExercise exercise, Repository repository) {
        String branch = configurationService.repositoryBranch(exercise);
        try (Repository serverRepository = serverRepository(exercise, branch)) {
            String head = serverHead(serverRepository, branch);
            if (head != null && !head.equals(gitService.getLocalHeadHash(repository))) {
                return configurationService.getConfiguration(exercise);
            }
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return configurationService.getConfiguration(repository.getLocalPath());
    }

    /**
     * Like {@link #changeTestRepository(ProgrammingExercise, User, String, String, Consumer)}, with further trailers for the commit, but without reading the
     * configuration of the checkout afterwards: the caller reads what it needs from the pushed commit, so that a failed read after the push is not reported
     * as a failed push.
     *
     * @param exercise      the programming exercise
     * @param user          the acting user, who authors the commit
     * @param commitMessage the message of the commit
     * @param action        what the change does, recorded in the commit
     * @param trailers      further trailer lines of the commit, each ending with a line break; empty for none
     * @param change        changes the files of the checkout
     * @return the hash of the commit the change created; null if the change wrote nothing new, so that no commit was created
     */
    public @Nullable String commitToTestRepository(ProgrammingExercise exercise, User user, String commitMessage, String action, String trailers, Consumer<Repository> change) {
        return change(exercise, user, commitMessage, action, trailers, change, (_, commitHash) -> commitHash);
    }

    /**
     * Applies a change to a checkout of the tests repository, commits it and pushes it.
     *
     * @param afterChange reads what the caller needs from the checkout once the change is pushed, e.g. its configuration, with the hash of the commit the
     *                        change created, or null if the change wrote nothing new
     * @return what {@code afterChange} read
     */
    private <T> T change(ProgrammingExercise exercise, User user, String commitMessage, String action, String trailers, Consumer<Repository> change,
            BiFunction<Repository, @Nullable String, T> afterChange) {
        // Like a push to the tests repository, a change is refused once the course has ended, see RepositoryAccessService#checkCourseOpenElseThrow.
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        if (course != null && ExerciseDateService.isCourseEnded(course.getEndDate())) {
            throw new AccessForbiddenException("The course has ended. Extend the course end date to change the sandbox of this exercise.");
        }
        LocalVCRepositoryUri testRepositoryUri = configurationService.testRepositoryUri(exercise);
        String branch = configurationService.repositoryBranch(exercise);
        Repository repository = null;
        Path temporaryCheckout = null;
        try {
            temporaryCheckout = tempFileUtilService.createTempDirectory("sandbox-");
            repository = gitService.getOrCheckoutRepositoryOnBranch(testRepositoryUri, temporaryCheckout.resolve("repository"), branch);
            String checkedOutHead = gitService.getLocalHeadHash(repository);
            rejectSymbolicLinks(exercise, repository);
            change.accept(repository);
            boolean changed = gitService.stageAllChanges(repository);
            requireStagedPolicyFiles(repository);
            String commitHash = null;
            if (changed) {
                requireWithinRepositoryLimits(testRepositoryUri, branch, repository);
                String allTrailers = "\n\n" + trailers + ACTION_TRAILER + action + "\n" + COMMIT_TRAILER;
                commitHash = gitService.commitStagedChanges(repository, commitMessage + allTrailers, user);
                // The live-save boundary of the exercise is held only while the change is pushed and its version is created, so that no build result arrives
                // while it is held, whose test cases would then not be discovered. Releasing it admits the builds, see pushAndProcess.
                try (var _ = claimBoundary(exercise)) {
                    pushAndProcess(exercise, user, repository, branch, commitHash, checkedOutHead);
                }
            }
            else if (checkedOutHead != null) {
                // Only a sandbox commit whose processing did not complete is resumed. Its retry creates the version of the head, too, in case the attempt that
                // pushed the change failed before; an unchanged exercise gets none. The deferred processing checks again under the processing lease. A retry
                // of a change that was processed holds no boundary, so a build result of that change that arrives meanwhile still has its test cases discovered.
                // The decision, the version and the processing run under the processing lease, so that the processing of another request cannot complete
                // in between and admit builds whose results would arrive while this retry holds the boundary, which would then skip their discovery.
                DistributedLock lease = processingLease(exercise);
                lease.lock();
                try (Repository serverRepository = serverRepository(exercise, branch)) {
                    String head = serverHead(serverRepository, branch);
                    if (head != null && unprocessedSandboxCommit(exercise, serverRepository, head).isPresent()) {
                        try (var _ = claimBoundary(exercise)) {
                            createExerciseVersion(exercise, user, branch, head);
                            mutationGuard.afterExternalMutation(exercise.getId(),
                                    () -> withProcessingFailure(exercise, checkedOutHead, () -> resumeProcessing(exercise, user, branch, head)));
                        }
                    }
                }
                finally {
                    lease.unlock();
                }
            }
            return afterChange.apply(repository, commitHash);
        }
        catch (GitAPIException | IOException | UncheckedIOException e) {
            // Writing a file of the checkout throws UncheckedIOException; like a failed push, it leaves nothing pushed.
            log.error("Could not apply the sandbox change to the tests repository of exercise {}", exercise.getId(), e);
            throw new InternalServerErrorAlertException("Could not push the sandbox change to the tests repository.", ENTITY_NAME, "sandboxPushFailed");
        }
        finally {
            if (repository != null) {
                repository.closeBeforeDelete();
            }
            if (temporaryCheckout != null && !FileUtils.deleteQuietly(temporaryCheckout.toFile())) {
                log.warn("Could not delete the temporary sandbox checkout {}", temporaryCheckout);
            }
        }
    }

    /**
     * Claims the live-save boundary of the exercise. A build result that arrives while it is held skips the discovery of its test cases, e.g. the result of a
     * push after the checkout, which also rejects the push of this change, so that no further build would discover them. Such a discovery is replayed once
     * the boundary is released, whether the change was pushed or not; it checks again that the result belongs to the current heads.
     */
    private ProgrammingExerciseMutationGuardService.MutationLease claimBoundary(ProgrammingExercise exercise) {
        ProgrammingExerciseMutationGuardService.MutationLease lease = mutationGuard.claimExternalMutation(exercise.getId());
        mutationGuard.afterExternalMutation(exercise.getId(), () -> replaySkippedTestCaseDiscovery(exercise));
        return lease;
    }

    /**
     * Replays the discovery of test cases that build results skipped while a lease of the exercise was held; it checks again that each result belongs to the
     * current heads. A failure is logged, since the change itself is not affected.
     */
    void replaySkippedTestCaseDiscovery(ProgrammingExercise exercise) {
        try {
            feedbackCreationService.replaySkippedTestCaseDiscovery(exercise.getId());
        }
        catch (RuntimeException e) {
            // The change itself is not affected; the next build of the current heads discovers the test cases.
            log.warn("Could not replay the skipped test case discovery of exercise {}", exercise.getId(), e);
        }
    }

    /**
     * Refuses a change whose staged content breaks a limit that a push to the tests repository has to keep, e.g. a policy that grows the repository beyond
     * its configured size, like the online editor refuses such a commit, see {@link StagedContentValidator}. The change is not pushed then.
     *
     * @throws BadRequestAlertException if the staged content breaks a limit
     */
    private void requireWithinRepositoryLimits(LocalVCRepositoryUri testRepositoryUri, String branch, Repository repository) {
        try (Repository destination = bareGitRepositoryService.getBareRepository(testRepositoryUri, branch, false)) {
            StagedContentValidator.validate(repository, destination, bareGitRepositoryService.getMaxRepositorySizeBytes(repository));
        }
    }

    /**
     * Pushes the commit and runs the push processing. The change is recorded as pending first, so a retry can tell that its processing has not completed if
     * the push succeeds but the processing fails.
     */
    private void pushAndProcess(ProgrammingExercise exercise, User user, Repository repository, String branch, String commitHash, String checkedOutHead)
            throws GitAPIException, IOException {
        if (localVCPushProcessingService.isPresent()) {
            pendingProcessing().put(pendingProcessingKey(exercise, commitHash), commitHash);
        }
        if (!pushWithLease(exercise, repository, commitHash, branch, checkedOutHead)) {
            // Someone pushed on top of the change before its push was confirmed. That push is processed on its own, at the newer head; processing this commit
            // now would build an older state of the tests, e.g. without test cases the newer commit added. The pending entry stays, so a retry resumes the
            // processing at the head if the processing of that push fails as well.
            return;
        }
        // The version of the exercise is created while the request holds the live-save boundary, which a competing writer could hold afterwards. The builds
        // are admitted only once the request released it, since a build result that arrives while it is held skips the discovery of its test cases. The
        // pending entry lets a retry resume the processing if it fails then.
        // The results are marked as outdated right after the push, before the version, whose failure starts no build, so that they do not look current
        // meanwhile; the processing marks them again.
        markResultsOutdated(exercise, branch, commitHash);
        createExerciseVersion(exercise, user, branch, commitHash);
        mutationGuard.afterExternalMutation(exercise.getId(), () -> withProcessingFailure(exercise, commitHash, () -> process(exercise, user, branch, commitHash)));
    }

    /** Processes a pushed sandbox commit unless its processing completed already or someone pushed on top of it. */
    private void process(ProgrammingExercise exercise, User user, String branch, String commitHash) throws IOException {
        DistributedLock lease = processingLease(exercise);
        lease.lock();
        try (Repository serverRepository = serverRepository(exercise, branch)) {
            if (processingCompleted(exercise, commitHash)) {
                // An earlier send of the same request created the very same commit, e.g. within the same second, or a retry resumed it while this call
                // waited for the lease, and its processing completed already.
                pendingProcessing().remove(pendingProcessingKey(exercise, commitHash));
                return;
            }
            // Someone may have pushed on top of the change while this call waited for the lease. That push is processed on its own, at the newer head, like
            // after a push whose answer showed a newer head; the pending entry stays for a retry.
            if (!commitHash.equals(serverHead(serverRepository, branch))) {
                return;
            }
            processPushToTestRepository(exercise, configurationService.testRepositoryUri(exercise), branch, commitHash, user);
        }
        finally {
            lease.unlock();
        }
    }

    /**
     * A retry after the processing of an earlier change failed: the change is already pushed, so the processing is resumed at the head of the server, which
     * contains it. The head is read while the lease is held, since another push may have advanced the branch after the checkout of the retry: processing the
     * older head of the checkout would build an older state of the tests, e.g. without test cases the newer push added.
     *
     * Only the head whose version this retry created is processed, since the processing does not create a version. If another save pushed a successor after
     * that version was created, e.g. once this retry released the live-save boundary, the successor is left to its own processing or to a later retry, which
     * creates its version first. If it still needs processing then, the retry fails like a failed processing, so that it is retried.
     *
     * @param versionedHead the head whose version this retry created
     */
    private void resumeProcessing(ProgrammingExercise exercise, User user, String branch, String versionedHead) throws IOException {
        DistributedLock lease = processingLease(exercise);
        lease.lock();
        try (Repository serverRepository = serverRepository(exercise, branch)) {
            String head = serverHead(serverRepository, branch);
            Optional<String> unprocessed = head == null ? Optional.empty() : unprocessedSandboxCommit(exercise, serverRepository, head);
            if (unprocessed.isPresent() && !versionedHead.equals(head)) {
                log.warn("The tests repository of exercise {} advanced from {} to {} before the processing was resumed, so the processing is left to a later retry",
                        exercise.getId(), versionedHead, head);
                throw new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started. Please retry.", ENTITY_NAME,
                        "sandboxProcessingFailed");
            }
            if (unprocessed.isPresent()) {
                processPushToTestRepository(exercise, configurationService.testRepositoryUri(exercise), branch, head, user);
                // The processing of the head built the unprocessed sandbox commit, too.
                completeProcessing(exercise, unprocessed.get());
            }
        }
        finally {
            lease.unlock();
        }
    }

    /**
     * Creates the version of the exercise for a pushed commit of the tests repository, see {@link LocalVCPushProcessingService#createExerciseVersionOfPush}. A
     * failure is reported like a failed processing, which a retry resumes.
     */
    private void markResultsOutdated(ProgrammingExercise exercise, String branch, String commitHash) {
        localVCPushProcessingService.ifPresent(pushProcessingService -> {
            try (Repository serverRepository = serverRepository(exercise, branch)) {
                pushProcessingService.markResultsOutdatedByTestsPush(serverRepository);
            }
            catch (RuntimeException e) {
                log.error("Could not mark the results of exercise {} as outdated for the sandbox commit {}", exercise.getId(), commitHash, e);
                throw new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started. Please retry.", ENTITY_NAME,
                        "sandboxProcessingFailed");
            }
        });
    }

    private void createExerciseVersion(ProgrammingExercise exercise, User user, String branch, String commitHash) {
        localVCPushProcessingService.ifPresent(pushProcessingService -> {
            try (Repository serverRepository = serverRepository(exercise, branch)) {
                pushProcessingService.createExerciseVersionOfPush(commitHash, serverRepository, user);
            }
            catch (RuntimeException e) {
                log.error("Could not create the exercise version for the sandbox commit {} of exercise {}", commitHash, exercise.getId(), e);
                throw new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started. Please retry.", ENTITY_NAME,
                        "sandboxProcessingFailed");
            }
        });
    }

    /** A processing step that reads the repository of the server. */
    @FunctionalInterface
    private interface ProcessingStep {

        void run() throws IOException;
    }

    /** Runs a processing step and reports a failure to read the repository of the server like a failed processing, which a retry resumes. */
    private void withProcessingFailure(ProgrammingExercise exercise, String commitHash, ProcessingStep step) {
        try {
            step.run();
        }
        catch (IOException e) {
            log.error("Could not read the tests repository of exercise {} to process the sandbox commit {}", exercise.getId(), commitHash, e);
            throw new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started. Please retry.", ENTITY_NAME, "sandboxProcessingFailed");
        }
    }

    private Repository serverRepository(ProgrammingExercise exercise, String branch) {
        return bareGitRepositoryService.getBareRepository(configurationService.testRepositoryUri(exercise), branch, false);
    }

    /** @return the commit the branch points to in the repository of the server; null if the branch does not exist */
    private static @Nullable String serverHead(Repository serverRepository, String branch) throws IOException {
        ObjectId head = serverRepository.resolve(Constants.R_HEADS + branch);
        return head == null ? null : head.name();
    }

    /**
     * The lease that the processing of the sandbox commits of an exercise holds, on whichever node it runs: a change and a retry decide whether a commit
     * still needs processing and then process it while they hold it. Otherwise a retry could find a commit unprocessed and process it, too, while the call
     * that pushed it has not yet queued its builds, e.g. while it waits for the database. The lease only keeps such duplicates out; the checks of
     * {@link #unprocessedSandboxCommit} still decide what is processed.
     */
    private DistributedLock processingLease(ProgrammingExercise exercise) {
        return distributedDataProvider.getLock(PROCESSING_LEASE + exercise.getId());
    }

    /**
     * Pushes the commit if the branch still points to the commit the checkout started from.
     *
     * @return whether the commit is the head of the branch after the push; false if the server took the push but someone pushed on top of it before its
     *         answer was checked
     * @throws ConflictException if someone pushed to the branch meanwhile, which rejected the lease; the caller can reload and try again
     */
    private boolean pushWithLease(ProgrammingExercise exercise, Repository repository, String commitHash, String branch, String checkedOutHead)
            throws GitAPIException, IOException {
        try {
            gitService.pushCommitWithLease(repository, commitHash, branch, checkedOutHead);
            return true;
        }
        catch (GitAPIException e) {
            try (Repository serverRepository = bareGitRepositoryService.getBareRepository(configurationService.testRepositoryUri(exercise), branch, false)) {
                ObjectId head = serverRepository.resolve(Constants.R_HEADS + branch);
                if (head != null && contains(serverRepository, head, commitHash)) {
                    // The push reached the server and failed only afterwards, e.g. while reading its answer, so the change is saved, also if someone pushed
                    // on top of it before the answer was checked.
                    log.warn("The push of {} to the tests repository of exercise {} failed after the server took it", commitHash, exercise.getId(), e);
                    return head.name().equals(commitHash);
                }
                if (head != null && !head.name().equals(checkedOutHead)) {
                    log.info("The tests repository of exercise {} changed while a sandbox change was prepared, so it was not pushed", exercise.getId(), e);
                    throw new ConflictException("Someone changed the tests repository while this change was prepared, so it was not saved. Reload and try again.", ENTITY_NAME,
                            CONCURRENT_CHANGE_ERROR_KEY);
                }
            }
            throw e;
        }
    }

    /** Whether the history of a head of the server repository contains a commit, which only exists there if a push brought it. */
    private static boolean contains(Repository serverRepository, ObjectId head, String commitHash) throws IOException {
        ObjectId commit = ObjectId.fromString(commitHash);
        if (head.equals(commit)) {
            return true;
        }
        if (!serverRepository.getObjectDatabase().has(commit)) {
            return false;
        }
        try (RevWalk revWalk = new RevWalk(serverRepository)) {
            return revWalk.isMergedInto(revWalk.parseCommit(commit), revWalk.parseCommit(head));
        }
    }

    /**
     * Runs the processing that follows every push to a tests repository, like a push through git or the online editor: it creates an exercise version,
     * marks the existing results as outdated and triggers the template and solution builds, which now run with the changed sandbox. It needs the server-side
     * repository, because it derives the exercise and the repository type from its location.
     */
    private void processPushToTestRepository(ProgrammingExercise exercise, LocalVCRepositoryUri testRepositoryUri, String branch, String commitHash, User user) {
        localVCPushProcessingService.ifPresent(pushProcessingService -> {
            try (Repository serverRepository = bareGitRepositoryService.getBareRepository(testRepositoryUri, branch, false)) {
                pushProcessingService.processNewPushWithoutVersion(commitHash, serverRepository, user);
                if (distributedDataAccessService.isPresent() && !buildsAdmitted(exercise, commitHash)) {
                    // LocalCI skips a build whose commits are not available yet, e.g. the head of the solution repository, without an error. The builds
                    // were not started then, so the change must not count as processed; a retry starts them.
                    throw new IllegalStateException("LocalCI did not queue the build of the solution for the tests commit " + commitHash);
                }
                // Only now is the processing complete: the submission is saved, the results are marked as outdated and the builds are queued.
                completeProcessing(exercise, commitHash);
            }
            catch (RuntimeException e) {
                if (buildsAdmitted(exercise, commitHash)) {
                    // The processing failed after the build of the solution, which then builds the template, too, reached the build queue. Running it again
                    // would only queue the builds a second time, so the change counts as processed.
                    log.warn("The processing of the sandbox commit {} of the tests repository {} failed after it queued the builds", commitHash, testRepositoryUri, e);
                    completeProcessing(exercise, commitHash);
                    return;
                }
                // The change itself is pushed. Retrying the same action resumes the processing, see unprocessedSandboxCommit.
                log.error("Could not process the sandbox commit {} of the tests repository {}", commitHash, testRepositoryUri, e);
                throw new InternalServerErrorAlertException("The sandbox change was saved, but the builds could not be started. Please retry.", ENTITY_NAME,
                        "sandboxProcessingFailed");
            }
        });
    }

    /**
     * A sandbox commit is unprocessed if its processing did not complete and the builds of the head were not admitted. A processing counts as complete
     * once it returned, see {@link #PROCESSED_MAP}, which also covers Jenkins, whose builds leave no local trace until Jenkins reports back. The builds of
     * the head count as admitted once the build of the solution, which then builds the template, too, reached the build queue, see {@link #buildsAdmitted}.
     * A submission is no such evidence, because the processing saves it before it queues the builds and may fail in between. A sandbox commit that others
     * pushed on top of counts, too, also once its pending entry is gone, e.g. after all nodes restarted: if the processing of the newer push failed as well,
     * nothing built the change, and the processing of the head builds it. At worst a retry builds the head once more, e.g. with Jenkins after the record of
     * the completed processing expired. Only the latest sandbox commit counts: once its processing completed, it built every earlier one.
     *
     * @return the latest sandbox commit up to the head, if its processing has not completed
     */
    private Optional<String> unprocessedSandboxCommit(ProgrammingExercise exercise, Repository repository, String head) throws IOException {
        if (processingCompleted(exercise, head) || buildsAdmitted(exercise, head)) {
            return Optional.empty();
        }
        try (RevWalk revWalk = new RevWalk(repository)) {
            revWalk.markStart(revWalk.parseCommit(repository.resolve(head)));
            for (RevCommit commit : revWalk) {
                if (commit.getFooterLines(COMMIT_TRAILER_KEY).contains(COMMIT_TRAILER_VALUE)) {
                    if (processingCompleted(exercise, commit.name())) {
                        return Optional.empty();
                    }
                    return Optional.of(commit.name());
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Whether the build of the solution for a commit of the tests repository reached the build queue: the solution participation has a result for it, a
     * build job that a build agent took from the queue, or a job that is still queued or running. A saved build job alone is no such evidence, see
     * {@link #NOT_ADMITTED_STATUSES}. An exercise without a solution participation has nothing to build.
     */
    private boolean buildsAdmitted(ProgrammingExercise exercise, String commitHash) {
        return solutionParticipationRepository.findByProgrammingExerciseId(exercise.getId())
                .map(solution -> programmingSubmissionRepository.existsResultForParticipationAndCommitHash(solution.getId(), commitHash)
                        || buildJobRepository.existsByParticipationIdAndCommitHashAndBuildStatusNotIn(solution.getId(), commitHash, NOT_ADMITTED_STATUSES)
                        || isQueuedOrBuilding(solution.getId(), commitHash))
                .orElse(true);
    }

    /**
     * Whether LocalCI holds a build job of the participation for the commit in its queue or in processing; false without LocalCI. A build agent takes a job
     * from the queue before it adds it to the jobs in processing, so a job in that handoff is in neither; the jobs are therefore read a second time after
     * {@link #QUEUE_HANDOFF_GRACE} before the job counts as never queued. The queue is read before the jobs in processing, so a job that moves meanwhile is
     * found in one of them.
     */
    private boolean isQueuedOrBuilding(long participationId, String commitHash) {
        if (distributedDataAccessService.isEmpty()) {
            return false;
        }
        DistributedDataAccessService access = distributedDataAccessService.get();
        if (holdsJob(access, participationId, commitHash)) {
            return true;
        }
        try {
            Thread.sleep(queueHandoffGrace);
        }
        catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            // Without the wait, only a job read now counts: a job that was never queued must leave the change unprocessed, so that a retry starts its builds.
            // A job in the handoff may then be queued a second time by the retry, which only builds the commit twice.
        }
        return holdsJob(access, participationId, commitHash);
    }

    private static boolean holdsJob(DistributedDataAccessService access, long participationId, String commitHash) {
        return Stream.concat(access.getQueuedJobsForParticipation(participationId).stream(), access.getProcessingJobsForParticipation(participationId).stream())
                .anyMatch(job -> commitHash.equals(job.buildConfig().commitHashToBuild()));
    }

    /**
     * Lets a test wait less for a job in the handoff between the queue and the jobs in processing.
     *
     * @param grace how long to wait before the jobs are read a second time
     */
    void useQueueHandoffGrace(Duration grace) {
        this.queueHandoffGrace = grace;
    }

    /** Records that the processing of a commit completed, so a retry neither resumes nor repeats it. */
    private void completeProcessing(ProgrammingExercise exercise, String commitHash) {
        String key = pendingProcessingKey(exercise, commitHash);
        processedCommits().put(key, commitHash);
        pendingProcessing().remove(key);
    }

    private boolean processingCompleted(ProgrammingExercise exercise, String commitHash) {
        return processedCommits().get(pendingProcessingKey(exercise, commitHash)) != null;
    }

    /**
     * The key of a commit's pending entry. Keying by exercise and commit keeps the entries of different commits apart: the entry of a commit whose push was
     * rejected, e.g. because another instructor pushed first, can never replace the entry of the commit that was pushed.
     */
    private static String pendingProcessingKey(ProgrammingExercise exercise, String commitHash) {
        return exercise.getId() + ":" + commitHash;
    }

    /**
     * Records that a change was accepted without a commit, because it wrote only what the files held already, so that a retry of the same request, e.g. after
     * its answer was lost, is answered alike although nothing carries its fingerprint and the branch may have moved on.
     *
     * @param exercise    the exercise whose tests repository the change was meant for
     * @param fingerprint the fingerprint of the change
     * @param commit      the commit the change was checked against, which holds it
     */
    public void recordAcceptedWithoutCommit(ProgrammingExercise exercise, String fingerprint, String commit) {
        acceptedWithoutCommit().put(exercise.getId() + ":" + fingerprint, commit);
    }

    /**
     * @param exercise    the exercise whose tests repository the change was meant for
     * @param fingerprint the fingerprint of a change
     * @return the commit an earlier request of the change was accepted at without a commit, see {@link #recordAcceptedWithoutCommit}; empty if there was none
     */
    public Optional<String> acceptedWithoutCommit(ProgrammingExercise exercise, String fingerprint) {
        return Optional.ofNullable(acceptedWithoutCommit().get(exercise.getId() + ":" + fingerprint));
    }

    /**
     * The map is requested on each use rather than in the constructor, so creating the service never contacts the distributed data provider. Every provider
     * returns a cheap view of the named map, so there is nothing worth keeping in a field.
     */
    private DistributedMap<String, String> acceptedWithoutCommit() {
        return distributedDataProvider.getExpiringMap(ACCEPTED_WITHOUT_COMMIT_MAP, PENDING_PROCESSING_TIME_TO_LIVE);
    }

    private DistributedMap<String, String> pendingProcessing() {
        return distributedDataProvider.getExpiringMap(PENDING_PROCESSING_MAP, PENDING_PROCESSING_TIME_TO_LIVE);
    }

    private DistributedMap<String, String> processedCommits() {
        return distributedDataProvider.getExpiringMap(PROCESSED_MAP, PENDING_PROCESSING_TIME_TO_LIVE);
    }

    /**
     * The sandbox reads and rewrites files of the checkout, and both follow symbolic links. A link committed to the tests repository could
     * therefore make a change read or modify a file outside the checkout with the server's permissions, so a repository with links is not changed at all.
     * A checkout without symbolic links writes a committed link as a plain file that holds its target, and rewriting that file would change where the link
     * points, so the links are also read from the index.
     */
    private static void rejectSymbolicLinks(ProgrammingExercise exercise, Repository repository) throws IOException {
        Set<String> linkSet = new TreeSet<>(TestRepositoryCheckout.findSymbolicLinks(repository.getLocalPath()));
        DirCache index = repository.readDirCache();
        for (int i = 0; i < index.getEntryCount(); i++) {
            DirCacheEntry entry = index.getEntry(i);
            if (FileMode.SYMLINK.equals(entry.getRawMode())) {
                linkSet.add(entry.getPathString());
            }
        }
        List<String> links = List.copyOf(linkSet);
        if (!links.isEmpty()) {
            log.warn("Refusing to change the tests repository of exercise {}, because it contains symbolic links: {}", exercise.getId(), links);
            throw new BadRequestAlertException("The tests repository contains symbolic links, which the sandbox does not follow: " + String.join(", ", links), ENTITY_NAME,
                    "sandboxSymbolicLinks");
        }
    }

    /**
     * Rejects a change whose policy files would not be part of the commit. Staging skips a file that Git ignores, for example through a {@code .gitignore}
     * entry for {@code SecurityPolicy.yaml}: the checkout would then contain the policy and look configured, while the pushed tests reference a missing one.
     *
     * @throws BadRequestAlertException if a policy file the tests reference exists in the checkout but is not staged
     */
    private static void requireStagedPolicyFiles(Repository repository) throws IOException {
        Path root = repository.getLocalPath();
        DirCache index = repository.readDirCache();
        for (PolicyFile policyFile : TestRepositoryCheckout.evaluate(root).policyFiles()) {
            Optional<String> path = TestRepositoryFiles.validatePolicyPath(policyFile.policyPath());
            if (path.isPresent() && Files.exists(root.resolve(path.get()), LinkOption.NOFOLLOW_LINKS) && index.findEntry(path.get()) < 0) {
                throw new BadRequestAlertException("The policy file " + path.get() + " is ignored by Git, for example by an entry in .gitignore, so it would not be"
                        + " committed. Remove the entry and try again.", ENTITY_NAME, "sandboxPolicyFileIgnored");
            }
        }
    }
}
