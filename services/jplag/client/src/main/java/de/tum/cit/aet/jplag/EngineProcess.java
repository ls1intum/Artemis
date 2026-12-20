package de.tum.cit.aet.jplag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Runs one parser JVM at a time. Closing it also reaps an in-flight parser. */
public final class EngineProcess implements AutoCloseable {

    /** The entry point of the engine distribution. It is absent from the classpath of a core node. */
    public static final String MAIN_CLASS = "de.tum.cit.aet.jplag.worker.WorkerAnalysis";

    /** The parent reads a rejection reason only on this exit code. Other failures can be retried. */
    public static final int INPUT_REJECTED = 2;

    /** Written to the engine's working directory together with {@link #INPUT_REJECTED}. */
    public static final String REJECTION_FILE = "rejection.txt";

    private static final System.Logger LOG = System.getLogger(EngineProcess.class.getName());

    private final String classPath;

    private final List<String> memoryOptions;

    private Process active;

    private boolean closed;

    /**
     * @param classPath     an absolute class path, because the engine runs in its own working directory
     * @param memoryOptions JVM heap options of the engine, for example {@code -Xmx2g}
     */
    public EngineProcess(String classPath, List<String> memoryOptions) {
        this.classPath = classPath;
        this.memoryOptions = List.copyOf(memoryOptions);
    }

    /** Write a single JSON result or native report ZIP to {@code output} before the time runs out. */
    public void execute(JobOptions options, Path sources, Path output, Duration remaining) throws IOException, InterruptedException {
        long start = System.nanoTime();
        Path directory = Files.createTempDirectory(output.toAbsolutePath().getParent(), "engine-");
        try {
            List<String> command = new ArrayList<>();
            command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
            command.addAll(memoryOptions);
            command.addAll(List.of("-Dorg.slf4j.simpleLogger.defaultLogLevel=warn", "-Djava.io.tmpdir=" + directory, "-cp", classPath, MAIN_CLASS, options.language(),
                    Double.toString(options.similarityThreshold()), Boolean.toString(options.report()), sources.toAbsolutePath().toString(), output.toAbsolutePath().toString()));
            if (options.baseCodeDirectory() != null) {
                command.add(options.baseCodeDirectory());
            }
            ProcessBuilder builder = new ProcessBuilder(command);
            // The parser needs no deployment configuration or credentials.
            builder.environment().clear();
            builder.directory(directory.toFile()).redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT);
            Process child = start(builder);
            try {
                if (!child.waitFor(remaining.minusNanos(System.nanoTime() - start))) {
                    throw new SourceArchive.DeadlineExceededException("JPlag analysis exceeded its time limit");
                }
                if (child.exitValue() == INPUT_REJECTED) {
                    throw new AnalysisRejectedException(Files.readString(directory.resolve(REJECTION_FILE)));
                }
                if (child.exitValue() != 0) {
                    throw new IOException("JPlag analysis process exited with status " + child.exitValue());
                }
            }
            finally {
                finish(child);
            }
        }
        finally {
            try {
                SourceArchive.deleteTree(directory);
            }
            catch (IOException e) {
                LOG.log(System.Logger.Level.WARNING, "Could not delete JPlag engine directory " + directory, e);
            }
        }
    }

    private synchronized Process start(ProcessBuilder command) throws IOException {
        if (closed) {
            throw new IOException("The JPlag engine is shutting down");
        }
        active = command.start();
        return active;
    }

    private synchronized void finish(Process child) {
        if (child.isAlive()) {
            child.destroyForcibly().onExit().join();
        }
        if (active == child) {
            active = null;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (active != null) {
            finish(active);
        }
    }
}
