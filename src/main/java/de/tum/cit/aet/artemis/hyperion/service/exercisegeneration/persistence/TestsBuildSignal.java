package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence;

import java.time.Duration;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationLiveSaveService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.service.ProgrammingSubmissionService;

/** Identifies the new solution result that synchronizes generated tests after a push or a revert. */
record TestsBuildSignal(long solutionParticipationId, @Nullable String testsCommitHash, @Nullable Long baselineLatestResultId, @Nullable String solutionCommitHash,
        @Nullable Long pushId) {

    private static final Logger log = LoggerFactory.getLogger(TestsBuildSignal.class);

    TestsBuildSignal(long solutionParticipationId, @Nullable String testsCommitHash, @Nullable Long baselineLatestResultId) {
        this(solutionParticipationId, testsCommitHash, baselineLatestResultId, null, null);
    }

    TestsBuildSignal withPush(String testsCommitHash, @Nullable Long pushId) {
        return new TestsBuildSignal(solutionParticipationId, testsCommitHash, baselineLatestResultId, solutionCommitHash, pushId);
    }

    TestsBuildSignal withSolutionCommit(String solutionCommitHash) {
        return new TestsBuildSignal(solutionParticipationId, testsCommitHash, baselineLatestResultId, solutionCommitHash, pushId);
    }

    @Nullable
    TestPushBuildContext contextFor(@Nullable ProgrammingSubmission submission) {
        return pushId == null || submission == null ? null : new TestPushBuildContext(pushId, submission.getId());
    }

    // The original save needs a confirmed result. A revert still restores the baseline when synchronization fails.
    void awaitSynchronization(long exerciseId, GenerationLiveSaveService liveSaves, ProgrammingSubmissionService submissions, Duration timeout, Duration poll,
            boolean failOnError) {
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            while (System.nanoTime() < deadline) {
                if (liveSaves.testCaseSynchronizationCompleted(exerciseId, solutionCommitHash, testsCommitHash)
                        && submissions.existsNewerSuccessfulTestResultForParticipationAndCommitHash(solutionParticipationId, testsCommitHash, baselineLatestResultId)) {
                    return;
                }
                Thread.sleep(poll.toMillis());
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (failOnError) {
                throw new IllegalStateException("Interrupted while waiting for generated exercise test-case synchronization", e);
            }
            return;
        }
        catch (RuntimeException e) {
            if (failOnError) {
                throw e;
            }
            log.warn("Could not await test-case synchronization for generated exercise {}: {}", exerciseId, e.getMessage());
            return;
        }
        if (failOnError) {
            throw new IllegalStateException("Timed out waiting for the tests-build result of generated exercise " + exerciseId);
        }
        log.warn("Timed out waiting for the tests-build result of reverted exercise {}", exerciseId);
    }
}
