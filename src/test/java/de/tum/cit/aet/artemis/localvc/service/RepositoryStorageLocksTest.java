package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

class RepositoryStorageLocksTest {

    @Test
    void twoRegistrationsShareForegroundProtectionUntilTheLastOneCloses(@TempDir Path root) throws Exception {
        var uri = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-solution.git");
        var live = uri.getLocalRepositoryPath(root);
        var servingNode = new LocalVCRepositoryStorageService(root);
        var scheduler = new LocalVCRepositoryStorageService(root);
        servingNode.start();
        try {
            try (var repository = org.eclipse.jgit.api.Git.init().setBare(true).setDirectory(live.toFile()).call()) {
                assertThat(repository.getRepository().isBare()).isTrue();
            }
            scheduler.start();
            try (var reader = LocalVCRepositoryStorageService.admit(live)) {
                assertThat(scheduler.archiveIfIdle(uri, () -> {
                    throw new AssertionError("A busy repository should not reach publication");
                })).isFalse();
                assertThat(live).isDirectory();
            }
            finally {
                scheduler.stop();
            }
            assertThat(LocalVCRepositoryStorageService.managed(live)).isTrue();
            assertThat(servingNode.archiveIfIdle(uri, () -> true)).isTrue();
            assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
        }
        finally {
            servingNode.stop();
        }
        assertThat(LocalVCRepositoryStorageService.managed(live)).isFalse();
    }

    @Test
    void aVolumeAliasUsesTheSameLockBeforeAndAfterProvisioning(@TempDir Path root) throws Exception {
        Path realParent = Files.createDirectory(root.resolve("physical"));
        Path alias = Files.createSymbolicLink(root.resolve("mounted"), realParent);
        var first = new LocalVCRepositoryStorageService(realParent.resolve("repositories"));
        var second = new LocalVCRepositoryStorageService(alias.resolve("repositories"));
        Path realRepo = realParent.resolve("repositories/project/test.git");
        Path aliasRepo = alias.resolve("repositories/project/test.git");
        first.start();
        try {
            second.start();
            try {
                assertThat(realRepo.getParent().getParent()).doesNotExist();
                Files.createDirectories(realRepo);
                try (var reader = LocalVCRepositoryStorageService.admit(realRepo); var otherRead = LocalVCRepositoryStorageService.admit(aliasRepo)) {
                    assertThatThrownBy(() -> LocalVCRepositoryStorageService.transition(aliasRepo)).isInstanceOf(IOException.class);
                }
            }
            finally {
                second.stop();
            }
            assertThat(LocalVCRepositoryStorageService.managed(realRepo)).isTrue();
            assertThat(LocalVCRepositoryStorageService.managed(aliasRepo)).isFalse();
        }
        finally {
            first.stop();
        }
    }

    @Test
    void aDanglingVolumeAliasCannotSwitchToADifferentDiskWhileRegistered(@TempDir Path root) throws Exception {
        var alias = Files.createSymbolicLink(root.resolve("mount"), root.resolve("first"));
        var storage = new LocalVCRepositoryStorageService(alias);
        storage.start();
        try {
            Files.delete(alias);
            Files.createSymbolicLink(alias, Files.createDirectory(root.resolve("second")));
            var other = new LocalVCRepositoryStorageService(alias);
            assertThatThrownBy(other::start).isInstanceOf(IllegalStateException.class).hasMessageContaining("changed");
        }
        finally {
            storage.stop();
        }
        assertThat(LocalVCRepositoryStorageService.managed(alias.resolve("ABC/student.git"))).isFalse();
    }

    @Test
    void nightlyConversionPreservesUnexpectedStorageEntries(@TempDir Path root) throws Exception {
        var uri = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-template.git");
        var live = uri.getLocalRepositoryPath(root);
        Files.createDirectories(live.getParent());
        FileUtils.writeStringToFile(live.toFile(), "existing file", StandardCharsets.UTF_8);
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            assertThatThrownBy(() -> storage.archiveIfIdle(uri, () -> true)).isInstanceOf(IOException.class).hasMessageContaining("Expected a repository directory");
            assertThat(Files.readString(live)).isEqualTo("existing file");
            assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
        }
        finally {
            storage.stop();
        }
    }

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
    @Timeout(5)
    void crossThreadCloseRemovesOwnershipOnlyAfterTheLastPinAcrossVolumes(@TempDir Path root) throws Exception {
        var firstRoot = Files.createDirectory(root.resolve("first"));
        var secondRoot = Files.createDirectory(root.resolve("second"));
        var contested = secondRoot.resolve("project/contested.git");
        try (var first = new RepositoryStorageLocks(firstRoot);
                var second = new RepositoryStorageLocks(secondRoot, Duration.ofMillis(100));
                var workers = Executors.newVirtualThreadPerTaskExecutor();
                var otherReader = workers.submit(() -> second.admit(contested)).get()) {
            var firstPin = first.admit(firstRoot.resolve("project/first.git"));
            var secondPin = second.admit(secondRoot.resolve("project/second.git"));
            workers.submit(firstPin::close).get();
            workers.submit(firstPin::close).get();
            assertThatThrownBy(() -> second.transition(contested)).isInstanceOf(RepositoryStorageLocks.BusyException.class).hasMessageContaining("current thread holds a lease");
            workers.submit(secondPin::close).get();
            // The last close removed this caller's ownership, so this ordinary request can now wait for the unrelated holder.
            assertThatThrownBy(() -> second.transition(contested)).isInstanceOf(RepositoryStorageLocks.BusyException.class).hasMessageContaining("Timed out");
        }
    }

    @ParameterizedTest
    @CsvSource({ "false, false", "true, false", "false, true" })
    @Timeout(20)
    void waiterCleanupPreservesAcquisitionFailuresAndReleasesUnreturnedPins(boolean shared, boolean grantFails, @TempDir Path root) throws Exception {
        var repo = root.resolve("course/interest.git");
        long offset = 4096L + Math.floorMod(Path.of("course", "interest.git").toString().hashCode(), 65536);
        long interestOffset = 2L * (4096L + 65536L) + offset;
        try (var channel = FileChannel.open(root.resolve(".artemis-repository-locks"), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
                var locks = new RepositoryStorageLocks(root);
                var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var injected = mock(FileChannel.class, delegatesTo(channel));
            var releaseFailure = new IOException("Could not release waiter interest");
            doAnswer(call -> {
                var actual = channel.tryLock(interestOffset, 1, true);
                var interest = mock(FileLock.class, delegatesTo(actual));
                doThrow(releaseFailure).doAnswer(retry -> {
                    actual.release();
                    return null;
                }).when(interest).release();
                return interest;
            }).when(injected).tryLock(interestOffset, 1, true);
            var acquireFailure = new IOException("Could not acquire repository data range");
            if (grantFails) {
                doThrow(acquireFailure).doAnswer(call -> channel.tryLock(offset, 1, false)).when(injected).tryLock(offset, 1, false);
            }
            ReflectionTestUtils.setField(locks, "channel", injected);
            try (var blocker = shared ? locks.tryTransition(repo) : null) {
                var request = workers.submit(() -> shared ? locks.admit(repo) : locks.transition(repo));
                if (shared) {
                    org.awaitility.Awaitility.await().atMost(5, TimeUnit.SECONDS).until(() -> locks.hasWaitingAccess(repo));
                    blocker.close();
                }
                assertThatThrownBy(() -> request.get(5, TimeUnit.SECONDS)).hasCause(grantFails ? acquireFailure : releaseFailure);
                if (grantFails) {
                    assertThat(acquireFailure.getSuppressed()).containsExactly(releaseFailure);
                }
            }
            assertThat(locks.hasWaitingAccess(repo)).isFalse();
            try (var writer = locks.tryTransition(repo)) {
                assertThat(writer).isNotNull();
            }
        }
    }

    @ParameterizedTest
    @CsvSource({ "data, true", "data, false", "heldWriterIntent, true", "heldWriterIntent, false" })
    void nextCallerRecoversAfterExclusiveUnlockFails(String failedRange, boolean shared, @TempDir Path root) throws Exception {
        var repo = root.resolve("course/student.git");
        try (var locks = new RepositoryStorageLocks(root, Duration.ofSeconds(1)); var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var writer = locks.transition(repo);
            var slot = ReflectionTestUtils.invokeMethod(locks, "repoSlot", repo);
            var physical = (FileLock) ReflectionTestUtils.getField(slot, failedRange);
            var failing = mock(FileLock.class, delegatesTo(physical));
            doThrow(new IOException("unlock failed")).doAnswer(call -> {
                physical.release();
                return null;
            }).when(failing).release();
            ReflectionTestUtils.setField(slot, failedRange, failing);
            assertThatThrownBy(writer::close).isInstanceOf(UncheckedIOException.class).hasRootCauseMessage("unlock failed");
            writer.close();
            try (var next = workers.submit(() -> shared ? locks.tryAdmit(repo) : locks.tryTransition(repo)).get()) {
                assertThat(next).isNotNull();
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
            var child = launchReader(root, repo, "transition");
            try {
                assertThat(child.waitFor(10, TimeUnit.SECONDS)).isTrue();
                assertThat(child.exitValue()).isZero();
                assertThat(root.resolve("acquired")).isRegularFile();
            }
            finally {
                child.destroyForcibly().waitFor();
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
                org.awaitility.Awaitility.await().atMost(10, TimeUnit.SECONDS).until(() -> Files.exists(root.resolve("ready")));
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
            var closing = pool.submit(() -> {
                locks.close();
                return true;
            });
            try {
                org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThatThrownBy(() -> {
                    try (var ignored = locks.admit(root.resolve("other/probe.git"))) {
                        // A new repository can be admitted until shutdown begins draining active readers.
                    }
                }).isInstanceOf(IOException.class).hasMessageContaining("closing"));
                assertThat(closing).isNotDone();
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
                else if (args[2].equals("transition")) {
                    try (var lease = locks.transition(repo)) {
                        Files.createFile(Path.of(args[0], "acquired"));
                    }
                }
                else {
                    Files.createFile(Path.of(args[0], "ready"));
                    try (var lease = locks.admit(repo)) {
                        java.nio.file.Files.createFile(Path.of(args[0], "pinned"));
                        new CountDownLatch(1).await();
                    }
                }
            }
        }
    }
}
