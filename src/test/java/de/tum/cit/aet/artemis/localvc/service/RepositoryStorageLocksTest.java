package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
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
    void unrelatedProjectsAndRepositoriesCanTransitionEvenWhenTheirNamesHashToTheSameValue(@TempDir Path root) throws Exception {
        try (var locks = new RepositoryStorageLocks();
                var project = locks.deleteProject(root.resolve("Aa"));
                var first = locks.transition(root.resolve("BB/Aa.git"));
                var second = locks.transition(root.resolve("BB/BB.git"))) {
            assertThat(locks.tryAdmit(root.resolve("Aa/student.git"))).isNull();
            assertThat(locks.tryAdmit(root.resolve("BB/Aa.git"))).isNull();
            assertThat(locks.tryAdmit(root.resolve("BB/BB.git"))).isNull();
        }
    }

    @Test
    void transitionDowngradesAndHandsOffItsReadLease(@TempDir Path root) throws Exception {
        var repo = root.resolve("course/student.git");
        try (var locks = new RepositoryStorageLocks(); var workers = Executors.newVirtualThreadPerTaskExecutor(); var writer = locks.transition(repo)) {
            assertThat(locks.tryAdmit(repo)).isNull();
            writer.downgrade();
            try (var reader = locks.admit(repo)) {
                workers.submit(writer::close).get();
                writer.close();
                assertThat(locks.tryTransition(repo)).isNull();
            }
            try (var next = locks.transition(repo)) {
                assertThat(next).isNotNull();
            }
        }
    }

    @Test
    void projectDeletionExcludesItsRepositories(@TempDir Path root) throws Exception {
        var project = root.resolve("course");
        var repo = project.resolve("student.git");
        try (var locks = new RepositoryStorageLocks()) {
            try (var reader = locks.admit(repo)) {
                assertThatThrownBy(() -> locks.deleteProject(project)).isInstanceOf(RepositoryStorageLocks.BusyException.class);
            }
            try (var deletion = locks.deleteProject(project); var neighbor = locks.admit(root.resolve("other/student.git"))) {
                assertThat(locks.tryAdmit(repo)).isNull();
                assertThat(locks.tryTransition(repo.resolveSibling("other.git"))).isNull();
                assertThat(neighbor).isNotNull();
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
    void closedStorageRefusesNewHandles(@TempDir Path root) throws Exception {
        var repo = root.resolve("course/student.git");
        var locks = new RepositoryStorageLocks();
        try (var reader = locks.admit(repo)) {
            assertThatThrownBy(locks::close).isInstanceOf(RepositoryStorageLocks.BusyException.class);
        }
        locks.close();
        assertThatThrownBy(() -> locks.admit(repo)).isInstanceOf(IOException.class).hasMessageContaining("closed");
    }
}
