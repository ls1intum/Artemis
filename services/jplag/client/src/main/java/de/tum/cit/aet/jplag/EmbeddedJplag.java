package de.tum.cit.aet.jplag;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Runs the engine as a child JVM of a single-process installation. The engine is installed next to the server and is absent from the server's classpath.
 */
public final class EmbeddedJplag implements JplagClient, AutoCloseable {

    private final Path engineDirectory;

    private final Duration timeout;

    private final EngineProcess engine;

    // One analysis at a time, like one worker. Further requests wait for their turn within their own deadline.
    private final Semaphore turn = new Semaphore(1, true);

    /**
     * @param engineDirectory the unpacked engine distribution, whose {@code lib} directory holds the JAR files
     * @param maxHeap         the heap limit of the engine JVM in {@code -Xmx} notation, for example {@code 2g}
     * @param timeout         the time a request may take, including the wait for its turn
     */
    public EmbeddedJplag(Path engineDirectory, String maxHeap, Duration timeout) {
        this.engineDirectory = engineDirectory.toAbsolutePath().normalize();
        this.timeout = timeout;
        this.engine = new EngineProcess(this.engineDirectory.resolve("lib") + File.separator + "*", List.of("-Xmx" + maxHeap));
    }

    @Override
    public Optional<String> problem() {
        if (Files.isDirectory(engineDirectory.resolve("lib"))) {
            return Optional.empty();
        }
        return Optional.of("The JPlag engine is not installed in " + engineDirectory + ". In a development checkout, build it with './gradlew -p services/jplag :worker:installDist'. "
                + "On a server installation, unpack artemis-jplag.zip of the same release there.");
    }

    @Override
    public void requireCapacity() throws WorkerUnavailableException {
        Optional<String> problem = problem();
        if (problem.isPresent()) {
            throw new WorkerUnavailableException(problem.get());
        }
    }

    @Override
    public void submit(JobOptions options, Path sources, Path resultFile) throws IOException {
        requireCapacity();
        long deadline = System.nanoTime() + timeout.toNanos();
        Path staging = null;
        try {
            if (!turn.tryAcquire(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new SourceArchive.DeadlineExceededException("Timed out waiting for JPlag");
            }
            try {
                // Stage on the target filesystem so a failed analysis preserves any existing report.
                staging = Files.createTempDirectory(resultFile.toAbsolutePath().getParent(), ".jplag-result-");
                Path staged = staging.resolve("result");
                engine.execute(options, sources, staged, Duration.ofNanos(Math.max(1, deadline - System.nanoTime())));
                Files.move(staged, resultFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            finally {
                turn.release();
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            var interrupted = new InterruptedIOException("Interrupted during JPlag job");
            interrupted.initCause(e);
            throw interrupted;
        }
        finally {
            if (staging != null) {
                SourceArchive.deleteTemporaryDirectory(staging);
            }
        }
    }

    @Override
    public void close() {
        engine.close();
    }
}
