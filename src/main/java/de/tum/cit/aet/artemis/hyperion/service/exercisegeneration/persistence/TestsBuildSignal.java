package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;

/** Identifies the new solution result that synchronizes generated tests after a push or a revert. */
record TestsBuildSignal(long solutionParticipationId, @Nullable String testsCommitHash, @Nullable Long baselineLatestResultId, @Nullable String solutionCommitHash,
        @Nullable Long pushId) {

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
}
