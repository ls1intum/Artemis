package de.tum.cit.aet.artemis.sandbox.service;

/**
 * Stops an automatic application whose instructor asked it to stop. It is a checked exception, so that no handler of a failure takes it for one.
 */
final class LoopStopRequestedException extends Exception {

    LoopStopRequestedException() {
        super("The instructor asked the automatic application to stop", null, false, false);
    }
}
