package de.tum.cit.aet.jplag;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalInt;

/** Runs one JPlag analysis and returns when its result is in place. */
public interface JplagClient {

    /**
     * Analyse a directory of submissions and write a single JSON result or native report ZIP.
     *
     * @param options    the language, similarity threshold, optional base code directory and the kind of result
     * @param sources    a directory with one child directory or file per submission
     * @param resultFile replaced atomically on success. An existing file is preserved on any failure.
     * @throws AnalysisRejectedException  if the analysis cannot succeed for this input
     * @throws WorkerUnavailableException if no engine is available to run an analysis
     * @throws QueueFullException         if other analyses occupy every slot
     * @throws IOException                if the analysis could not be completed before the deadline
     */
    void submit(JobOptions options, Path sources, Path resultFile) throws IOException;

    /**
     * Fails when an analysis submitted now would be refused, so that the caller can find out before it prepares the sources. A later {@link #submit} can still be
     * refused, because this reserves nothing.
     *
     * @throws WorkerUnavailableException if no engine is available to run an analysis
     * @throws QueueFullException         if other analyses occupy every slot
     * @throws IOException                if the availability could not be determined
     */
    default void requireCapacity() throws IOException {
    }

    /**
     * The workers that are alive and would take a job now.
     *
     * @return the number of live workers, or empty when this client runs the analysis itself and has no workers
     */
    default OptionalInt liveWorkers() {
        return OptionalInt.empty();
    }

    /**
     * What keeps every analysis from succeeding right now, for example an engine that is not installed.
     *
     * @return an explanation that says how to fix it, or empty when nothing is known to be wrong
     */
    default Optional<String> problem() {
        return Optional.empty();
    }
}
