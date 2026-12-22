package de.tum.cit.aet.jplag;

import java.io.IOException;

/** No JPlag engine can take the job: no worker is connected, or the engine is not installed on this host. */
public final class WorkerUnavailableException extends IOException {

    public WorkerUnavailableException(String message) {
        super(message);
    }
}
