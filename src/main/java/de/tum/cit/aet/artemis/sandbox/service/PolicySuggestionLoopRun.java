package de.tum.cit.aet.artemis.sandbox.service;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopState;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopStep;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionLoopDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionLoopDTO.RoundDTO;

/** What one application knows about itself while it runs. */
final class PolicySuggestionLoopRun {

    final String key;

    final ProgrammingExercise exercise;

    final long courseId;

    final User user;

    final int maxRounds;

    final ZonedDateTime startedAt;

    final List<RoundDTO> finished = new ArrayList<>();

    /** The commit the last saved change created, which the next round has to be made for; null before the first save. */
    @Nullable
    String savedCommit;

    /** Whether the last save resumed the processing of a change it had pushed before, which then ran at the head commit the repository had by then. */
    boolean resumedSave;

    /** The commit the last save confirmed, also if the release of the exercise failed afterwards; null until it confirmed one. */
    @Nullable
    String confirmedCommit;

    /** The change the last save sent, by whose fingerprint its commit is found if the save could not confirm it; null before the first save. */
    @Nullable
    SandboxPolicyChangeDTO savedChange;

    /** The round that is under way; null between two rounds. */
    @Nullable
    RoundDTO current;

    int round = 1;

    PolicySuggestionLoopStep step = PolicySuggestionLoopStep.SUGGESTING;

    /** The state this application stored last. As long as it is the stored state of the exercise, the application has the slot of the exercise. */
    String stored = "";

    /** When this application stored its state last. */
    ZonedDateTime reportedAt;

    /**
     * Whether the reports during a step found that the instructor asked the application to stop, so that its stored state, which they keep renewing,
     * carries that request; see the reports of a step of SandboxPolicySuggestionLoopService.
     */
    boolean stopRequested;

    PolicySuggestionLoopRun(String key, ProgrammingExercise exercise, long courseId, User user, int maxRounds, ZonedDateTime startedAt) {
        this.key = key;
        this.exercise = exercise;
        this.courseId = courseId;
        this.user = user;
        this.maxRounds = maxRounds;
        this.startedAt = startedAt;
        this.reportedAt = startedAt;
    }

    SandboxPolicySuggestionLoopDTO state(PolicySuggestionLoopState state, @Nullable PolicySuggestionLoopStep step, @Nullable PolicySuggestionLoopOutcome outcome,
            @Nullable PolicySuggestionFailure failure, ZonedDateTime updatedAt) {
        List<RoundDTO> rounds = new ArrayList<>(finished);
        if (current != null) {
            rounds.add(current);
        }
        return new SandboxPolicySuggestionLoopDTO(state, step, round, maxRounds, startedAt, updatedAt, user.getLogin(), false, outcome, failure, List.copyOf(rounds));
    }
}
