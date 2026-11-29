package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalVCStorageTransportTest {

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
