package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.errors.TransportException;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.transport.Transport;
import org.eclipse.jgit.transport.URIish;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LocalVCStorageTransportTest {

    @Test
    void guardedPublicationRoundTripsThePlatformFileUriAndEncodedRepositoryName(@TempDir Path root) throws Exception {
        var live = Files.createDirectories(root.resolve("P # % + ü")).resolve("repo.git");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try (var checkout = Git.init().setDirectory(root.resolve("checkout").toFile()).call()) {
            var remote = LocalVCStorageTransport.uri(live);
            try (var transport = Transport.open(checkout.getRepository(), new URIish(remote.toString()))) {
                assertThat(LocalVCStorageTransport.scopedPush(checkout.getRepository(), remote, Runnable::run, () -> {
                    LocalVCStorageTransport.verifyGuardedTransport(transport);
                    return "matched";
                })).isEqualTo("matched");
            }
            var invalid = new URIish(remote.toString()).setPath(live + "\0");
            assertThatThrownBy(() -> LocalVCStorageTransport.PROTOCOL.open(invalid)).isInstanceOf(TransportException.class).hasMessageContaining("Invalid LocalVC");
        }
        finally {
            storage.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "/C:/courses/PROJECT/repo.git", "/courses/%FF/PROJECT/repo.git" })
    void scopedPublicationAndTransportOpenIdentifyTheSameNativeFilePath(String rawPath, @TempDir Path root) throws Exception {
        var remote = URI.create("artemis-localvc://" + rawPath);
        var file = URI.create("file://" + rawPath);
        var parsed = new URIish(remote.toString());
        try (var destination = mockStatic(LocalVCRepositoryStorageService.class); var checkout = Git.init().setDirectory(root.toFile()).call()) {
            destination.when(() -> LocalVCRepositoryStorageService.managed(Path.of(file))).thenReturn(true);
            try (var transport = LocalVCStorageTransport.PROTOCOL.open(parsed, checkout.getRepository(), null)) {
                assertThat(LocalVCStorageTransport.scopedPush(checkout.getRepository(), remote, Runnable::run, () -> {
                    LocalVCStorageTransport.verifyGuardedTransport(transport);
                    return "matched";
                })).isEqualTo("matched");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 2 })
    void closingTheTransportAfterTagDiscoveryReleasesItsPin(int connections, @TempDir Path root) throws Exception {
        var live = Files.createDirectory(root.resolve("PROJECT")).resolve("project-user.git");
        try (var bare = Git.init().setBare(true).setInitialBranch("main").setDirectory(live.toFile()).call()) {
            var storage = new LocalVCRepositoryStorageService(root);
            storage.start();
            var repository = new LocalVCRepositoryUri("https://example.org/git/PROJECT/project-user.git");
            try {
                try (var transport = Transport.open(new URIish(LocalVCStorageTransport.uri(live).toString()))) {
                    for (int i = 0; i < connections; i++) {
                        try (var fetch = transport.openFetch()) {
                            assertThat(fetch.getRefs()).isEmpty();
                        }
                    }
                    assertThat(storage.archiveIfIdle(repository, () -> true)).isFalse();
                }
                assertThat(storage.archiveIfIdle(repository, () -> true)).isTrue();
            }
            finally {
                storage.stop();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void aRejectedDestinationReleasesItsLeaseAndTheAuthorizedCheckoutCanFetchAndRetry(boolean legacyCheckout, @TempDir Path root) throws Exception {
        var project = Files.createDirectory(root.resolve("PROJECT"));
        var target = project.resolve("project-exercise.git");
        var other = project.resolve("project-solution.git");
        try (var source = Git.init().setDirectory(root.resolve("source").toFile()).setInitialBranch("main").call();
                var bare = Git.init().setBare(true).setInitialBranch("main").setDirectory(target.toFile()).call();
                var otherBare = Git.init().setBare(true).setInitialBranch("main").setDirectory(other.toFile()).call()) {
            GitService.commit(source).setAllowEmpty(true).setMessage("base").setAuthor("Student", "s@example.org").setCommitter("Student", "s@example.org").call();
            source.push().setRemote(target.toUri().toString()).add("main").call();
            var commit = GitService.commit(source).setAllowEmpty(true).setMessage("authorized change").setAuthor("Student", "s@example.org")
                    .setCommitter("Student", "s@example.org").call();
            var storage = new LocalVCRepositoryStorageService(root);
            storage.start();
            var approved = legacyCheckout ? target.toUri() : LocalVCStorageTransport.uri(target);
            var published = new AtomicInteger();
            try (var wrongDestination = Transport.open(source.getRepository(), new URIish(LocalVCStorageTransport.uri(other).toString()))) {
                assertThatThrownBy(() -> LocalVCStorageTransport.scopedPush(source.getRepository(), approved, refs -> {
                    throw new IllegalStateException("Publication is closed");
                }, () -> {
                    LocalVCStorageTransport.pushCommand(source).setRemote(approved.toString()).add("main").call();
                    return commit.name();
                })).isInstanceOf(IllegalStateException.class).hasMessage("Publication is closed");
                assertThat(bare.getRepository().resolve("refs/heads/main")).isNotEqualTo(commit.toObjectId());

                LocalVCStorageTransport.scopedPush(source.getRepository(), approved, refs -> {
                    published.incrementAndGet();
                    refs.run();
                }, () -> {
                    assertThatThrownBy(wrongDestination::openPush).isInstanceOf(TransportException.class).hasRootCauseInstanceOf(IllegalStateException.class);
                    source.fetch().setRemote(approved.toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/remotes/origin/main")).call();
                    var push = LocalVCStorageTransport.pushCommand(source).setRemote(approved.toString()).add("main").call().iterator().next();
                    assertThat(push.getRemoteUpdate("refs/heads/main").getStatus()).isEqualTo(RemoteRefUpdate.Status.OK);
                    return commit.name();
                });
                // Archiving before closing the failed transport proves it released its shared lease on the other repository.
                assertThat(storage.archiveIfIdle(new LocalVCRepositoryUri("https://example.org/git/PROJECT/project-solution.git"), () -> true)).isTrue();
                assertThat(other).doesNotExist();
                assertThat(published.get()).isOne();
                assertThat(bare.getRepository().resolve("refs/heads/main")).isEqualTo(commit.toObjectId());
            }
            finally {
                storage.stop();
            }
        }
    }

    @Test
    void failureOpeningAnArchivedFetchReleasesItsPinForRecovery(@TempDir Path root) throws Exception {
        Path live = Files.createDirectories(root.resolve("PROJECT")).resolve("project-user.git");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            var remote = LocalVCStorageTransport.uri(live);
            var invalid = new URIish(remote.toString().replace("project-user.git", "other-directory"));
            assertThatThrownBy(() -> Transport.open(invalid)).isInstanceOf(TransportException.class).hasMessageContaining("Invalid LocalVC repository path");
            FileUtils.writeStringToFile(RepositoryArchive.zipPath(live).toFile(), "incomplete archive", StandardCharsets.UTF_8);
            try (var transport = Transport.open(new URIish(remote.toString()))) {
                assertThatThrownBy(transport::openFetch).isInstanceOf(TransportException.class).hasMessageContaining("Could not fetch");
                Files.delete(RepositoryArchive.zipPath(live));
                try (var replacement = Git.init().setBare(true).setDirectory(live.toFile()).call()) {
                    assertThat(storage.archiveIfIdle(new LocalVCRepositoryUri("https://example.org/git/PROJECT/project-user.git"), () -> true)).isTrue();
                }
                try (var retry = transport.openFetch()) {
                    assertThat(retry.getRefs()).isEmpty();
                }
            }
        }
        finally {
            storage.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void aConnectionInitializationFailureClosesTheWorkersArchive(boolean push, @TempDir Path root) throws Exception {
        Path live = Files.createDirectories(root.resolve("PROJECT")).resolve("project-user.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        var closed = new CountDownLatch(1);
        try (var checkout = Git.init().setDirectory(root.resolve("checkout").toFile()).call();
                var transport = Transport.open(checkout.getRepository(), new URIish(LocalVCStorageTransport.uri(live).toString()));
                var files = mockStatic(RepositoryArchive.class, call -> {
                    if (call.getMethod().getName().equals("open") && call.getArguments().length == 1) {
                        return RepositoryArchive.open(live, closed::countDown);
                    }
                    return call.callRealMethod();
                })) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
            // JGit rejects the overflowing millisecond timeout in init(), before it takes ownership of the client pipes.
            transport.setTimeout(Integer.MAX_VALUE);
            assertThatThrownBy(() -> {
                if (push) {
                    transport.openPush().close();
                }
                else {
                    transport.openFetch().close();
                }
            }).isInstanceOf(TransportException.class).hasRootCauseInstanceOf(IllegalArgumentException.class);
            assertThat(closed.await(5, TimeUnit.SECONDS)).isTrue();
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void releasesBothPipeEndsWhenTheWorkerCannotRetainItsRepository(@TempDir Path root) throws Exception {
        var live = Files.createDirectories(root.resolve("PROJECT")).resolve("project-user.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        var closed = new AtomicInteger();
        try (var transport = Transport.open(new URIish(LocalVCStorageTransport.uri(live).toString())); var archives = mockStatic(RepositoryArchive.class, call -> {
            if (call.getMethod().getName().equals("open") && call.getArguments().length == 1) {
                var snapshot = spy(RepositoryArchive.open(live, closed::incrementAndGet));
                doCallRealMethod().doThrow(new IllegalStateException("cannot retain worker handle")).when(snapshot).incrementOpen();
                return snapshot;
            }
            return call.callRealMethod();
        })) {
            try (var inputs = mockConstruction(PipedInputStream.class); var outputs = mockConstruction(PipedOutputStream.class)) {
                assertThatThrownBy(transport::openFetch).isInstanceOf(TransportException.class).hasRootCauseMessage("cannot retain worker handle");
                assertThat(inputs.constructed()).hasSize(2);
                assertThat(outputs.constructed()).hasSize(2);
                for (var input : inputs.constructed()) {
                    verify(input).close();
                }
                for (var output : outputs.constructed()) {
                    verify(output).close();
                }
            }
            assertThat(closed.get()).isOne();
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void failureReleasingAdmissionClosesTheOpenedArchive(@TempDir Path root) throws Exception {
        var live = root.resolve("handoff.git");
        Git.init().setDirectory(live.toFile()).setBare(true).call().close();
        assertThat(RepositoryArchive.archive(live)).isTrue();
        var closed = new AtomicInteger();
        RepositoryStorageLocks.Lease failingLease = () -> {
            throw new IllegalStateException("pin release failed");
        };
        try (var files = mockStatic(RepositoryArchive.class, call -> {
            if (call.getMethod().getName().equals("open") && call.getArguments().length == 1) {
                return RepositoryArchive.open(live, closed::incrementAndGet);
            }
            return call.callRealMethod();
        }); var admission = mockStatic(LocalVCRepositoryStorageService.class, call -> {
            if (call.getMethod().getName().equals("admit")) {
                return failingLease;
            }
            return call.callRealMethod();
        })) {
            assertThatThrownBy(() -> LocalVCRepositoryStorageService.openRead(live)).isInstanceOf(IllegalStateException.class).hasMessage("pin release failed");
            assertThat(closed.get()).isOne();
        }
    }

    @Test
    void internalCloneAndFetchReadTheArchiveAndSubsequentPushRestoresIt(@TempDir Path root) throws Exception {
        Path live = Files.createDirectory(root.resolve("PROJECT")).resolve("project-user.git");
        try (var source = Git.init().setDirectory(root.resolve("source").toFile()).setInitialBranch("main").call();
                var bare = Git.init().setBare(true).setInitialBranch("main").setDirectory(live.toFile()).call()) {
            GitService.commit(source).setAllowEmpty(true).setMessage("before archival").setAuthor("Student", "s@example.org").setCommitter("Student", "s@example.org").call();
            source.push().setRemote(live.toUri().toString()).add("main").call();
        }
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            var uri = new LocalVCRepositoryUri("https://example.org/git/PROJECT/project-user.git");
            assertThat(storage.archiveIfIdle(uri, () -> true)).isTrue();
            // The default repository root starts with "./". The generated transport URI must still identify its canonical path.
            String remote = LocalVCStorageTransport.uri(root.resolve(".").resolve(root.relativize(live))).toString();
            assertThat(Git.lsRemoteRepository().setRemote(remote).call()).anyMatch(ref -> ref.getName().equals("refs/heads/main"));
            try (var clone = Git.cloneRepository().setURI(remote).setDirectory(root.resolve("clone").toFile()).call()) {
                assertThat(clone.log().call().iterator().next().getFullMessage()).isEqualTo("before archival");
                clone.fetch().call();
                assertThat(clone.push().add("main").call().iterator().next().getRemoteUpdate("refs/heads/main").getStatus()).isEqualTo(RemoteRefUpdate.Status.UP_TO_DATE);
                assertThat(live).doesNotExist();
                var commit = GitService.commit(clone).setAllowEmpty(true).setMessage("after extension").setAuthor("Student", "s@example.org")
                        .setCommitter("Student", "s@example.org").call();
                var result = clone.push().add("main").call().iterator().next();
                assertThat(result.getRemoteUpdate("refs/heads/main").getStatus()).isEqualTo(RemoteRefUpdate.Status.OK);
                assertThat(RepositoryArchive.zipPath(live)).doesNotExist();
                try (var restored = Git.open(live.toFile())) {
                    assertThat(restored.getRepository().resolve("HEAD")).isEqualTo(commit.toObjectId());
                }
            }
        }
        finally {
            storage.stop();
        }
    }
}
