package de.tum.cit.aet.artemis.sandbox.service;

/**
 * Stops an automatic application that has lost the slot of its exercise.
 */
final class LoopSupersededException extends Exception {

    LoopSupersededException() {
        super("The automatic application no longer has the slot of its exercise", null, false, false);
    }
}
