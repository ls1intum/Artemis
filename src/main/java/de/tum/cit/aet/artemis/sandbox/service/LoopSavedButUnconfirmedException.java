package de.tum.cit.aet.artemis.sandbox.service;

/**
 * Ends an automatic save whose change is pushed, but that could not be completed in {@link SandboxPolicySuggestionLoopService#SAVE_ATTEMPTS} attempts.
 */
final class LoopSavedButUnconfirmedException extends Exception {

    LoopSavedButUnconfirmedException(Exception cause) {
        super("The change was pushed, but its save could not be completed", cause);
    }
}
