package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.RefSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;

class EditorRepositoryResetTest {

    @TempDir
    Path root;

    private final GitService gitService = new GitService();

    private final BareGitRepositoryService bareGit = new BareGitRepositoryService();

    private LocalVCRepositoryUri target;

    @BeforeEach
    void configure() throws Exception {
        target = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-student.git");
        ReflectionTestUtils.setField(bareGit, "localVCBasePath", root);
        ReflectionTestUtils.setField(bareGit, "defaultBranch", "main");
        ReflectionTestUtils.setField(gitService, "localVCBasePath", root);
        ReflectionTestUtils.setField(gitService, "repoClonePath", root.resolve("editor"));
        ReflectionTestUtils.setField(gitService, "defaultBranch", "main");
        ReflectionTestUtils.setField(gitService, "artemisGitName", "Artemis");
        ReflectionTestUtils.setField(gitService, "artemisGitEmail", "artemis@example.test");
    }

    private ObjectId seed(LocalVCRepositoryUri uri, String file) throws Exception {
        var bare = uri.getLocalRepositoryPath(root);
        try (var remote = Git.init().setBare(true).setDirectory(bare.toFile()).setInitialBranch("main").call();
                var work = Git.init().setDirectory(root.resolve(file).toFile()).setInitialBranch("main").call()) {
            FileUtils.writeStringToFile(work.getRepository().getWorkTree().toPath().resolve(file).toFile(), "published", StandardCharsets.UTF_8);
            work.add().addFilepattern(".").call();
            var tip = GitService.commit(work).setMessage("published").setAuthor("Student", "student@example.test").setCommitter("Student", "student@example.test").call();
            work.push().setRemote(bare.toUri().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main")).call();
            return tip.copy();
        }
    }

    @Test
    void resetFromArchivedGradedParticipationStagesThePublishedTreeIncludingIgnoredFiles() throws Exception {
        var graded = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-graded.git");
        seed(graded, "graded.txt");
        seed(target, "practice.txt");
        String ignore = "historical.c\n";
        ObjectId publishedTree;
        ObjectId previousPracticeHead;
        try (var source = Git.open(root.resolve("graded.txt").toFile()); var practice = Git.open(root.resolve("practice.txt").toFile())) {
            var historical = root.resolve("graded.txt/historical.c");
            FileUtils.writeStringToFile(historical.toFile(), "recorded in Git", StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(historical, PosixFilePermissions.fromString("rwxr-xr-x"));
            source.add().addFilepattern("historical.c").call();
            FileUtils.writeStringToFile(root.resolve("graded.txt/.gitignore").toFile(), ignore + "graded-only\n", StandardCharsets.UTF_8);
            source.add().addFilepattern(".gitignore").call();
            var gradedCommit = GitService.commit(source).setMessage("submitted work").setAuthor("Student", "student@example.test").setCommitter("Student", "student@example.test")
                    .call();
            source.push().setRemote(graded.getLocalRepositoryPath(root).toUri().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main")).call();
            publishedTree = gradedCommit.getTree().copy();

            FileUtils.writeStringToFile(root.resolve("practice.txt/.gitignore").toFile(), ignore, StandardCharsets.UTF_8);
            practice.add().addFilepattern(".gitignore").call();
            previousPracticeHead = GitService.commit(practice).setMessage("practice setup").setAuthor("Student", "student@example.test")
                    .setCommitter("Student", "student@example.test").call().copy();
            practice.push().setRemote(target.getLocalRepositoryPath(root).toUri().toString()).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main")).call();
        }

        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            try (var editor = gitService.getOrCheckoutRepository(graded, false, true)) {
                FileUtils.writeStringToFile(editor.getLocalPath().resolve("graded.txt").toFile(), "unpublished edit", StandardCharsets.UTF_8);
                FileUtils.writeStringToFile(editor.getLocalPath().resolve("private-notes").toFile(), "untracked", StandardCharsets.UTF_8);
            }
            assertThat(storage.archiveIfIdle(graded, () -> true)).isTrue();
            var service = new ProgrammingExerciseParticipationService(null, null, null, null, gitService, bareGit, Optional.empty(), null, null, null);
            service.resetRepository(target, graded, Runnable::run);

            try (var remote = bareGit.getBareRepository(target, false); var walk = new RevWalk(remote)) {
                var reset = walk.parseCommit(remote.resolve("HEAD"));
                assertThat(remote.resolve("HEAD:historical.c")).as("the source tracked the currently ignored file").isNotNull();
                assertThat(reset.getTree().copy()).isEqualTo(publishedTree);
                assertThat(reset.getParentCount()).isOne();
                assertThat(reset.getParent(0).copy()).isEqualTo(previousPracticeHead);
            }
            var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
            assertThat(editor.resolve("historical.c")).hasContent("recorded in Git");
            assertThat(Files.isExecutable(editor.resolve("historical.c"))).isTrue();
            assertThat(editor.resolve("graded.txt")).hasContent("published");
            assertThat(editor.resolve("private-notes")).doesNotExist();
            assertThat(gitService.getDefaultLocalCheckOutPathOfRepo(graded).resolve("graded.txt")).hasContent("unpublished edit");
            assertThat(RepositoryArchive.zipPath(graded.getLocalRepositoryPath(root))).isRegularFile();
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void resettingFromAnUnbornSourceCommitsAnEmptyTreeOnTheTargetHistory() throws Exception {
        var source = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-template.git");
        Git.init().setBare(true).setDirectory(source.getLocalRepositoryPath(root).toFile()).setInitialBranch("main").call().close();
        var prior = seed(target, "practice.txt");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            var service = new ProgrammingExerciseParticipationService(null, null, null, null, gitService, bareGit, Optional.empty(), null, null, null);
            service.resetRepository(target, source, Runnable::run);
            try (var remote = bareGit.getBareRepository(target, false); var walk = new RevWalk(remote)) {
                var reset = walk.parseCommit(remote.resolve("HEAD"));
                assertThat(reset.getParent(0).copy()).isEqualTo(prior);
                assertThat(remote.open(reset.getTree()).getSize()).isZero();
            }
        }
        finally {
            storage.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void deniedResetPreservesLocalCommitWorkingTreeAndIndexThenAnAuthorizedRetryPublishes(boolean archived) throws Exception {
        var source = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-template.git");
        seed(source, "template.txt");
        var published = seed(target, "work.txt");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
            var tracked = editor.resolve("work.txt");
            ObjectId local;
            try (var checkout = gitService.getOrCheckoutRepository(target, false, true); var git = new Git(checkout)) {
                FileUtils.writeStringToFile(tracked.toFile(), "unpublished commit", StandardCharsets.UTF_8);
                local = GitService.commit(git).setAll(true).setMessage("local only").setAuthor("Student", "student@example.test").setCommitter("Student", "student@example.test")
                        .call().copy();
                FileUtils.writeStringToFile(tracked.toFile(), "staged edit", StandardCharsets.UTF_8);
                git.add().addFilepattern("work.txt").call();
                FileUtils.writeStringToFile(tracked.toFile(), "unstaged edit", StandardCharsets.UTF_8);
                FileUtils.writeStringToFile(editor.resolve("notes.txt").toFile(), "untracked notes", StandardCharsets.UTF_8);
            }
            var bare = target.getLocalRepositoryPath(root);
            if (archived) {
                assertThat(storage.archiveIfIdle(target, () -> true)).isTrue();
            }
            var index = editor.resolve(".git/index");
            var staged = Files.readAllBytes(index);
            var service = new ProgrammingExerciseParticipationService(null, null, null, null, gitService, bareGit, Optional.empty(), null, null, null);
            var denial = new AccessForbiddenException("Reset deadline passed");
            assertThatThrownBy(() -> service.resetRepository(target, source, refs -> {
                throw denial;
            })).isSameAs(denial);

            assertThat(tracked).hasContent("unstaged edit");
            assertThat(editor.resolve("notes.txt")).hasContent("untracked notes");
            assertThat(editor.resolve("template.txt")).doesNotExist();
            assertThat(Files.readAllBytes(index)).isEqualTo(staged);
            try (var current = Git.open(editor.toFile()); var destination = LocalVCRepositoryStorageService.openRead(bare)) {
                assertThat(current.getRepository().resolve("HEAD")).isEqualTo(local);
                var indexBlob = current.getRepository().readDirCache().getEntry("work.txt").getObjectId();
                assertThat(current.getRepository().open(indexBlob).getBytes()).asString().isEqualTo("staged edit");
                assertThat(destination.resolve("HEAD")).isEqualTo(published);
                assertThat(RepositoryArchive.isArchived(destination)).isEqualTo(archived);
            }

            service.resetRepository(target, source, Runnable::run);
            assertThat(editor.resolve("template.txt")).hasContent("published");
            assertThat(tracked).doesNotExist();
            assertThat(editor.resolve("notes.txt")).doesNotExist();
            try (var current = Git.open(editor.toFile()); var destination = LocalVCRepositoryStorageService.openRead(bare)) {
                assertThat(current.log().setMaxCount(1).call().iterator().next().getShortMessage()).isEqualTo("Reset Exercise");
                assertThat(destination.resolve("HEAD")).isEqualTo(current.getRepository().resolve("HEAD"));
            }
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void aConflictingRemotePushKeepsTheEditorWhenItsCandidateIsRejected() throws Exception {
        seed(target, "work.txt");
        var bare = target.getLocalRepositoryPath(root);
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
                FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "unpublished", StandardCharsets.UTF_8);
            }
            try (var other = Git.cloneRepository().setURI(bare.toUri().toString()).setDirectory(root.resolve("other").toFile()).call()) {
                FileUtils.writeStringToFile(root.resolve("other/work.txt").toFile(), "concurrent push", StandardCharsets.UTF_8);
                var concurrent = GitService.commit(other).setAll(true).setMessage("other client").setAuthor("Student", "student@example.test")
                        .setCommitter("Student", "student@example.test").call();
                assertThatThrownBy(() -> gitService.replaceWorkingCopyContent(target, candidate -> {
                    other.push().call();
                    FileUtils.writeStringToFile(candidate.getLocalPath().resolve("work.txt").toFile(), "candidate", StandardCharsets.UTF_8);
                    gitService.stageAllChanges(candidate);
                    WorkingCopyCommit.pushWithPublicationGuard(gitService, candidate, Runnable::run, () -> gitService.commitAndPush(candidate, "reset", true, null));
                })).isInstanceOf(TransportException.class);
                try (var destination = LocalVCRepositoryStorageService.openRead(bare)) {
                    assertThat(destination.resolve("HEAD")).isEqualTo(concurrent.copy());
                }
            }
            assertThat(editor.resolve("work.txt")).hasContent("published");
            assertThat(editor.resolve("draft")).hasContent("unpublished");
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void theNextCheckoutInstallsTheApprovedCandidateAfterAnInterruptedReset() throws Exception {
        seed(target, "work.txt");
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
            FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "unpublished", StandardCharsets.UTF_8);
        }
        var staging = Files.createDirectory(editor.resolveSibling("." + editor.getFileName() + ".reset"));
        var candidate = staging.resolve("checkout");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            String accepted;
            try (var checkout = gitService.getOrCheckoutRepository(target, target, candidate, false, "main", true)) {
                FileUtils.writeStringToFile(candidate.resolve("work.txt").toFile(), "approved", StandardCharsets.UTF_8);
                gitService.stageAllChanges(checkout);
                accepted = WorkingCopyCommit.pushWithPublicationGuard(gitService, checkout, Runnable::run, () -> gitService.commitAndPush(checkout, "reset", true, null));
            }
            FileUtil.publishAtomically(editor, staging.resolve("previous"));
            try (var recovered = gitService.getOrCheckoutRepository(target, false, false)) {
                assertThat(recovered.resolve("HEAD").name()).isEqualTo(accepted);
                assertThat(recovered.getLocalPath().resolve("work.txt")).hasContent("approved");
                assertThat(recovered.getLocalPath().resolve("draft")).doesNotExist();
            }
            assertThat(candidate).doesNotExist();
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void aMissingCandidateAfterRemoteAcceptanceLeavesTheAcceptedResetAvailableToCallers() throws Exception {
        var source = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-template.git");
        seed(source, "template.txt");
        seed(target, "work.txt");
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
                FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "unpublished", StandardCharsets.UTF_8);
            }
            // Move only the candidate after the real receive-pack has accepted the reset and the push has returned.
            var git = spy(gitService);
            doAnswer(call -> {
                Object accepted = call.callRealMethod();
                var candidate = call.<Repository>getArgument(0);
                FileUtil.publishAtomically(candidate.getLocalPath(), root.resolve("unavailable-candidate"));
                return accepted;
            }).when(git).commitAndPush(any(), anyString(), eq(true), isNull());
            var service = new ProgrammingExerciseParticipationService(null, null, null, null, git, bareGit, Optional.empty(), null, null, null);
            service.resetRepository(target, source, Runnable::run);

            try (var destination = LocalVCRepositoryStorageService.openRead(target.getLocalRepositoryPath(root));
                    var checkout = git.getOrCheckoutRepository(target, false, false)) {
                assertThat(destination.resolve("HEAD:template.txt")).isNotNull();
                assertThat(checkout.resolve("HEAD")).isEqualTo(destination.resolve("HEAD"));
                assertThat(editor.resolve("template.txt")).hasContent("published");
                assertThat(editor.resolve("draft")).doesNotExist();
                assertThat(editor.resolve("work.txt")).doesNotExist();
            }
        }
        finally {
            storage.stop();
        }
    }
}
