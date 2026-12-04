package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand.ResetType;
import org.eclipse.jgit.transport.RefSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.programming.domain.FileType;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.exception.GitException;
import de.tum.cit.aet.artemis.programming.service.RepositoryService;

class ArchivedEditorReadTest {

    private static GitService editorAccess(Path root) {
        var gitService = new GitService();
        ReflectionTestUtils.setField(gitService, "localVCBasePath", root);
        ReflectionTestUtils.setField(gitService, "repoClonePath", root.resolve("editor"));
        ReflectionTestUtils.setField(gitService, "defaultBranch", "main");
        return gitService;
    }

    @Test
    void anUnbornArchivedRepositoryShowsAnEmptyEditorWithoutCreatingACheckout(@TempDir Path root) throws Exception {
        var uri = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-student.git");
        var bare = uri.getLocalRepositoryPath(root);
        Git.init().setDirectory(bare.toFile()).setBare(true).setInitialBranch("main").call().close();
        var gitService = editorAccess(root);
        var bareGit = new BareGitRepositoryService();
        ReflectionTestUtils.setField(bareGit, "localVCBasePath", root);
        var service = new RepositoryService(gitService, bareGit, Optional.empty());
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            assertThat(storage.archiveIfIdle(uri, () -> true)).isTrue();
            try (var view = gitService.openEditorRead(uri, () -> {
                throw new AssertionError("Reading an empty archive attempted checkout");
            })) {
                assertThat(service.listCommittedFiles(view.repository())).isEmpty();
                assertThat(service.readCommittedEditorContent(view.repository(), false)).isEmpty();
                assertThatThrownBy(() -> service.readCommittedFile(view.repository(), "answer.txt")).isInstanceOf(FileNotFoundException.class);
            }
            var selected = service.getCommittedContentOfPaths(uri, Set.of("answer.txt"));
            assertThat(selected.files()).isEmpty();
            assertThat(selected.omitted()).isEmpty();
            assertThat(service.getContextFilesContentFromBareRepositoryForLastCommit(uri, null, 1024)).isEmpty();
            assertThat(gitService.getDefaultLocalCheckOutPathOfRepo(uri)).doesNotExist();
            assertThat(bare).doesNotExist();
            assertThat(RepositoryArchive.zipPath(bare)).isRegularFile();
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void statusOfAnUnreadableArchiveFailsWithoutCreatingACheckout(@TempDir Path root) throws Exception {
        var uri = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-student.git");
        var bare = uri.getLocalRepositoryPath(root);
        var zip = RepositoryArchive.zipPath(bare);
        Files.createDirectories(zip.getParent());
        FileUtils.writeStringToFile(zip.toFile(), "incomplete ZIP", StandardCharsets.UTF_8);
        var gitService = editorAccess(root);
        var service = new RepositoryService(gitService, null, Optional.empty());
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            assertThatThrownBy(() -> service.isWorkingCopyClean(uri, "main")).isInstanceOf(GitException.class).hasCauseInstanceOf(IOException.class);
            assertThat(gitService.getDefaultLocalCheckOutPathOfRepo(uri)).doesNotExist();
            assertThat(bare).doesNotExist();
            assertThat(zip).hasContent("incomplete ZIP");
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void readsCommittedEditorContentWithoutCheckoutAndPreservesUnpublishedWork(@TempDir Path root) throws Exception {
        var uri = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-student.git");
        Path bare = uri.getLocalRepositoryPath(root);
        var gitService = editorAccess(root);
        var service = new RepositoryService(gitService, null, Optional.empty());
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            Path editor = gitService.getDefaultLocalCheckOutPathOfRepo(uri);
            Path original = root.resolve("source");
            try (var git = Git.init().setDirectory(original.toFile()).setInitialBranch("main").call();
                    var remote = Git.init().setBare(true).setDirectory(bare.toFile()).setInitialBranch("main").call()) {
                Files.createDirectories(original.resolve("src"));
                FileUtils.writeStringToFile(original.resolve("src/file").toFile(), "first version", StandardCharsets.UTF_8);
                FileUtils.writeByteArrayToFile(original.resolve("binary").toFile(), new byte[] { (byte) 0xff });
                FileUtils.writeStringToFile(original.resolve("example.sh").toFile(), "echo test", StandardCharsets.UTF_8);
                git.add().addFilepattern(".").call();
                GitService.commit(git).setMessage("initial").setAuthor("Author", "a@example.org").setCommitter("Author", "a@example.org").call();
                FileUtils.writeStringToFile(original.resolve("src/file").toFile(), "committed", StandardCharsets.UTF_8);
                GitService.commit(git).setAll(true).setMessage("update").setAuthor("Author", "a@example.org").setCommitter("Author", "a@example.org").call();
                git.push().setRemote(bare.toUri().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main")).call();
            }

            assertThat(storage.archiveIfIdle(uri, () -> true)).isTrue();
            assertThat(storage.archiveIfIdle(uri, () -> {
                throw new AssertionError("Cold repository triggered an eligibility lookup");
            })).isFalse();
            GitService.EditorCheckout forbidCheckout = () -> {
                throw new AssertionError("Historical read attempted checkout");
            };
            try (var view = gitService.openEditorRead(uri, forbidCheckout)) {
                assertThat(view.retainedLocalChanges()).isFalse();
                assertThat(service.listCommittedFiles(view.repository())).containsEntry("src", FileType.FOLDER).containsEntry("src/file", FileType.FILE);
                assertThat(service.readCommittedFile(view.repository(), "src/file").getBody()).asString().isEqualTo("committed");
                assertThat(service.readCommittedEditorContent(view.repository(), false)).containsEntry("example.sh", "echo test").doesNotContainKey("binary");
                assertThat(service.readCommittedEditorContent(view.repository(), true)).containsOnlyKeys("src/file");
            }
            assertThat(service.isWorkingCopyClean(uri, "main")).isTrue();
            assertThat(editor).doesNotExist();

            Files.createDirectories(editor);
            try (var view = gitService.openEditorRead(uri, forbidCheckout)) {
                assertThat(RepositoryArchive.isArchived(view.repository())).isTrue();
                assertThat(service.listCommittedFiles(view.repository())).containsKey("src/file");
            }
            assertThat(editor).isEmptyDirectory();
            Files.delete(editor);
            TempFileUtilService.publishAtomically(original, editor);
            try (var git = Git.open(editor.toFile())) {
                var published = git.getRepository().resolve("HEAD");
                try (var view = gitService.openEditorRead(uri, forbidCheckout)) {
                    assertThat(view.retainedLocalChanges()).isFalse();
                    assertThat(RepositoryArchive.isArchived(view.repository())).isTrue();
                }
                git.reset().setMode(ResetType.HARD).setRef("HEAD^").call();
                try (var view = gitService.openEditorRead(uri, forbidCheckout)) {
                    assertThat(view.retainedLocalChanges()).isFalse();
                    assertThat(service.readCommittedFile(view.repository(), "src/file").getBody()).asString().isEqualTo("committed");
                }
                assertThat(Files.readString(editor.resolve("src/file"))).isEqualTo("first version");
                git.reset().setMode(ResetType.HARD).setRef(published.name()).call();
            }
            FileUtils.writeStringToFile(editor.resolve("src/file").toFile(), "owner's work", StandardCharsets.UTF_8);
            try (var view = gitService.openEditorRead(uri, forbidCheckout); var archive = RepositoryArchive.open(bare)) {
                assertThat(view.retainedLocalChanges()).isTrue();
                assertThat(service.getFilesContentFromWorkingCopy((Repository) view.repository(), false)).containsEntry("src/file", "owner's work");
                assertThat(service.compareEditorFiles(view.repository(), archive)).containsEntry("src/file", true).containsEntry("binary", false);
            }
            try (var git = Git.open(editor.toFile())) {
                git.add().addFilepattern(".").call();
                GitService.commit(git).setMessage("unpublished").setAuthor("Author", "a@example.org").setCommitter("Author", "a@example.org").call();
            }
            assertThat(service.isWorkingCopyClean(uri, "main")).isFalse();
            assertThat(bare).doesNotExist();
            assertThat(RepositoryArchive.zipPath(bare)).isRegularFile();
            try (var view = gitService.openEditorRead(uri, forbidCheckout)) {
                var workingCopy = (Repository) view.repository();
                assertThatThrownBy(() -> service.createFile(workingCopy, "src/file", new ByteArrayInputStream(new byte[0]))).isInstanceOf(IllegalArgumentException.class);
                var oversized = new byte[Math.toIntExact(LocalVCReceivePackLimits.MAX_BLOB_SIZE_BYTES + 1)];
                assertThatThrownBy(() -> service.createFile(workingCopy, "src/oversized", new ByteArrayInputStream(oversized))).isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("size limit");
                assertThat(editor.resolve("src/oversized")).doesNotExist();
                assertThat(editor.resolve("src/file")).hasContent("owner's work");
                assertThat(bare).doesNotExist();
                assertThat(RepositoryArchive.zipPath(bare)).isRegularFile();
                service.createFile(workingCopy, "src/new-file", new ByteArrayInputStream(new byte[] { 42 }));
            }
            assertThat(bare.resolve("HEAD")).isRegularFile();
            assertThat(RepositoryArchive.zipPath(bare)).doesNotExist();
            assertThat(Files.readAllBytes(editor.resolve("src/new-file"))).containsExactly(42);
        }
        finally {
            storage.stop();
        }
    }
}
