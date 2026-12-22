package de.tum.cit.aet.jplag;

import java.io.IOException;

/** Workers are connected, but other analyses occupy every slot of the shared queue. The caller can try again after one of them finishes. */
public final class QueueFullException extends IOException {

    public QueueFullException(String message) {
        super(message);
    }
}
