package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class WorkerWorkspaceTest {

    @TempDir
    Path root;

    @Test
    @EnabledOnOs({ OS.LINUX, OS.MAC })
    void canAcceptWorkWithAnUnreclaimableStaleDirectory() throws Exception {
        Path stale;
        try (var first = WorkerWorkspace.open(root)) {
            stale = Files.createTempDirectory(first.directory(), "jplag-worker-");
            Files.writeString(stale.resolve("partial"), "old job");
            Files.setPosixFilePermissions(stale, PosixFilePermissions.fromString("r-x------"));
        }
        try {
            Assumptions.assumeFalse(Files.isWritable(stale));
            try (var next = WorkerWorkspace.open(root)) {
                assertTrue(Files.exists(stale));
                Files.delete(Files.createTempDirectory(next.directory(), "jplag-worker-"));
            }
        }
        finally {
            if (Files.exists(stale)) {
                Files.setPosixFilePermissions(stale, PosixFilePermissions.fromString("rwx------"));
            }
        }
    }

    @Test
    void onlyReclaimsAbandonedJobsAfterAcquiringTheWorkerLock() throws Exception {
        Path stale;
        Path unrelated;
        try (var first = WorkerWorkspace.open(root)) {
            stale = Files.createTempDirectory(first.directory(), "jplag-worker-");
            Files.writeString(stale.resolve("submission"), "partial job");
            unrelated = Files.createDirectory(first.directory().resolve("other-service"));
            assertThrows(IOException.class, () -> WorkerWorkspace.open(root));
            assertTrue(Files.exists(stale.resolve("submission")));
        }
        try (var next = WorkerWorkspace.open(root)) {
            assertEquals(stale.getParent(), next.directory());
            assertFalse(Files.exists(stale));
            assertTrue(Files.exists(unrelated));
        }
    }

    @Test
    void leavesSymbolicLinksAndTheirTargetsAlone() throws Exception {
        var outside = Files.writeString(root.resolve("keep"), "unrelated");
        Path symlink;
        try (var first = WorkerWorkspace.open(root)) {
            try {
                symlink = Files.createSymbolicLink(first.directory().resolve("jplag-worker-123"), outside);
            }
            catch (IOException | UnsupportedOperationException e) {
                Assumptions.abort("Symbolic links unavailable: " + e);
                return;
            }
        }
        try (var next = WorkerWorkspace.open(root)) {
            assertTrue(Files.isSymbolicLink(next.directory().resolve(symlink.getFileName())));
            assertEquals("unrelated", Files.readString(outside));
        }
    }
}
