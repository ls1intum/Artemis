package de.tum.cit.aet.artemis.sandbox.service;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionLoopState;

/** How an automatic application of policy suggestions ended, see {@link SandboxPolicySuggestionLoopService}. */
record PolicySuggestionLoopEnding(PolicySuggestionLoopState state, PolicySuggestionLoopOutcome outcome, @Nullable PolicySuggestionFailure failure) {
}
