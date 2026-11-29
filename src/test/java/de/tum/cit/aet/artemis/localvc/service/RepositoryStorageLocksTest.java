package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class RepositoryStorageLocksTest {

    @Test
    void archiveSkipsBusyRepositoryButCanTakeItsNeighbor(@TempDir Path root) throws Exception {
        try (var locks = new RepositoryStorageLocks(root)) {
            Path repo = root.resolve("course/student.git");
            try (var reader = locks.admit(repo); var secondReader = locks.admit(repo)) {
                assertThat(locks.tryTransition(repo)).isNull();
                try (var other = locks.tryTransition(repo.resolveSibling("other.git"))) {
                    assertThat(other).isNotNull();
                }
            }
            try (var archive = locks.tryTransition(repo)) {
                assertThat(archive).isNotNull();
            }
        }
    }

    @Test
    @Timeout(5)
    void rejectsSelfUpgradeAndExclusiveReentry(@TempDir Path root) throws Exception {
        Path repo = root.resolve("course/student.git");
        try (var locks = new RepositoryStorageLocks(root)) {
            try (var read = locks.admit(repo)) {
                assertThatThrownBy(() -> locks.transition(repo)).isInstanceOf(IOException.class).hasMessageContaining("current thread");
                assertThatThrownBy(locks::close).isInstanceOf(IOException.class).hasMessageContaining("current thread");
                assertThatThrownBy(() -> locks.deleteProject(repo.getParent())).isInstanceOf(IOException.class).hasMessageContaining("current thread");
            }
            try (var write = locks.transition(repo)) {
                assertThatThrownBy(() -> locks.admit(repo)).isInstanceOf(IOException.class).hasMessageContaining("current thread");
                assertThatThrownBy(() -> locks.transition(repo)).isInstanceOf(IOException.class).hasMessageContaining("current thread");
                write.downgrade();
                try (var nested = locks.admit(repo)) {
                    assertThat(nested).isNotNull();
                }
            }
        }
    }

    @Test
    @Timeout(5)
    void opposingNestedRequestsReleaseTheirIntentAndAllowLaterWrites(@TempDir Path root) throws Exception {
        var a = root.resolve("one/a.git");
        var b = root.resolve("two/b.git");
        var bothReading = new CyclicBarrier(2);
        try (var locks = new RepositoryStorageLocks(root); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> nestedTransition(locks, a, b, bothReading));
            var second = pool.submit(() -> nestedTransition(locks, b, a, bothReading));
            assertThat(java.util.List.of(first.get(), second.get())).contains(false);
            try (var writeA = locks.transition(a); var writeB = locks.transition(b)) {
                assertThat(writeA).isNotNull();
                assertThat(writeB).isNotNull();
            }
        }
    }

    private static boolean nestedTransition(RepositoryStorageLocks locks, Path own, Path other, CyclicBarrier bothReading) throws Exception {
        try (var read = locks.admit(own)) {
            bothReading.await();
            try (var write = locks.transition(other)) {
                return true;
            }
            catch (IOException e) {
                assertThat(e).hasMessageContaining("current thread");
                return false;
            }
        }
    }

    @Test
    @Timeout(5)
    void closingAHandleOnAnotherThreadReleasesTheOriginalCallersOwnership(@TempDir Path root) throws Exception {
        Path repo = root.resolve("course/one.git");
        try (var locks = new RepositoryStorageLocks(root, Duration.ofMillis(100)); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var read = locks.admit(repo);
            pool.submit(read::close).get();
            var heldElsewhere = pool.submit(() -> locks.admit(repo)).get();
            try (heldElsewhere) {
                // The originating thread can now use its full acquisition budget and times out on the other holder.
                assertThatThrownBy(() -> locks.transition(repo)).isInstanceOf(RepositoryStorageLocks.BusyException.class).hasMessageContaining("Timed out");
            }
        }
    }

    @Test
    void liveDirectoryHintExpiresOnProjectOrRepositoryTransition(@TempDir Path root) throws Exception {
        Path repo = root.resolve("course/repo.git");
        try (var locks = new RepositoryStorageLocks(root)) {
            try (var read = locks.admit(repo)) {
                assertThat(read.isLiveDirectory(repo)).isFalse();
                Files.createDirectories(repo);
                assertThat(read.isLiveDirectory(repo)).isTrue();
            }
            try (var deletion = locks.deleteProject(repo.getParent())) {
                Files.delete(repo);
                Files.delete(repo.getParent());
            }
            try (var read = locks.admit(repo)) {
                assertThat(read.isLiveDirectory(repo)).isFalse();
                Files.createDirectories(repo);
                assertThat(read.isLiveDirectory(repo)).isTrue();
            }
            try (var retire = locks.transition(repo)) {
                Files.delete(repo);
            }
            try (var read = locks.admit(repo)) {
                assertThat(read.isLiveDirectory(repo)).isFalse();
            }
        }
    }

    @Test
    void reusesIdleSharedLeaseAndEventuallyAllowsAnExternalTransition(@TempDir Path root) throws Exception {
        Path repo = root.resolve("course/hot.git");
        try (var locks = new RepositoryStorageLocks(root)) {
            try (var lease = locks.admit(repo)) {
                assertThat(lease).isNotNull();
            }
            // The JVM's range table reports an overlap even after the request releases its local pin.
            try (var probe = FileChannel.open(root.resolve(".artemis-repository-locks"), StandardOpenOption.WRITE)) {
                long stripe = 4096L + Math.floorMod(Path.of("course", "hot.git").toString().hashCode(), 65536);
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> probe.tryLock(stripe, 1, false)).isInstanceOf(java.nio.channels.OverlappingFileLockException.class);
            }
        }
    }

    @Test
    @Timeout(20)
    void otherProcessCannotRetireActiveReadAndItsCrashReleasesLease(@TempDir Path root) throws Exception {
        Path repo = root.resolve("course/student.git");
        var child = launchReader(root, repo);
        try (var locks = new RepositoryStorageLocks(root)) {
            org.awaitility.Awaitility.await().atMost(10, TimeUnit.SECONDS).until(() -> java.nio.file.Files.exists(root.resolve("pinned")));
            assertThat(locks.tryTransition(repo)).isNull();
            try (var neighbor = locks.tryTransition(repo.resolveSibling("other.git"))) {
                assertThat(neighbor).isNotNull();
            }
            child.destroyForcibly().waitFor();
            try (var acquired = locks.transition(repo)) {
                assertThat(acquired).isNotNull();
            }
        }
        finally {
            child.destroyForcibly().waitFor();
        }
    }

    @Test
    @Timeout(20)
    void remoteHolderCanOutliveTheWaitWithoutLosingItsProtection(@TempDir Path root) throws Exception {
        Path repo = root.resolve("course/student.git");
        var child = launchReader(root, repo);
        try (var locks = new RepositoryStorageLocks(root, Duration.ofMillis(200))) {
            org.awaitility.Awaitility.await().atMost(10, TimeUnit.SECONDS).until(() -> Files.exists(root.resolve("pinned")));
            assertThatThrownBy(() -> locks.transition(repo)).isInstanceOf(IOException.class).hasMessageContaining("Timed out");
            assertThat(locks.tryTransition(repo)).isNull();
            child.destroyForcibly().waitFor();
            try (var write = locks.transition(repo)) {
                assertThat(write).isNotNull();
            }
        }
        finally {
            child.destroyForcibly().waitFor();
        }
    }

    @Test
    @Timeout(20)
    void signalsForegroundReadToAnArchiverInAnotherProcess(@TempDir Path root) throws Exception {
        var repo = root.resolve("course/wanted.git");
        try (var locks = new RepositoryStorageLocks(root); var archive = locks.tryTransition(repo)) {
            assertThat(archive).isNotNull();
            assertThat(locks.hasWaitingAccess(repo)).isFalse();
            var child = launchReader(root, repo);
            try {
                long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (!locks.hasWaitingAccess(repo) && System.nanoTime() < end) {
                    Thread.sleep(10);
                }
                assertThat(locks.hasWaitingAccess(repo)).isTrue();
                assertThat(locks.hasWaitingAccess(repo.resolveSibling("other.git"))).isFalse();
            }
            finally {
                child.destroyForcibly().waitFor();
            }
            assertThat(locks.hasWaitingAccess(repo)).isFalse();
        }
    }

    @Test
    @Timeout(20)
    void waitingWriterAcquiresAmidOngoingReadsOnAnotherProcess(@TempDir Path root) throws Exception {
        Path repo = root.resolve("course/active.git");
        var child = launchReader(root, repo, "traffic");
        try (var locks = new RepositoryStorageLocks(root)) {
            org.awaitility.Awaitility.await().atMost(10, TimeUnit.SECONDS).until(() -> java.nio.file.Files.exists(root.resolve("pinned")));
            try (var writer = locks.transition(repo)) {
                assertThat(writer).isNotNull();
            }
        }
        finally {
            child.destroyForcibly().waitFor();
        }
    }

    @Test
    @Timeout(20)
    void closeDrainsExistingReadersBeforeReleasingPhysicalLock(@TempDir Path root) throws Exception {
        var locks = new RepositoryStorageLocks(root);
        var pin = locks.admit(root.resolve("course/student.git"));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var started = new CountDownLatch(1);
            var closing = pool.submit(() -> {
                started.countDown();
                locks.close();
                return true;
            });
            started.await();
            try {
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> closing.get(40, TimeUnit.MILLISECONDS)).isInstanceOf(java.util.concurrent.TimeoutException.class);
            }
            finally {
                pin.close();
            }
            assertThat(closing.get(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static Process launchReader(Path root, Path repo, String... mode) throws Exception {
        String classes = Path.of(Reader.class.getProtectionDomain().getCodeSource().getLocation().toURI()) + File.pathSeparator
                + Path.of(RepositoryStorageLocks.class.getProtectionDomain().getCodeSource().getLocation().toURI()) + File.pathSeparator + System.getProperty("java.class.path");
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp", classes, Reader.class.getName(), root.toString(), repo.toString(),
                mode.length == 0 ? "hold" : mode[0]).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    }

    public static final class Reader {

        public static void main(String[] args) throws Exception {
            try (var locks = new RepositoryStorageLocks(Path.of(args[0]))) {
                Path repo = Path.of(args[1]);
                if (args[2].equals("traffic")) {
                    var started = new CountDownLatch(4);
                    for (int i = 0; i < 4; i++) {
                        Thread.startVirtualThread(() -> {
                            try {
                                while (!Thread.currentThread().isInterrupted()) {
                                    try (var lease = locks.admit(repo)) {
                                        started.countDown();
                                        Thread.sleep(5);
                                    }
                                }
                            }
                            catch (IOException | InterruptedException ignored) {
                                // Process shutdown.
                            }
                        });
                    }
                    started.await();
                    java.nio.file.Files.createFile(Path.of(args[0], "pinned"));
                    new CountDownLatch(1).await();
                }
                else {
                    try (var lease = locks.admit(repo)) {
                        java.nio.file.Files.createFile(Path.of(args[0], "pinned"));
                        new CountDownLatch(1).await();
                    }
                }
            }
        }
    }
}
