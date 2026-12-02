package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.RefSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;

class EditorRepositoryResetTest {

    @TempDir
    Path root;

    private final GitService gitService = new GitService();

    private final BareGitRepositoryService bareGit = new BareGitRepositoryService();

    private LocalVCRepositoryUri target;

    @BeforeEach
    void configure() {
        gitService.setTempFileUtilService(new TempFileUtilService(root));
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
    void resettingAnArchivedPracticeRepositoryReadsThePublishedGradedTreeFromZip() throws Exception {
        var graded = new LocalVCRepositoryUri("https://example.test/git/ABC/abc-graded.git");
        seed(graded, "graded.txt");
        var previousPracticeHead = seed(target, "practice.txt");
        var storage = new LocalVCRepositoryStorageService(root);
        storage.start();
        try {
            try (var editor = gitService.getOrCheckoutRepository(graded, false, true)) {
                FileUtils.writeStringToFile(editor.getLocalPath().resolve("graded.txt").toFile(), "unpublished edit", StandardCharsets.UTF_8);
            }
            assertThat(storage.archiveIfIdle(graded, () -> true)).isTrue();
            assertThat(storage.archiveIfIdle(target, () -> true)).isTrue();

            var service = new ProgrammingExerciseParticipationService(null, null, null, null, gitService, bareGit, Optional.empty(), null, null, null);
            service.resetRepository(target, graded, Runnable::run);

            try (var remote = bareGit.getBareRepository(target, false); var walk = new RevWalk(remote)) {
                assertThat(walk.parseCommit(remote.resolve("HEAD")).getParent(0).copy()).isEqualTo(previousPracticeHead);
                assertThat(remote.resolve("HEAD:practice.txt")).isNull();
                assertThat(remote.open(remote.resolve("HEAD:graded.txt")).getBytes()).asString(StandardCharsets.UTF_8).isEqualTo("published");
            }
            assertThat(gitService.getDefaultLocalCheckOutPathOfRepo(target).resolve("graded.txt")).hasContent("published");
            assertThat(gitService.getDefaultLocalCheckOutPathOfRepo(graded).resolve("graded.txt")).hasContent("unpublished edit");
            assertThat(RepositoryArchive.zipPath(graded.getLocalRepositoryPath(root))).isRegularFile();
            assertThat(target.getLocalRepositoryPath(root)).isDirectory();
        }
        finally {
            storage.stop();
        }
    }
}
