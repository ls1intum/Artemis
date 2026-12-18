package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;

class TestRepositoryCommitFilesTest {

    private static final String FIRST_POLICY = "regardingNetworkConnections:\n  - onTheHost: \"first.example.org\"\n";

    private static final String SECOND_POLICY = "regardingNetworkConnections:\n  - onTheHost: \"second.example.org\"\n";

    @TempDir
    private Path checkout;

    /** The minutes after the start of the history at which the next commit is made, so that the order of the commit times is the one the test needs. */
    private int minutes;

    private void commit(Git git, String message, int atMinute) throws GitAPIException {
        PersonIdent author = new PersonIdent("Instructor", "instructor@example.org", Instant.parse("2026-12-01T10:00:00Z").plusSeconds(60L * atMinute), ZoneOffset.UTC);
        git.add().addFilepattern(".").call();
        GitService.commit(git).setMessage(message).setAuthor(author).setCommitter(author).call();
    }

    private void writePolicy(String content) throws IOException {
        FileUtils.writeStringToFile(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), content, StandardCharsets.UTF_8);
    }

    private Repository repository() throws IOException {
        return new Repository(new FileRepositoryBuilder().setGitDir(checkout.resolve(".git").toFile()).setWorkTree(checkout.toFile()).setup(), checkout,
                mock(LocalVCRepositoryUri.class));
    }

    @Test
    void theLastPolicyOfTheBranchComesBeforeALaterCommitOfAMergedBranchThatKeptAnOlderOne() throws Exception {
        try (Git git = Git.init().setDirectory(checkout.toFile()).setInitialBranch("main").call()) {
            writePolicy(FIRST_POLICY);
            commit(git, "Write the first policy", minutes++);
            git.checkout().setCreateBranch(true).setName("side").call();
            git.checkout().setName("main").call();
            writePolicy(SECOND_POLICY);
            commit(git, "Update the policy", minutes++);
            git.rm().addFilepattern(TestRepositoryFiles.POLICY_FILE_NAME).call();
            commit(git, "Deactivate the sandbox", minutes++);
            // The side branch still holds the first policy in an unrelated commit that is later than all of the branch.
            git.checkout().setName("side").call();
            FileUtils.writeStringToFile(checkout.resolve("README.md").toFile(), "Notes", StandardCharsets.UTF_8);
            commit(git, "Add notes", minutes + 10);
            git.checkout().setName("main").call();
            git.merge().include(git.getRepository().resolve("side")).setCommit(false).call();
            git.rm().addFilepattern(TestRepositoryFiles.POLICY_FILE_NAME).call();
            commit(git, "Merge the notes without the policy", minutes + 20);
        }

        try (Repository repository = repository()) {
            assertThat(TestRepositoryCommitFiles.findPreviousPolicy(repository, TestRepositoryFiles.POLICY_FILE_NAME))
                    .hasValueSatisfying(policy -> assertThat(policy.content()).isEqualTo(SECOND_POLICY));
        }
    }

    @Test
    void aPreviousPolicyThatIsNoValidUtf8CannotBeRead() throws Exception {
        try (Git git = Git.init().setDirectory(checkout.toFile()).setInitialBranch("main").call()) {
            byte[] invalid = "regardingNetworkConnections:\n  - onTheHost: \"firstX.example.org\"\n".getBytes(StandardCharsets.UTF_8);
            // A byte that starts no UTF-8 sequence in the quoted value, which a lenient reader would replace with a replacement character.
            invalid[new String(invalid, StandardCharsets.UTF_8).indexOf('X')] = (byte) 0xFF;
            FileUtils.writeByteArrayToFile(checkout.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), invalid);
            commit(git, "Write the policy", minutes++);
            git.rm().addFilepattern(TestRepositoryFiles.POLICY_FILE_NAME).call();
            commit(git, "Deactivate the sandbox", minutes++);
        }

        try (Repository repository = repository()) {
            assertThat(TestRepositoryCommitFiles.findPreviousPolicy(repository, TestRepositoryFiles.POLICY_FILE_NAME))
                    .hasValueSatisfying(policy -> assertThat(policy.problem()).isEqualTo(PolicyFileProblem.UNPARSEABLE));
        }
    }
}
