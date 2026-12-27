package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;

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
    void anotherProcessCanReclaimAJobOnlyAfterItsOwnerReleasesTheLock() throws Exception {
        Path active;
        try (var owner = WorkerWorkspace.open(root)) {
            active = Files.createTempDirectory(owner.directory(), "jplag-worker-");
            Files.writeString(active.resolve("submission"), "active");
            assertEquals("Another JPlag worker owns this scratch directory", probeFromAnotherProcess());
            assertEquals("active", Files.readString(active.resolve("submission")));
        }
        assertEquals("acquired", probeFromAnotherProcess());
        assertFalse(Files.exists(active));
    }

    private String probeFromAnotherProcess() throws Exception {
        String classpath = Path.of(WorkspaceProbe.class.getProtectionDomain().getCodeSource().getLocation().toURI()) + File.pathSeparator
                + Path.of(WorkerWorkspace.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp", classpath, WorkspaceProbe.class.getName(), root.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS));
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            assertEquals(0, process.exitValue(), output);
            return output;
        }
        finally {
            process.destroyForcibly();
        }
    }

    public static final class WorkspaceProbe {

        public static void main(String[] args) {
            try (var workspace = WorkerWorkspace.open(Path.of(args[0]))) {
                System.out.print("acquired");
            }
            catch (IOException e) {
                System.out.print(e.getMessage());
            }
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
