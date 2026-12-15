package de.tum.cit.aet.jplag;

import java.io.IOException;
import java.nio.file.Path;

/** Runs one JPlag analysis and returns when its result is in place. */
public interface JplagClient {

    /**
     * Analyse a directory of submissions and write a single JSON result or native report ZIP.
     *
     * @param options    the language, similarity threshold, optional base code directory and the kind of result
     * @param sources    a directory with one child directory or file per submission
     * @param resultFile replaced atomically on success. An existing file is preserved on any failure.
     * @throws AnalysisRejectedException if the analysis cannot succeed for this input
     * @throws IOException               if the analysis could not be completed before the deadline
     */
    void submit(JobOptions options, Path sources, Path resultFile) throws IOException;
}
