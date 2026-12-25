package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevWalk;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPush;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.Dispatch;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO.EntryDTO;
import de.tum.cit.aet.artemis.programming.repository.TestRepositoryPushBuildRepository;
import de.tum.cit.aet.artemis.programming.repository.TestRepositoryPushRepository;

/** Observes the existing push and build lifecycle. Missing history must never prevent grading. */
@Service
@Lazy
@Profile(PROFILE_CORE)
public class TestRepositoryPushService {

    private static final Logger log = LoggerFactory.getLogger(TestRepositoryPushService.class);

    private final TestRepositoryPushRepository pushes;

    private final TestRepositoryPushBuildRepository builds;

    private final BareGitRepositoryService repositories;

    @Value("${artemis.audit-events.retention-period:365}")
    private int vcsAccessLogRetentionPeriod;

    public TestRepositoryPushService(TestRepositoryPushRepository pushes, TestRepositoryPushBuildRepository builds, BareGitRepositoryService repositories) {
        this.repositories = repositories;
        this.pushes = pushes;
        this.builds = builds;
    }

    /**
     * A working copy can create a commit even if the remote rejected the push. Check the accepted branch,
     * including the case where a later push advanced it before this callback ran.
     *
     * @param exercise owner of the tests repository
     * @param user     author of the update
     * @param origin   source of the working copy
     * @param branch   branch the author pushed to
     * @param hash     commit created locally
     * @return the push id if the remote accepted the commit and the record was saved, otherwise null
     */
    @Nullable
    public Long recordWorkingCopyPush(ProgrammingExercise exercise, User user, TestRepositoryPush.Origin origin, String branch, String hash) {
        try (var remote = repositories.getBareRepository(exercise.getRepositoryURI(RepositoryType.TESTS), branch, false)) {
            var head = remote.resolve(Constants.R_HEADS + branch);
            var commit = ObjectId.fromString(hash);
            if (head == null || !remote.getObjectDatabase().has(commit)) {
                return null;
            }
            if (!head.equals(commit)) {
                try (var walk = new RevWalk(remote)) {
                    if (!walk.isMergedInto(walk.parseCommit(commit), walk.parseCommit(head))) {
                        return null;
                    }
                }
            }
            return recordPush(new TestRepositoryPush(exercise, user, origin, branch, null, hash));
        }
        catch (IOException | RuntimeException ex) {
            log.warn("Could not verify a tests repository update for exercise {}", exercise.getId(), ex);
            return null;
        }
    }

    /**
     * Record one accepted update before trying to start its solution build.
     *
     * @param push accepted tests repository update
     * @return the saved or resumed push id, or null if recording failed
     */
    @Nullable
    public Long recordPush(TestRepositoryPush push) {
        try {
            // The sandbox serializes processing per exercise and may resume the same generated commit after a failed dispatch.
            // Git resets, in contrast, are separate accepted pushes even if their target revision repeats.
            if (push.getOrigin() == TestRepositoryPush.Origin.SANDBOX) {
                Long previous = findSandboxPush(push.getExercise().getId(), push.getNewSha());
                if (previous != null) {
                    return previous;
                }
            }
            return pushes.save(push).getId();
        }
        catch (RuntimeException ex) {
            log.warn("Could not record an accepted tests repository push", ex);
            return null;
        }
    }

    /**
     * Look up a previously recorded sandbox update without inferring the origin from a Git commit message.
     *
     * @param exerciseId exercise owning the tests repository
     * @param hash       original sandbox commit
     * @return the existing push id, or null if no sandbox update was recorded
     */
    @Nullable
    public Long findSandboxPush(long exerciseId, String hash) {
        return pushes.findSandboxPush(exerciseId, hash).orElse(null);
    }

    /**
     * Record the request even if LocalCI cannot resolve all commits.
     *
     * @param context                  initiating push and submission
     * @param target                   repository being built
     * @param attempt                  retry number, starting at zero
     * @param requestedTestsCommitHash tests revision selected for the build, if known
     * @return the new request id, or null if recording failed
     */
    @Nullable
    public Long request(TestPushBuildContext context, RepositoryType target, int attempt, @Nullable String requestedTestsCommitHash) {
        try {
            return builds.save(new TestRepositoryPushBuild(pushes.getReferenceById(context.pushId()), target, context.submissionId(), attempt, requestedTestsCommitHash)).getId();
        }
        catch (RuntimeException ex) {
            log.warn("Could not record the {} request for tests push {}", target, context.pushId(), ex);
            return null;
        }
    }

    /**
     * Attach the saved job before it becomes visible to the agent.
     *
     * @param requestId build request for this container
     * @param job       persisted LocalCI job
     */
    public void link(long requestId, BuildJob job) {
        try {
            builds.attachJob(requestId, job);
        }
        catch (RuntimeException ex) {
            log.warn("Could not link build job {} to tests build request {}", job.getBuildJobId(), requestId, ex);
        }
    }

    /**
     * Update only the history row. An agent may already have finalized the associated job.
     *
     * @param requestId build request for this container
     * @param dispatch  outcome of submitting the job
     */
    public void dispatched(long requestId, Dispatch dispatch) {
        try {
            builds.setDispatch(requestId, dispatch);
        }
        catch (RuntimeException ex) {
            log.warn("Could not record {} for tests build request {}", dispatch, requestId, ex);
        }
    }

    /**
     * Keep the verified checkout on this job's history entry, independent of the lifetime of the job and its result.
     *
     * @param job      persisted job that produced the report
     * @param revision verified tests revision for this job
     */
    public void recordCheckout(BuildJob job, String revision) {
        try {
            builds.recordCheckout(job, revision);
        }
        catch (RuntimeException ex) {
            log.warn("Could not record the tests checkout of build job {}", job.getBuildJobId(), ex);
        }
    }

    /**
     * Resolve a retry or a template follow-up by its source job. The same SHA can have many independent builds.
     *
     * @param exerciseId exercise owning the build
     * @param jobId      identifier of the source job
     * @return the initiating push and submission, or null for an untracked job
     */
    @Nullable
    public TestPushBuildContext context(long exerciseId, String jobId) {
        try {
            return builds.findContext(exerciseId, jobId).orElse(null);
        }
        catch (RuntimeException ex) {
            log.warn("Could not resolve the tests push of build job {}", jobId, ex);
            return null;
        }
    }

    /**
     * Read one page and all of its builds in two queries regardless of the number of pushes.
     *
     * @param exerciseId exercise whose history to read
     * @param beforeId   last push on the previous page, or null for the first page
     * @param size       maximum number of pushes
     * @return changes in reverse chronological order and a cursor when more exist
     */
    public TestRepositoryPushPageDTO history(long exerciseId, @Nullable Long beforeId, int size) {
        // Enforce the staff log retention period even if the scheduled cleanup has not run yet.
        var actorCutoff = ZonedDateTime.now().minusDays(vcsAccessLogRetentionPeriod);
        var entries = pushes.findHistory(exerciseId, beforeId, actorCutoff, PageRequest.ofSize(size + 1));
        Long next = null;
        if (entries.size() > size) {
            entries = entries.subList(0, size);
            next = entries.getLast().id();
        }
        if (!entries.isEmpty()) {
            var byId = entries.stream().collect(Collectors.toMap(EntryDTO::id, Function.identity()));
            builds.findBuilds(exerciseId, entries.stream().map(EntryDTO::id).toList()).forEach(build -> byId.get(build.pushId()).builds().add(build));
        }
        return new TestRepositoryPushPageDTO(entries, next);
    }
}
