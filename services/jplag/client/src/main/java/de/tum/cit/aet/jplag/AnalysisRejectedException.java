package de.tum.cit.aet.jplag;

import java.io.IOException;

/** A permanent problem with the inputs or options of one JPlag job. */
public class AnalysisRejectedException extends IOException {

    public AnalysisRejectedException(String message) {
        super(message);
    }

    public AnalysisRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
