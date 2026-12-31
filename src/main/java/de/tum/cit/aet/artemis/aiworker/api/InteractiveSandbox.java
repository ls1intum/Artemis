package de.tum.cit.aet.artemis.aiworker.api;

import java.io.InputStream;
import java.time.Duration;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

import de.tum.cit.aet.artemis.aiworker.dto.SandboxExecResultDTO;

/**
 * A reusable container workspace for command execution and file transfer. All operations are local to the worker supervisor; this interface is never exposed over messaging.
 * The caller must treat the returned session handle as opaque. Commands execute directly; pass {@code sh -c} explicitly when shell interpretation is needed.
 * Output is bounded, and destruction is idempotent.
 */
public interface InteractiveSandbox {

    String createSession();

    SandboxExecResultDTO exec(String sessionId, Duration timeout, String... command);

    void copyIn(String sessionId, String destinationPath, InputStream tarArchive);

    /**
     * Clears the workspace and installs the supplied archive, including empty directories, in one exchange.
     *
     * @param sessionId  the session handle
     * @param tarArchive the complete replacement workspace
     */
    void replaceWorkspace(String sessionId, InputStream tarArchive);

    /**
     * Reads a file or directory without changing the workspace.
     *
     * @param sessionId the session handle
     * @param path      the sandbox path to archive
     * @return the bounded archive
     * @throws java.io.UncheckedIOException if the archive command fails but the sandbox remains available
     * @throws SandboxUnavailableException  if the session is lost or the operation cannot complete safely
     */
    TarArchiveInputStream copyOut(String sessionId, String path);

    /**
     * Stops processes started by prior commands and clears the writable mounts without restarting the container. A failed reset invalidates the session.
     *
     * @param sessionId the session handle
     */
    default void resetSession(String sessionId) {
        throw new UnsupportedOperationException("This interactive sandbox does not support session reset");
    }

    void destroySession(String sessionId);
}
