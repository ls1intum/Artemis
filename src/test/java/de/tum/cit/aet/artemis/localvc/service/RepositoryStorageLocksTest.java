package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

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
        try (var locks = new RepositoryStorageLocks()) {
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
        try (var locks = new RepositoryStorageLocks()) {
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
        try (var locks = new RepositoryStorageLocks(); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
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
        try (var locks = new RepositoryStorageLocks(Duration.ofMillis(100)); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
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
        var secondRoot = Files.createDirectory(root.resolve("second"));
        var contested = secondRoot.resolve("project/contested.git");
        try (var first = new RepositoryStorageLocks();
                var second = new RepositoryStorageLocks(Duration.ofMillis(100));
                var workers = Executors.newVirtualThreadPerTaskExecutor();
                var otherReader = workers.submit(() -> second.admit(contested)).get()) {
            var firstPin = first.admit(root.resolve("first/project/first.git"));
            var secondPin = second.admit(secondRoot.resolve("project/second.git"));
            workers.submit(firstPin::close).get();
            workers.submit(firstPin::close).get();
            assertThatThrownBy(() -> second.transition(contested)).isInstanceOf(RepositoryStorageLocks.BusyException.class).hasMessageContaining("current thread holds a lease");
            workers.submit(secondPin::close).get();
            // The last close removed this caller's ownership, so this ordinary request can now wait for the unrelated holder.
            assertThatThrownBy(() -> second.transition(contested)).isInstanceOf(RepositoryStorageLocks.BusyException.class).hasMessageContaining("Timed out");
        }
    }

    @Test
    void liveDirectoryChecksObserveProjectAndRepositoryChanges(@TempDir Path root) throws Exception {
        Path repo = root.resolve("course/repo.git");
        try (var locks = new RepositoryStorageLocks()) {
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
    void independentLockManagersNeedNoSharedLockFile(@TempDir Path root) throws Exception {
        var repo = root.resolve("course/student.git");
        try (var first = new RepositoryStorageLocks(); var second = new RepositoryStorageLocks(); var writer = first.transition(repo); var reader = second.tryAdmit(repo)) {
            assertThat(reader).isNotNull();
            assertThat(root).isEmptyDirectory();
        }
    }

    @Test
    @Timeout(5)
    void waitingLocalReaderSignalsConversion(@TempDir Path root) throws Exception {
        var repo = root.resolve("course/active.git");
        try (var locks = new RepositoryStorageLocks(); var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var writer = locks.transition(repo);
            try (writer) {
                var next = workers.submit(() -> locks.admit(repo));
                org.awaitility.Awaitility.await().atMost(2, TimeUnit.SECONDS).until(() -> locks.hasWaitingAccess(repo));
                writer.close();
                try (var reader = next.get(2, TimeUnit.SECONDS)) {
                    assertThat(reader).isNotNull();
                }
            }
        }
    }

    @Test
    @Timeout(20)
    void closeDrainsExistingReadersBeforeReleasingPhysicalLock(@TempDir Path root) throws Exception {
        var locks = new RepositoryStorageLocks();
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

}
