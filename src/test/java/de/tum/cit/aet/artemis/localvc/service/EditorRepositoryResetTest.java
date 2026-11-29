package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.RefSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    void resetRetainsExplicitEmptySubtreesWhichCannotBeStagedInTheIndex() throws Exception {
        var source = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-template.git");
        seed(source, "source.txt");
        seed(target, "practice.txt");
        ObjectId expected;
        try (var remote = bareGit.getBareRepository(source, false); var objects = remote.newObjectInserter()) {
            var nested = new org.eclipse.jgit.lib.TreeFormatter();
            nested.append("answer.txt", org.eclipse.jgit.lib.FileMode.REGULAR_FILE, remote.resolve("HEAD:source.txt"));
            var tree = new org.eclipse.jgit.lib.TreeFormatter();
            tree.append("empty", org.eclipse.jgit.lib.FileMode.TREE, objects.insert(new org.eclipse.jgit.lib.TreeFormatter()));
            tree.append("nested", org.eclipse.jgit.lib.FileMode.TREE, objects.insert(nested));
            expected = objects.insert(tree);
            var commit = new org.eclipse.jgit.lib.CommitBuilder();
            commit.setTreeId(expected);
            commit.setParentId(remote.resolve("HEAD"));
            commit.setMessage("tree with an explicit empty subtree");
            commit.setAuthor(gitService.getPlaceholderIdentity());
            commit.setCommitter(commit.getAuthor());
            var ref = remote.updateRef("HEAD");
            ref.setNewObjectId(objects.insert(commit));
            objects.flush();
            assertThat(ref.update()).isEqualTo(org.eclipse.jgit.lib.RefUpdate.Result.FAST_FORWARD);
        }
        var service = new ProgrammingExerciseParticipationService(null, null, null, null, gitService, bareGit, Optional.empty(), null, null, null);
        service.resetRepository(target, source, Runnable::run);
        try (var remote = bareGit.getBareRepository(target, false)) {
            assertThat(remote.resolve("HEAD^{tree}")).isEqualTo(expected);
            assertThat(remote.resolve("HEAD:nested/answer.txt")).isNotNull();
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

    @ParameterizedTest
    @CsvSource({ "false,false", "false,true", "true,false", "true,true" })
    void interruptedResetWithOriginalEditorPresentRecoversAcceptedRef(boolean archived, boolean acknowledged) throws Exception {
        var source = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-template.git");
        seed(source, "template.txt");
        seed(target, "work.txt");
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        var staging = editor.resolveSibling("." + editor.getFileName() + ".reset");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
                FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "unpublished", StandardCharsets.UTF_8);
            }
            var service = new ProgrammingExerciseParticipationService(null, null, null, null, gitService, bareGit, Optional.empty(), null, null, null);
            Path failedMove = acknowledged ? editor : staging.resolve("pending");
            try (var disk = mockStatic(FileUtil.class, invocation -> {
                if (invocation.getMethod().getName().equals("publishAtomically") && failedMove.equals(invocation.getArgument(0))) {
                    throw new IOException("Interrupted editor cutover");
                }
                return invocation.callRealMethod();
            })) {
                service.resetRepository(target, source, Runnable::run);
            }
            assertThat(editor.resolve("draft")).hasContent("unpublished");
            assertThat(staging.resolve(acknowledged ? "accepted" : "pending")).isRegularFile();
            if (archived) {
                assertThat(storage.archiveIfIdle(target, () -> true)).isTrue();
                try (var view = gitService.openEditorRead(target, () -> {
                    throw new AssertionError("Cold read cloned a checkout");
                })) {
                    assertThat(view.retainedLocalChanges()).isFalse();
                    assertThat(view.repository().resolve("HEAD:template.txt")).isNotNull();
                }
                assertThat(target.getLocalRepositoryPath(root)).doesNotExist();
            }
            try (var recovered = gitService.getOrCheckoutRepository(target, false, false);
                    var remote = LocalVCRepositoryStorageService.openRead(target.getLocalRepositoryPath(root))) {
                assertThat(recovered.resolve("HEAD")).isEqualTo(remote.resolve("HEAD"));
                assertThat(editor.resolve("template.txt")).hasContent("published");
                assertThat(editor.resolve("draft")).doesNotExist();
                assertThat(staging).doesNotExist();
            }
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void aFailedIntentWriteKeepsTheResetOutOfTheRemoteAndPreservesTheDraft() throws Exception {
        var original = seed(target, "work.txt");
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        var staging = editor.resolveSibling("." + editor.getFileName() + ".reset");
        try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
            FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "unpublished", StandardCharsets.UTF_8);
        }
        try (var disk = mockStatic(RepositoryArchive.class, call -> {
            if (call.getMethod().getName().equals("force") && staging.resolve("writing").equals(call.getArgument(0))) {
                throw new IOException("Cannot persist reset intent");
            }
            return call.callRealMethod();
        })) {
            assertThatThrownBy(() -> gitService.replaceWorkingCopyContent(target, candidate -> gitService.commitAndPush(candidate, "reset", true, null)))
                    .isInstanceOf(IOException.class).hasMessage("Cannot persist reset intent");
        }
        try (var remote = LocalVCRepositoryStorageService.openRead(target.getLocalRepositoryPath(root))) {
            assertThat(remote.resolve("HEAD")).isEqualTo(original);
        }
        assertThat(editor.resolve("draft")).hasContent("unpublished");
        assertThat(staging).doesNotExist();
    }

    @ParameterizedTest
    @CsvSource({ "false, false", "true, false", "false, true" })
    void aLostPublicationReplyIsReconciledWhenTheRemoteBecomesReadable(boolean brieflyUnavailable, boolean installFails) throws Exception {
        var original = seed(target, "work.txt");
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        var staging = editor.resolveSibling("." + editor.getFileName() + ".reset");
        var live = target.getLocalRepositoryPath(root);
        var transition = live.resolveSibling(live.getFileName() + ".archive-transition");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
                FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "unpublished", StandardCharsets.UTF_8);
            }
            WorkingCopyReplacement publish = candidate -> {
                gitService.commitAndPush(candidate, "accepted despite lost reply", true, null);
                if (brieflyUnavailable) {
                    try (var ignored = LocalVCRepositoryStorageService.transition(live)) {
                        FileUtils.writeStringToFile(transition.toFile(), "unavailable", StandardCharsets.UTF_8);
                    }
                }
                throw new IOException("Reply lost after updating the ref");
            };
            if (brieflyUnavailable) {
                assertThatThrownBy(() -> gitService.replaceWorkingCopyContent(target, publish)).isInstanceOf(IOException.class).hasMessage("Reply lost after updating the ref");
                assertThat(staging.resolve("pending")).isRegularFile();
                assertThat(editor.resolve("draft")).hasContent("unpublished");
                Files.delete(transition);
            }
            else {
                try (var disk = mockStatic(FileUtil.class, call -> {
                    if (installFails && call.getMethod().getName().equals("publishAtomically") && editor.equals(call.getArgument(0))) {
                        throw new IOException("Could not retire the old editor");
                    }
                    return call.callRealMethod();
                })) {
                    gitService.replaceWorkingCopyContent(target, publish);
                }
                if (installFails) {
                    assertThat(staging.resolve("accepted")).isRegularFile();
                    assertThat(editor.resolve("draft")).hasContent("unpublished");
                }
            }
            try (var view = gitService.openEditorRead(target, () -> gitService.getOrCheckoutRepository(target, false, false));
                    var remote = LocalVCRepositoryStorageService.openRead(live)) {
                assertThat(remote.resolve("HEAD")).isNotEqualTo(original);
                assertThat(view.repository().resolve("HEAD")).isEqualTo(remote.resolve("HEAD"));
            }
            assertThat(editor.resolve("draft")).doesNotExist();
            assertThat(staging).doesNotExist();
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void anUnreadableResetDecisionLeavesTheOriginalCheckoutIntact() throws Exception {
        seed(target, "work.txt");
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
            FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "unpublished", StandardCharsets.UTF_8);
        }
        var staging = Files.createDirectory(editor.resolveSibling("." + editor.getFileName() + ".reset"));
        FileUtils.writeStringToFile(staging.resolve("pending").toFile(), "truncated", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> gitService.getOrCheckoutRepository(target, false, false)).hasRootCauseInstanceOf(IOException.class);
        assertThat(editor.resolve("draft")).hasContent("unpublished");
        assertThat(staging.resolve("pending")).hasContent("truncated");
    }

    @Test
    void uncertainRejectedResetPreservesTheOriginalEditorAfterRestart() throws Exception {
        var original = seed(target, "work.txt");
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        var staging = editor.resolveSibling("." + editor.getFileName() + ".reset");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
                FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "unpublished", StandardCharsets.UTF_8);
            }
            assertThat(storage.archiveIfIdle(target, () -> true)).isTrue();
            assertThatThrownBy(() -> gitService.replaceWorkingCopyContent(target, candidate -> {
                try {
                    WorkingCopyCommit.pushWithPublicationGuard(gitService, candidate, refs -> {
                        throw new AccessForbiddenException();
                    }, () -> gitService.commitAndPush(candidate, "rejected", true, null));
                }
                catch (AccessForbiddenException e) {
                    // A process can stop before rejection cleanup sees the result.
                    throw new AssertionError("Interrupted after rejection", e);
                }
            })).isInstanceOf(AssertionError.class).hasMessage("Interrupted after rejection");
            assertThat(staging.resolve("pending")).isRegularFile();
            assertThat(RepositoryArchive.zipPath(target.getLocalRepositoryPath(root))).isRegularFile();
            try (var view = gitService.openEditorRead(target, () -> {
                throw new AssertionError("Cold read cloned a checkout");
            })) {
                assertThat(view.retainedLocalChanges()).isTrue();
                assertThat(view.repository().resolve("HEAD")).isEqualTo(original);
                assertThat(editor.resolve("draft")).hasContent("unpublished");
            }
            assertThat(staging).doesNotExist();
        }
        finally {
            storage.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void aCleanCheckoutOfAFetchedCommitShowsTheRewoundArchive(boolean pruneOldCommit) throws Exception {
        var original = seed(target, "work.txt");
        Path live = target.getLocalRepositoryPath(root);
        ObjectId fetched;
        try (var bare = Git.open(live.toFile()); var walk = new RevWalk(bare.getRepository()); var insert = bare.getRepository().newObjectInserter()) {
            var next = new CommitBuilder();
            next.setParentId(original);
            next.setTreeId(walk.parseCommit(original).getTree());
            next.setAuthor(new PersonIdent("Student", "student@example.test"));
            next.setCommitter(next.getAuthor());
            next.setMessage("Previously published");
            fetched = insert.insert(next);
            insert.flush();
            var advance = bare.getRepository().updateRef("refs/heads/main");
            advance.setNewObjectId(fetched);
            assertThat(advance.update()).isEqualTo(RefUpdate.Result.FAST_FORWARD);
        }
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            try (var checkout = gitService.getOrCheckoutRepository(target, false, true)) {
                assertThat(checkout.resolve("HEAD")).isEqualTo(fetched);
                assertThat(checkout.resolve("refs/remotes/origin/main")).isEqualTo(fetched);
            }
            try (var bare = Git.open(live.toFile())) {
                var rewind = bare.getRepository().updateRef("refs/heads/main");
                rewind.setExpectedOldObjectId(fetched);
                rewind.setNewObjectId(original);
                assertThat(rewind.forceUpdate()).isEqualTo(RefUpdate.Result.FORCED);
                if (pruneOldCommit) {
                    // Model GC removing the unreachable loose commit after the forced ref update.
                    Files.delete(live.resolve("objects").resolve(fetched.name().substring(0, 2)).resolve(fetched.name().substring(2)));
                }
            }
            assertThat(storage.archiveIfIdle(target, () -> true)).isTrue();
            try (var view = gitService.openEditorRead(target, () -> {
                throw new AssertionError("Cold read cloned a checkout");
            })) {
                assertThat(view.retainedLocalChanges()).isFalse();
                assertThat(view.repository().resolve("HEAD")).isEqualTo(original);
            }
        }
        finally {
            storage.stop();
        }
    }

    @Test
    void aTemporaryFetchFailurePreservesUnpublishedCommitIndexAndDrafts() throws Exception {
        seed(target, "work.txt");
        Path live = target.getLocalRepositoryPath(root);
        var editor = gitService.getDefaultLocalCheckOutPathOfRepo(target);
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            ObjectId unpublished;
            try (var repo = gitService.getOrCheckoutRepository(target, false, true); var git = new Git(repo)) {
                FileUtils.writeStringToFile(editor.resolve("work.txt").toFile(), "local commit", StandardCharsets.UTF_8);
                unpublished = GitService.commit(git).setAll(true).setMessage("unpublished").setAuthor("Student", "student@example.test").call().copy();
                FileUtils.writeStringToFile(editor.resolve("work.txt").toFile(), "staged", StandardCharsets.UTF_8);
                git.add().addFilepattern("work.txt").call();
                FileUtils.writeStringToFile(editor.resolve("work.txt").toFile(), "unstaged", StandardCharsets.UTF_8);
                FileUtils.writeStringToFile(editor.resolve("draft").toFile(), "draft", StandardCharsets.UTF_8);
            }
            var journal = live.resolveSibling(live.getFileName() + ".archive-transition");
            try (var ignored = LocalVCRepositoryStorageService.transition(live)) {
                FileUtils.writeStringToFile(journal.toFile(), "temporarily unavailable storage", StandardCharsets.UTF_8);
            }
            assertThatThrownBy(() -> gitService.getOrCheckoutRepository(target, true, true)).hasCauseInstanceOf(org.eclipse.jgit.api.errors.TransportException.class);
            Files.delete(journal);
            try (var repo = gitService.getOrCheckoutRepository(target, false, true); var git = new Git(repo)) {
                assertThat(repo.resolve("HEAD")).isEqualTo(unpublished);
                var status = git.status().call();
                assertThat(status.getChanged()).contains("work.txt");
                assertThat(status.getModified()).contains("work.txt");
                assertThat(editor.resolve("draft")).hasContent("draft");
                assertThat(editor.resolve("work.txt")).hasContent("unstaged");
            }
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
            }).when(git).commitResetTreeAndPush(any(), anyString(), any());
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
