package de.tum.cit.aet.artemis.sandbox.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopState;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopStep;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An automatic application of policy suggestions: it suggests the policies, saves the change without a review, waits for the builds the save started and
 * repeats that until the builds show no blocked access, the suggestion changes nothing or the round limit is reached.
 *
 * @param state         how far it is
 * @param step          what the current round does; only while it runs
 * @param round         the number of the current round, or of the last one once it ended; a round after the last allowed save only checks the saved policies
 * @param maxRounds     how many changes it saves at most
 * @param startedAt     when it was started
 * @param updatedAt     when it stored its state last, which tells a run that stopped reporting
 * @param startedBy     the login of the instructor who started it, who authors its commits
 * @param stopRequested whether the instructor asked it to stop; it stops before its next step
 * @param outcome       why it ended; only once it ended
 * @param failure       why the suggestion of the last round failed; only for {@link PolicySuggestionLoopOutcome#SUGGESTION_FAILED}
 * @param rounds        the rounds so far, the current one last
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxPolicySuggestionLoopDTO(PolicySuggestionLoopState state, @Nullable PolicySuggestionLoopStep step, int round, int maxRounds, ZonedDateTime startedAt,
        ZonedDateTime updatedAt, String startedBy, boolean stopRequested, @Nullable PolicySuggestionLoopOutcome outcome, @Nullable PolicySuggestionFailure failure,
        List<RoundDTO> rounds) {

    /**
     * Replaces an omitted list, because it is empty, by an empty list.
     */
    public SandboxPolicySuggestionLoopDTO {
        rounds = Objects.requireNonNullElse(rounds, List.of());
    }

    /**
     * One round: a suggestion and, if it changes the policies, the saved change and the builds it started.
     *
     * @param round            the number of the round, from 1
     * @param baseCommitHash   the commit of the tests repository the suggestion was made for; absent while the suggestion runs
     * @param blockedAccesses  how many accesses Ares blocked in the latest solution build that the suggestion read; absent if that build ran no tests of the
     *                             commit, e.g. because it failed to compile or there was none, so that nothing was counted
     * @param testsWithAccess  how many tests the suggestion allows an access
     * @param changedPolicies  how many policy files the change writes; 0 if the suggestion changes nothing
     * @param savedCommitHash  the commit that holds the saved change; absent until it is saved
     * @param buildsFinishedAt when the template and solution builds of the saved commit had finished; absent until then
     * @param saveUnconfirmed  whether the change may be in the tests repository although no commit of it could be named, because the save could not be
     *                             confirmed and the tests repository could not be read
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxSuggestionLoopRoundDTO")
    public record RoundDTO(int round, @Nullable String baseCommitHash, @Nullable Integer blockedAccesses, int testsWithAccess, int changedPolicies,
            @Nullable String savedCommitHash, @Nullable ZonedDateTime buildsFinishedAt, boolean saveUnconfirmed) {

        /**
         * A round whose change, if it has one, was saved or not saved for certain.
         */
        public RoundDTO(int round, @Nullable String baseCommitHash, @Nullable Integer blockedAccesses, int testsWithAccess, int changedPolicies, @Nullable String savedCommitHash,
                @Nullable ZonedDateTime buildsFinishedAt) {
            this(round, baseCommitHash, blockedAccesses, testsWithAccess, changedPolicies, savedCommitHash, buildsFinishedAt, false);
        }
    }
}
