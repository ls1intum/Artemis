package de.tum.cit.aet.artemis.sandbox.service;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopState;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO;

/** What a round of an automatic application of policy suggestions decides from its suggestion, see {@link SandboxPolicySuggestionLoopService}. */
final class PolicySuggestionLoopRounds {

    private PolicySuggestionLoopRounds() {
    }

    /**
     * @param blocked how many accesses the solution build of the suggestion blocked; null if it ran no tests of the commit
     * @return how the application ends instead of saving the change of the suggestion; empty if it saves it
     */
    static Optional<PolicySuggestionLoopEnding> endingBeforeSave(PolicySuggestionLoopRun run, SandboxPolicySuggestionDTO suggestion, @Nullable Integer blocked) {
        // A round after a save reads the builds of the saved commit; a suggestion of another commit, pushed meanwhile, says nothing about them.
        boolean madeForTheSavedCommit = run.savedCommit == null || run.savedCommit.equals(suggestion.baseCommitHash());
        if (suggestion.outdated() || !madeForTheSavedCommit) {
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REPOSITORY_CHANGED, null));
        }
        // The solution builds without a blocked access, so nothing is saved, whatever the suggestion would change.
        if (blocked != null && blocked == 0) {
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.FINISHED, PolicySuggestionLoopOutcome.NO_BLOCKED_ACCESS, null));
        }
        if (suggestion.change() == null) {
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.FINISHED, PolicySuggestionLoopOutcome.NOTHING_TO_ALLOW, null));
        }
        // A warning names an access that is rarely meant, so only the instructor decides whether it is saved; the suggestion stays for the review.
        if (!suggestion.warnings().isEmpty()) {
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.REVIEW_NEEDED, null));
        }
        if (run.round > run.maxRounds) {
            return Optional.of(new PolicySuggestionLoopEnding(PolicySuggestionLoopState.STOPPED, PolicySuggestionLoopOutcome.ROUND_LIMIT, null));
        }
        return Optional.empty();
    }

    /**
     * Whether the latest solution build that the suggestion read ran the tests of the commit the suggestion is made for, so that its blocked accesses say
     * something about the policies of that commit. A build that only compiled, without a test result, does not count, and neither does one of another
     * commit, e.g. a clean build of an older commit while the head has not been built yet; the suggestion may still read it to learn from it.
     */
    static boolean solutionRanTests(SandboxPolicySuggestionDTO suggestion) {
        return suggestion.builds().stream().anyMatch(build -> build.build() == PolicySuggestionBuild.SOLUTION && build.available() && !build.buildFailed() && build.testCases() > 0
                && build.commitHash() != null && build.commitHash().equals(suggestion.baseCommitHash()));
    }

    static int blockedInSolution(SandboxPolicySuggestionDTO suggestion) {
        return suggestion.builds().stream().filter(build -> build.build() == PolicySuggestionBuild.SOLUTION).mapToInt(SandboxPolicySuggestionDTO.BuildDTO::blockedAccesses)
                .findFirst().orElse(0);
    }
}
