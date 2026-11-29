package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkerWorkspaceTest {

    @TempDir
    Path root;

    @Test
    void onlyReclaimsAbandonedJobsAfterAcquiringTheWorkerLock() throws Exception {
        Path stale;
        Path unrelated;
        Path symlink;
        var outside = Files.writeString(root.resolve("keep"), "unrelated");
        try (var first = WorkerWorkspace.open(root)) {
            stale = Files.createTempDirectory(first.directory(), "jplag-worker-");
            Files.writeString(stale.resolve("submission"), "partial job");
            unrelated = Files.createDirectory(first.directory().resolve("other-service"));
            symlink = Files.createSymbolicLink(first.directory().resolve("jplag-worker-123"), outside);
            assertThrows(IOException.class, () -> WorkerWorkspace.open(root));
            assertTrue(Files.exists(stale.resolve("submission")));
        }
        try (var next = WorkerWorkspace.open(root)) {
            assertEquals(stale.getParent(), next.directory());
            assertFalse(Files.exists(stale));
            assertTrue(Files.exists(unrelated));
            assertTrue(Files.isSymbolicLink(symlink));
            assertEquals("unrelated", Files.readString(outside));
        }
    }
}
