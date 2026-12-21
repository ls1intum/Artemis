package de.tum.cit.aet.artemis.buildagent.service.runner;

import java.io.IOException;
import java.io.InputStream;
import java.time.ZonedDateTime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.buildagent.dto.BuildDownloadsDTO;

/**
 * Raw output of an isolated build. Closing this object releases the underlying execution resource.
 */
public final class BuildJobRunnerResult implements AutoCloseable {

    private final @Nullable InputStream resultArchive;

    private final int exitCode;

    private final ZonedDateTime completedAt;

    private final Runnable cleanup;

    private final @Nullable Supplier<@Nullable BuildDownloadsDTO> downloads;

    private final AtomicBoolean closed = new AtomicBoolean();

    public BuildJobRunnerResult(@Nullable InputStream resultArchive, int exitCode, ZonedDateTime completedAt, Runnable cleanup) {
        this(resultArchive, exitCode, completedAt, cleanup, null);
    }

    /**
     * @param resultArchive the archive with the result files, or null if the execution did not produce one
     * @param exitCode      the exit code of the build script
     * @param completedAt   when the build script finished
     * @param cleanup       releases the execution resource when this result is closed
     * @param downloads     optional measurement to run after parsing the archive and before releasing the execution resource
     */
    public BuildJobRunnerResult(@Nullable InputStream resultArchive, int exitCode, ZonedDateTime completedAt, Runnable cleanup,
            @Nullable Supplier<@Nullable BuildDownloadsDTO> downloads) {
        this.resultArchive = resultArchive;
        this.exitCode = exitCode;
        this.completedAt = completedAt;
        this.cleanup = cleanup;
        this.downloads = downloads;
    }

    public @Nullable InputStream resultArchive() {
        return resultArchive;
    }

    public int exitCode() {
        return exitCode;
    }

    public ZonedDateTime completedAt() {
        return completedAt;
    }

    public @Nullable Supplier<@Nullable BuildDownloadsDTO> downloads() {
        return downloads;
    }

    @Override
    public void close() throws IOException {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        IOException closeFailure = null;
        if (resultArchive != null) {
            try {
                resultArchive.close();
            }
            catch (IOException e) {
                closeFailure = e;
            }
        }
        cleanup.run();
        if (closeFailure != null) {
            throw closeFailure;
        }
    }
}
