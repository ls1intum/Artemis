package de.tum.cit.aet.jplag.worker;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import de.tum.cit.aet.jplag.AnalysisRejectedException;
import de.tum.cit.aet.jplag.JobOptions;
import tools.jackson.databind.json.JsonMapper;

/** Runs one parser JVM at a time. Closing the worker also reaps an in-flight parser. */
final class IsolatedAnalysis implements AutoCloseable {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final String classPath;
    private Process active;
    private boolean closed;

    IsolatedAnalysis(String classPath) {
        // The child has a different working directory. Resolve paths relative to the launcher's working directory now.
        this.classPath = Arrays.stream(classPath.split(Pattern.quote(File.pathSeparator))).map(Path::of).map(Path::toAbsolutePath).map(Path::toString)
                .collect(Collectors.joining(File.pathSeparator));
    }

    void execute(JobOptions options, Path sources, Path output, Duration remaining) throws IOException, InterruptedException {
        long start = System.nanoTime();
        Path directory = Files.createTempDirectory(output.toAbsolutePath().getParent(), "engine-");
        Path optionsFile = directory.resolve("options.json");
        mapper.writeValue(optionsFile.toFile(), options);
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        // Leave room for the broker process and both JVMs' non-heap memory under the container memory limit.
        ProcessBuilder command = new ProcessBuilder(java.toString(), "-Xms32m", "-XX:MaxRAMPercentage=55", "-Dorg.slf4j.simpleLogger.defaultLogLevel=warn",
                "-Djava.io.tmpdir=" + directory, "-cp", classPath, WorkerAnalysis.class.getName(), optionsFile.toString(), sources.toAbsolutePath().toString(), output.toAbsolutePath().toString());
        // The parser needs no deployment configuration or broker credentials.
        command.environment().clear();
        command.directory(directory.toFile()).redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT);
        Process child = start(command);
        try {
            if (!child.waitFor(remaining.minusNanos(System.nanoTime() - start))) {
                throw new AnalysisRejectedException("JPlag analysis exceeded its time limit");
            }
            if (child.exitValue() == WorkerAnalysis.INPUT_REJECTED) {
                throw new AnalysisRejectedException(Files.readString(directory.resolve(WorkerAnalysis.REJECTION_FILE)));
            }
            if (child.exitValue() != 0) {
                throw new IOException("JPlag analysis process exited with status " + child.exitValue());
            }
        }
        finally {
            finish(child);
        }
    }

    private synchronized Process start(ProcessBuilder command) throws IOException {
        if (closed) {
            throw new IOException("The JPlag worker is shutting down");
        }
        active = command.start();
        return active;
    }

    private synchronized void finish(Process child) {
        if (child.isAlive()) {
            child.destroyForcibly().onExit().join();
        }
        active = null;
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (active != null) {
            finish(active);
        }
    }
}
