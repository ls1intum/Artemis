package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.TreeFormatter;
import org.eclipse.jgit.transport.ReceiveCommand;
import org.eclipse.jgit.transport.ReceivePack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.programming.domain.AuthenticationMechanism;

/**
 * Unit tests for the checks Artemis runs before it accepts a push.
 * <p>
 * This hook is the last thing between a student's push and the repository on disk, and it is the only place where
 * several rules are enforced at all: a push may touch one ref, may not delete a branch, may not rewrite history unless
 * the user is allowed to, and may not carry a symbolic link, a submodule or a file large enough to fill the disk. A rule
 * that stops being enforced here is not enforced anywhere, and the push would silently succeed.
 */
@ExtendWith(MockitoExtension.class)
class LocalVCPrePushHookTest {

    private static final String DEFAULT_BRANCH = "main";

    private static final String DEFAULT_REF = Constants.R_HEADS + DEFAULT_BRANCH;

    @Mock
    private LocalVCServletService localVCServletService;

    @TempDir
    Path repositoryPath;

    private Repository repository;

    private LocalVCPrePushHook hook;

    @BeforeEach
    void setUp() throws Exception {
        repository = Git.init().setDirectory(repositoryPath.toFile()).setBare(true).setInitialBranch(DEFAULT_BRANCH).call().getRepository();
        // Most tests reject a push before the branching check is reached, so this stub stays lenient.
        lenient().when(localVCServletService.isBranchNameAllowedForRepository(any(), anyString())).thenReturn(LocalVCServletService.BranchingStatus.BRANCH_ALLOWED);
        lenient().when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(Long.MAX_VALUE);
        User user = new User();
        user.setId(1L);
        user.setLogin("ge12abc");
        hook = new LocalVCPrePushHook(localVCServletService, user, new GitOperationAudit());
    }

    @AfterEach
    void tearDown() {
        repository.close();
    }

    /** Builds a commit whose tree holds exactly the given entry, so that a push can be judged on what it carries. */
    private ObjectId commitWith(String path, FileMode fileMode, byte[] content) throws IOException {
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            ObjectId blobId = fileMode == FileMode.GITLINK ? ObjectId.fromString("0123456789012345678901234567890123456789") : inserter.insert(Constants.OBJ_BLOB, content);
            TreeFormatter treeFormatter = new TreeFormatter();
            treeFormatter.append(path, fileMode, blobId);
            ObjectId treeId = inserter.insert(treeFormatter);

            CommitBuilder commitBuilder = new CommitBuilder();
            commitBuilder.setTreeId(treeId);
            PersonIdent author = new PersonIdent("Ada Lovelace", "ada@example.com");
            commitBuilder.setAuthor(author);
            commitBuilder.setCommitter(author);
            commitBuilder.setMessage("a commit");
            ObjectId commitId = inserter.insert(commitBuilder);
            inserter.flush();
            return commitId;
        }
    }

    /** Builds a commit with one file of the given size per entry, named file0, file1, ... (kept below ten files so that the names are in the order Git expects). */
    private ObjectId commitWithFilesOfSize(int... sizesInBytes) throws IOException {
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            TreeFormatter treeFormatter = new TreeFormatter();
            for (int i = 0; i < sizesInBytes.length; i++) {
                treeFormatter.append("file" + i, FileMode.REGULAR_FILE, inserter.insert(Constants.OBJ_BLOB, new byte[sizesInBytes[i]]));
            }
            CommitBuilder commitBuilder = new CommitBuilder();
            commitBuilder.setTreeId(inserter.insert(treeFormatter));
            PersonIdent author = new PersonIdent("Ada Lovelace", "ada@example.com");
            commitBuilder.setAuthor(author);
            commitBuilder.setCommitter(author);
            commitBuilder.setMessage("a commit");
            ObjectId commitId = inserter.insert(commitBuilder);
            inserter.flush();
            return commitId;
        }
    }

    private ObjectId commitWithRegularFile(String path, byte[] content) throws IOException {
        return commitWith(path, FileMode.REGULAR_FILE, content);
    }

    private ReceiveCommand receive(ObjectId newId, String refName) {
        return new ReceiveCommand(ObjectId.zeroId(), newId, refName);
    }

    /**
     * A receive process that has received the given commands, as JGit's has when it calls the hooks. A process that has not received any has no list of commands, which the
     * hook reads to tell whether the push brought commands.
     */
    private ReceivePack receivePackOf(ReceiveCommand... commands) {
        List<ReceiveCommand> received = List.of(commands);
        return new ReceivePack(repository) {

            @Override
            public List<ReceiveCommand> getAllCommands() {
                return received;
            }
        };
    }

    private void run(ReceiveCommand... commands) {
        hook.onPreReceive(receivePackOf(commands), List.of(commands));
    }

    @Test
    void onPreReceive_withoutAnyCommand_doesNothing() {
        // A push that updates no ref has nothing to judge, and there is no command to reject on either.
        assertThatCode(() -> hook.onPreReceive(receivePackOf(), List.of())).doesNotThrowAnyException();
    }

    @Test
    void onPreReceive_pushingToSeveralRefsAtOnce_isRejected() throws Exception {
        // Artemis attributes a push to exactly one repository and branch, so a push that updates two refs cannot be processed.
        ReceiveCommand first = receive(commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);
        ReceiveCommand second = receive(ObjectId.zeroId(), Constants.R_HEADS + "feature");

        run(first, second);

        assertThat(first.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(first.getMessage()).isEqualTo("You cannot push multiple refs at once.");
        assertThat(second.getResult()).as("all subsequent commands must also be rejected to prevent bypass attacks").isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(second.getMessage()).isEqualTo("You cannot push multiple refs at once.");
    }

    @Test
    void onPreReceive_pushingMultipleRefsIncludingMaliciousRefs_allAreRejected() throws Exception {
        // F-017: Verify that multi-ref push with many refs all get rejected, not just the first.
        // Attack scenario: git push origin main refs/heads/attacker-branch refs/heads/another-branch
        // Previously, only the first ref would be checked, allowing subsequent refs to bypass all guards.
        ReceiveCommand main = receive(commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);
        ReceiveCommand feature = receive(commitWithRegularFile("Feature.java", "class Feature {}".getBytes(StandardCharsets.UTF_8)), Constants.R_HEADS + "attacker-branch");
        ReceiveCommand develop = receive(commitWithRegularFile("Dev.java", "class Dev {}".getBytes(StandardCharsets.UTF_8)), Constants.R_HEADS + "develop");

        run(main, feature, develop);

        assertThat(main.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(main.getMessage()).isEqualTo("You cannot push multiple refs at once.");
        assertThat(feature.getResult()).as("second ref must be rejected").isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(feature.getMessage()).isEqualTo("You cannot push multiple refs at once.");
        assertThat(develop.getResult()).as("third ref must also be rejected").isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(develop.getMessage()).isEqualTo("You cannot push multiple refs at once.");
    }

    @Test
    void onPreReceive_pushingToAnotherBranchWhileBranchingIsDisabled_isRejected() throws Exception {
        when(localVCServletService.isBranchNameAllowedForRepository(any(), anyString())).thenReturn(LocalVCServletService.BranchingStatus.BRANCHING_DISABLED);
        ReceiveCommand command = receive(commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), Constants.R_HEADS + "feature");

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).isEqualTo("You cannot push to a branch other than the default branch.");
    }

    @Test
    void onPreReceive_pushingToABranchNameTheExerciseDoesNotAllow_isRejected() throws Exception {
        when(localVCServletService.isBranchNameAllowedForRepository(any(), anyString())).thenReturn(LocalVCServletService.BranchingStatus.NAME_DOES_NOT_MATCH_REGEX);
        ReceiveCommand command = receive(commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), Constants.R_HEADS + "not-allowed");

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).contains("does not match the regex for branch names");
    }

    @Test
    void onPreReceive_deletingABranch_isRejected() throws Exception {
        // Deleting the branch would take the student's whole submission history with it.
        ObjectId commitId = commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8));
        pointDefaultBranchAt(commitId);
        ReceiveCommand deletion = new ReceiveCommand(commitId, ObjectId.zeroId(), DEFAULT_REF);

        run(deletion);

        assertThat(deletion.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(deletion.getMessage()).isEqualTo("You cannot delete a branch.");
    }

    @Test
    void onPreReceive_forcePushingWithoutThePermission_isRejected() throws Exception {
        // A force push rewrites history, which would let a student replace what was already graded.
        ObjectId firstCommit = commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8));
        ObjectId rewrittenCommit = commitWithRegularFile("Main.java", "class Main { int rewritten; }".getBytes(StandardCharsets.UTF_8));
        pointDefaultBranchAt(firstCommit);
        when(localVCServletService.isUserAllowedToForcePush(any(), any())).thenReturn(false);
        ReceiveCommand forcePush = new ReceiveCommand(firstCommit, rewrittenCommit, DEFAULT_REF, ReceiveCommand.Type.UPDATE_NONFASTFORWARD);

        run(forcePush);

        assertThat(forcePush.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(forcePush.getMessage()).isEqualTo("You cannot force push.");
    }

    @Test
    void onPreReceive_forcePushingWithThePermission_isAccepted() throws Exception {
        ObjectId firstCommit = commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8));
        ObjectId rewrittenCommit = commitWithRegularFile("Main.java", "class Main { int rewritten; }".getBytes(StandardCharsets.UTF_8));
        pointDefaultBranchAt(firstCommit);
        when(localVCServletService.isUserAllowedToForcePush(any(), any())).thenReturn(true);
        ReceiveCommand forcePush = new ReceiveCommand(firstCommit, rewrittenCommit, DEFAULT_REF, ReceiveCommand.Type.UPDATE_NONFASTFORWARD);

        run(forcePush);

        assertThat(forcePush.getResult()).as("an instructor who may force push is let through").isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
    }

    private void useHookOfAgentToken() {
        User owner = new User();
        owner.setId(1L);
        owner.setLogin("ge12abc");
        hook = new LocalVCPrePushHook(localVCServletService, owner, new GitOperationAudit(), () -> AuthenticationMechanism.AGENT_ACCESS_TOKEN);
    }

    @Test
    void onPreReceive_aAgentTokenCannotForcePushEvenWhenItsOwnerCan() throws Exception {
        // A bare repository keeps nothing from which a rewritten history could be restored, so a token never gets this permission, whatever its owner may do.
        ObjectId firstCommit = commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8));
        ObjectId rewrittenCommit = commitWithRegularFile("Main.java", "class Main { int rewritten; }".getBytes(StandardCharsets.UTF_8));
        pointDefaultBranchAt(firstCommit);
        useHookOfAgentToken();
        ReceiveCommand forcePush = new ReceiveCommand(firstCommit, rewrittenCommit, DEFAULT_REF, ReceiveCommand.Type.UPDATE_NONFASTFORWARD);

        run(forcePush);

        assertThat(forcePush.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(forcePush.getMessage()).isEqualTo("An agent token cannot force push.");
        verify(localVCServletService, never()).isUserAllowedToForcePush(any(), any());
        verify(localVCServletService, never()).examineAgentPush(any(), any(), any());
    }

    @Test
    void onPreReceive_aAgentTokenPushIsRefusedWhenTheExerciseWasReleasedMeanwhile() throws Exception {
        useHookOfAgentToken();
        when(localVCServletService.examineAgentPush(any(), any(), any())).thenReturn(Optional.of("It is visible to students."));
        ReceiveCommand command = receive(commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).isEqualTo("It is visible to students.");
    }

    @Test
    void onPreReceive_aAgentTokenPushOfADraftIsLetThrough() throws Exception {
        useHookOfAgentToken();
        when(localVCServletService.examineAgentPush(any(), any(), any())).thenReturn(Optional.empty());
        ReceiveCommand command = receive(commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
        verify(localVCServletService).examineAgentPush(any(), any(), eq(command));
    }

    @Test
    void onPreReceive_aAgentTokenPushIsRefusedWhenTheExerciseCannotBeExamined() throws Exception {
        useHookOfAgentToken();
        when(localVCServletService.examineAgentPush(any(), any(), any())).thenThrow(new IllegalStateException("exercise vanished"));
        ReceiveCommand command = receive(commitWithRegularFile("Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).isEqualTo("An error occurred while checking the permissions of the token.");
    }

    @Test
    void onPreReceive_aPushCarryingASymbolicLink_isRejectedAndSaysHowToFixIt() throws Exception {
        // A symbolic link points wherever its author chose, which on the server means outside the repository.
        ReceiveCommand command = receive(commitWith("link-to-secrets", FileMode.SYMLINK, "/etc/passwd".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).as("the student is told which entry is the problem and how to remove it").contains("Symbolic links are not allowed: 'link-to-secrets'")
                .contains("rm \"link-to-secrets\"");
    }

    @Test
    void onPreReceive_aPushCarryingASubmodule_isRejectedAndSaysHowToFixIt() throws Exception {
        // A submodule makes the build pull code from somewhere Artemis does not control.
        ReceiveCommand command = receive(commitWith("external-library", FileMode.GITLINK, new byte[0]), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).as("the student is told which entry is the problem and how to remove it").contains("Git submodules are not allowed: 'external-library'")
                .contains("git rm --cached \"external-library\"");
    }

    @Test
    void onPreReceive_aPushCarryingAFileLargerThanTheLimit_isRejectedWithItsSize() throws Exception {
        byte[] tooLarge = new byte[11 * 1024 * 1024];
        ReceiveCommand command = receive(commitWithRegularFile("recording.mp4", tooLarge), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).as("the student is told which file is too large and by how much").isEqualTo("File 'recording.mp4' exceeds 10MB size limit (11.00 MB)");
    }

    @Test
    void onPreReceive_aRepositoryLargerThanTheLimit_isRejectedAndPointsToTheDocumentation() throws Exception {
        // Many files that are each below the file limit still add up to a repository that every build agent and every student has to copy.
        when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(5L * 1024 * 1024);
        ReceiveCommand command = receive(commitWithFilesOfSize(3 * 1024 * 1024, 3 * 1024 * 1024), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).contains("The repository would be 6.0 MB large, but the limit is 5 MB.").contains("Download them during the build instead")
                .contains("https://docs.artemis.tum.de/instructor/exercises/programming-exercise/write-code-and-tests#keep-repositories-small");
    }

    @Test
    void onPreReceive_aRepositoryExactlyAtTheSizeLimit_isAccepted() throws Exception {
        when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(6L * 1024 * 1024);
        ReceiveCommand command = receive(commitWithFilesOfSize(3 * 1024 * 1024, 3 * 1024 * 1024), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
    }

    @Test
    void onPreReceive_aPushThatMakesARepositoryAboveTheLimitLarger_isRejected() throws Exception {
        when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(5L * 1024 * 1024);
        ObjectId previous = commitWithFilesOfSize(6 * 1024 * 1024);
        pointDefaultBranchAt(previous);
        ReceiveCommand command = new ReceiveCommand(previous, commitWithFilesOfSize(6 * 1024 * 1024, 1024), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).contains("limit is 5 MB");
    }

    @Test
    void onPreReceive_aPushThatDoesNotMakeARepositoryAboveTheLimitLarger_isAccepted() throws Exception {
        // Repositories created from a large template before the limit existed must stay usable: students can still push, and can shrink the repository step by step.
        when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(5L * 1024 * 1024);
        ObjectId previous = commitWithFilesOfSize(6 * 1024 * 1024, 1024);
        pointDefaultBranchAt(previous);
        ReceiveCommand sameSize = new ReceiveCommand(previous, commitWithFilesOfSize(6 * 1024 * 1024, 1024), DEFAULT_REF);
        ReceiveCommand smaller = new ReceiveCommand(previous, commitWithFilesOfSize(6 * 1024 * 1024), DEFAULT_REF);

        run(sameSize);
        run(smaller);

        assertThat(sameSize.getResult()).isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
        assertThat(smaller.getResult()).isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
    }

    @Test
    void onPreReceive_creatingABranchAtACommitOfARepositoryAboveTheLimit_isAccepted() throws Exception {
        // A new branch at an existing commit adds no files, so it is no growth even though its old id is the zero id.
        when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(5L * 1024 * 1024);
        ObjectId existing = commitWithFilesOfSize(6 * 1024 * 1024);
        pointDefaultBranchAt(existing);
        ReceiveCommand command = receive(existing, Constants.R_HEADS + "feature");

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
    }

    @Test
    void onPreReceive_creatingABranchThatIsLargerThanEveryExistingBranch_isRejected() throws Exception {
        when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(5L * 1024 * 1024);
        pointDefaultBranchAt(commitWithFilesOfSize(6 * 1024 * 1024));
        ReceiveCommand command = receive(commitWithFilesOfSize(6 * 1024 * 1024, 1024), Constants.R_HEADS + "feature");

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).contains("limit is 5 MB");
    }

    @Test
    void onPreReceive_aPushThatRemovesASubmoduleFromARepositoryAboveTheLimit_isAccepted() throws Exception {
        // The object of a submodule is not stored in this repository, so measuring the previous commit must not try to open it.
        when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(5L * 1024 * 1024);
        ObjectId previous = commitWithFileAndSubmodule(7 * 1024 * 1024);
        pointDefaultBranchAt(previous);
        ReceiveCommand command = new ReceiveCommand(previous, commitWithFilesOfSize(6 * 1024 * 1024), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
    }

    private ObjectId commitWithFileAndSubmodule(int fileSizeInBytes) throws IOException {
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            TreeFormatter treeFormatter = new TreeFormatter();
            treeFormatter.append("file0", FileMode.REGULAR_FILE, inserter.insert(Constants.OBJ_BLOB, new byte[fileSizeInBytes]));
            treeFormatter.append("submodule", FileMode.GITLINK, ObjectId.fromString("0123456789012345678901234567890123456789"));
            CommitBuilder commitBuilder = new CommitBuilder();
            commitBuilder.setTreeId(inserter.insert(treeFormatter));
            PersonIdent author = new PersonIdent("Ada Lovelace", "ada@example.com");
            commitBuilder.setAuthor(author);
            commitBuilder.setCommitter(author);
            commitBuilder.setMessage("a commit with a submodule");
            ObjectId commitId = inserter.insert(commitBuilder);
            inserter.flush();
            return commitId;
        }
    }

    @Test
    void onPreReceive_aSymbolicLinkIsReportedEvenIfTheRepositoryIsAlsoTooLarge() throws Exception {
        // The first violation that is found is the one that is reported, and the size check must not replace it.
        when(localVCServletService.getMaxRepositorySizeBytes(any())).thenReturn(1L);
        ReceiveCommand command = receive(commitWith("link-to-secrets", FileMode.SYMLINK, "/etc/passwd".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);

        run(command);

        assertThat(command.getMessage()).contains("Symbolic links are not allowed");
    }

    @Test
    void onPreReceive_anOrdinaryPushToTheDefaultBranch_isAccepted() throws Exception {
        ReceiveCommand command = receive(commitWithRegularFile("src/Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).as("a push that breaks none of the rules is left for JGit to apply").isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
        assertThat(command.getMessage()).isNull();
    }

    @Test
    void onPreReceive_aFileExactlyAtTheLimit_isAccepted() throws Exception {
        // The limit is a maximum, not a threshold below which a file has to stay.
        byte[] exactlyAtTheLimit = new byte[10 * 1024 * 1024];
        ReceiveCommand command = receive(commitWithRegularFile("archive.zip", exactlyAtTheLimit), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
    }

    private void pointDefaultBranchAt(ObjectId commitId) throws IOException {
        var refUpdate = repository.updateRef(DEFAULT_REF);
        refUpdate.setNewObjectId(commitId);
        refUpdate.setForceUpdate(true);
        refUpdate.update();
    }

    /** Builds a commit with the given root tree. */
    private ObjectId commitWithTree(ObjectInserter inserter, ObjectId treeId) throws IOException {
        CommitBuilder commitBuilder = new CommitBuilder();
        commitBuilder.setTreeId(treeId);
        PersonIdent author = new PersonIdent("Ada Lovelace", "ada@example.com");
        commitBuilder.setAuthor(author);
        commitBuilder.setCommitter(author);
        commitBuilder.setMessage("a commit");
        ObjectId commitId = inserter.insert(commitBuilder);
        inserter.flush();
        return commitId;
    }

    @Test
    void onPreReceive_treeThatReferencesSubtreesRepeatedly_isRejectedAfterTheEntryLimit() throws Exception {
        // Three levels of 100 entries that all point to the same subtree: a few kilobytes of objects, but a million paths when the tree is walked.
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            ObjectId blobId = inserter.insert(Constants.OBJ_BLOB, "x".getBytes(StandardCharsets.UTF_8));
            ObjectId level = null;
            for (int depth = 0; depth < 3; depth++) {
                TreeFormatter formatter = new TreeFormatter();
                for (int index = 0; index < 100; index++) {
                    String name = "e%03d".formatted(index);
                    if (level == null) {
                        formatter.append(name, FileMode.REGULAR_FILE, blobId);
                    }
                    else {
                        formatter.append(name, FileMode.TREE, level);
                    }
                }
                level = inserter.insert(formatter);
            }
            ReceiveCommand command = receive(commitWithTree(inserter, level), DEFAULT_REF);

            run(command);

            assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
            assertThat(command.getMessage()).contains("limits for the number of files");
        }
    }

    @Test
    void onPreReceive_treeNestedDeeperThanTheLimit_isRejected() throws Exception {
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            ObjectId blobId = inserter.insert(Constants.OBJ_BLOB, "x".getBytes(StandardCharsets.UTF_8));
            TreeFormatter leaf = new TreeFormatter();
            leaf.append("file", FileMode.REGULAR_FILE, blobId);
            ObjectId tree = inserter.insert(leaf);
            for (int depth = 0; depth <= LocalVCPrePushHook.MAX_TREE_DEPTH; depth++) {
                TreeFormatter formatter = new TreeFormatter();
                formatter.append("d", FileMode.TREE, tree);
                tree = inserter.insert(formatter);
            }
            ReceiveCommand command = receive(commitWithTree(inserter, tree), DEFAULT_REF);

            run(command);

            assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
            assertThat(command.getMessage()).contains("limits for the number of files");
        }
    }

    @Test
    void onPreReceive_treeWhosePathsAddUpToMoreThanTheLimit_isRejected() throws Exception {
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            ObjectId blobId = inserter.insert(Constants.OBJ_BLOB, "x".getBytes(StandardCharsets.UTF_8));
            String longName = "n".repeat(250);
            // within the limits for entries and depth, but every one of the files has a path of about 25,000 bytes
            TreeFormatter leaf = new TreeFormatter();
            for (int index = 0; index < 1500; index++) {
                leaf.append(longName + "%04d".formatted(index), FileMode.REGULAR_FILE, blobId);
            }
            ObjectId tree = inserter.insert(leaf);
            for (int depth = 1; depth < LocalVCPrePushHook.MAX_TREE_DEPTH; depth++) {
                TreeFormatter formatter = new TreeFormatter();
                formatter.append(longName, FileMode.TREE, tree);
                tree = inserter.insert(formatter);
            }
            ReceiveCommand command = receive(commitWithTree(inserter, tree), DEFAULT_REF);

            run(command);

            assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
            assertThat(command.getMessage()).contains("limits for the number of files");
        }
    }

    @Test
    void onPreReceive_ordinaryTree_isAccepted() throws Exception {
        ReceiveCommand command = receive(commitWithRegularFile("src/Main.java", "class Main {}".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
    }

    @Test
    void onPreReceive_pathThatNamesTheMetadataDirectory_isRejected() throws Exception {
        ReceiveCommand command = receive(commitWithRegularFile("src/.GIT./config", "[core]".getBytes(StandardCharsets.UTF_8)), DEFAULT_REF);

        run(command);

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).contains("metadata directory");
    }

    @Test
    void onPreReceive_treeThatReferencesEmptySubtreesRepeatedly_isRejected() throws Exception {
        // The same repeated structure as above, but every leaf is an empty directory, so the walk never returns a file.
        try (ObjectInserter inserter = repository.newObjectInserter()) {
            ObjectId level = inserter.insert(new TreeFormatter());
            for (int depth = 0; depth < 3; depth++) {
                TreeFormatter formatter = new TreeFormatter();
                for (int index = 0; index < 100; index++) {
                    formatter.append("e%03d".formatted(index), FileMode.TREE, level);
                }
                level = inserter.insert(formatter);
            }
            ReceiveCommand command = receive(commitWithTree(inserter, level), DEFAULT_REF);

            run(command);

            assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
            assertThat(command.getMessage()).contains("limits for the number of files");
        }
    }

    @Test
    void examineBeforeObjects_rejectsABranchThatIsNotAllowedWithoutLookingAtTheObjects() throws Exception {
        when(localVCServletService.isBranchNameAllowedForRepository(any(), anyString())).thenReturn(LocalVCServletService.BranchingStatus.BRANCHING_DISABLED);
        // the commit does not exist in the repository: the commands alone decide
        ReceiveCommand command = receive(ObjectId.fromString("0123456789012345678901234567890123456789"), Constants.R_HEADS + "feature");

        hook.examineBeforeObjects(receivePackOf(command), List.of(command));

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).isEqualTo("You cannot push to a branch other than the default branch.");
    }

    @Test
    void examineBeforeObjects_rejectsARefThatIsNotABranch() {
        ObjectId id = ObjectId.fromString("0123456789012345678901234567890123456789");
        for (String refName : List.of("refs/tags/v1", "refs/notes/x", "refs/x", "HEAD", "refs/heads/")) {
            ReceiveCommand command = receive(id, refName);

            hook.examineBeforeObjects(receivePackOf(command), List.of(command));

            assertThat(command.getResult()).as(refName).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
            assertThat(command.getMessage()).as(refName).isEqualTo("You can only push to a branch.");
        }
    }

    @Test
    void examineBeforeObjects_doesNotEvaluateTheBranchExpressionForAPushToTheDefaultBranch() {
        ReceiveCommand command = receive(ObjectId.fromString("0123456789012345678901234567890123456789"), DEFAULT_REF);

        hook.examineBeforeObjects(receivePackOf(command), List.of(command));

        verify(localVCServletService, never()).isBranchNameAllowedForRepository(any(), anyString());
    }

    @Test
    void examineBeforeObjects_acceptsTheDefaultBranchWithoutLookingAtTheObjects() {
        ReceiveCommand command = receive(ObjectId.fromString("0123456789012345678901234567890123456789"), DEFAULT_REF);

        hook.examineBeforeObjects(receivePackOf(command), List.of(command));

        assertThat(command.getResult()).as("the content is judged later, when the objects are there").isEqualTo(ReceiveCommand.Result.NOT_ATTEMPTED);
    }

    @Test
    void examineBeforeObjects_rejectsEveryCommandOfAPushOfSeveralRefs() {
        ReceiveCommand first = receive(ObjectId.fromString("0123456789012345678901234567890123456789"), DEFAULT_REF);
        ReceiveCommand second = receive(ObjectId.fromString("0123456789012345678901234567890123456789"), Constants.R_HEADS + "other");

        hook.examineBeforeObjects(receivePackOf(first, second), List.of(first, second));

        assertThat(List.of(first, second)).allSatisfy(command -> assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON));
    }

    @Test
    void examineBeforeObjects_withoutCommandsDoesNothing() {
        assertThatCode(() -> hook.examineBeforeObjects(receivePackOf(), List.of())).doesNotThrowAnyException();
    }

    @Test
    void examineBeforeObjects_leavesACommandThatIsRejectedAlreadyAsItIs() {
        ReceiveCommand command = receive(ObjectId.fromString("0123456789012345678901234567890123456789"), DEFAULT_REF);
        command.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, "rejected earlier");

        hook.examineBeforeObjects(receivePackOf(command), List.of(command));

        assertThat(command.getMessage()).isEqualTo("rejected earlier");
    }

    @Test
    void examineBeforeObjects_runningTwiceGivesTheSameResult() {
        when(localVCServletService.isBranchNameAllowedForRepository(any(), anyString())).thenReturn(LocalVCServletService.BranchingStatus.NAME_DOES_NOT_MATCH_REGEX);
        ReceiveCommand command = receive(ObjectId.fromString("0123456789012345678901234567890123456789"), Constants.R_HEADS + "feature");

        hook.examineBeforeObjects(receivePackOf(command), List.of(command));
        String message = command.getMessage();
        hook.examineBeforeObjects(receivePackOf(command), List.of(command));

        assertThat(command.getResult()).isEqualTo(ReceiveCommand.Result.REJECTED_OTHER_REASON);
        assertThat(command.getMessage()).isEqualTo(message);
    }
}
