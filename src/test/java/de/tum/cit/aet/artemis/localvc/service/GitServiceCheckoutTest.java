package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.InvalidRemoteException;
import org.eclipse.jgit.internal.storage.file.GC;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.programming.exception.MissingRepositoryException;

@Isolated("Temporarily replaces JGit's garbage collection executor")
class GitServiceCheckoutTest {

    @TempDir
    Path tempDir;

    @Test
    void getOrCheckoutRepositoryWithLocalPath_freshCheckoutCanBeCopied() throws Exception {
        var repositoryUri = new LocalVCRepositoryUri(URI.create("https://artemis.example.com"), "ABC", "abc-student");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(repositoryUri.getLocalRepositoryPath(tempDir).toFile()).call().close();
        var gitService = new GitService();
        gitService.defaultBranch = "main";
        ReflectionTestUtils.setField(gitService, "localVCBasePath", tempDir);
        Path checkoutDir = tempDir.resolve("checkout");
        Path exportDir = tempDir.resolve("export");
        List<Runnable> pendingGc = new ArrayList<>();
        var executor = mock(ExecutorService.class);
        doAnswer(invocation -> {
            pendingGc.add(invocation.getArgument(0));
            return null;
        }).when(executor).execute(any(Runnable.class));

        GC.setExecutor(executor);
        try (var checkout = gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, checkoutDir, true, false)) {
            FileUtils.copyDirectory(checkout.getLocalPath().toFile(), exportDir.toFile(), entry -> {
                // Let JGit unlink the lock after the copy has listed it, but before it is copied.
                if (entry.getName().equals("gc.log.lock")) {
                    pendingGc.forEach(Runnable::run);
                    pendingGc.clear();
                }
                return true;
            });
            assertThat(exportDir.resolve(".git/HEAD")).isRegularFile();
        }
        finally {
            GC.setExecutor(null);
            pendingGc.forEach(Runnable::run);
        }
    }

    @Test
    void getOrCheckoutRepository_ofARepositoryThatDoesNotExist_isNotFound() {
        // a participation whose repository was never created or was deleted: the code editor got an error of the server for it
        var repositoryUri = new LocalVCRepositoryUri(URI.create("https://artemis.example.com"), "ABC", "abc-student");
        var gitService = gitServiceOn(tempDir.resolve("repositories"));
        tempDir.resolve("repositories").toFile().mkdirs();

        assertThatExceptionOfType(MissingRepositoryException.class)
                .isThrownBy(() -> gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, tempDir.resolve("checkout"), true, false)).withMessageContaining("abc-student");
        assertThat(tempDir.resolve("checkout")).doesNotExist();
    }

    @Test
    void getOrCheckoutRepository_withoutTheStorageOfTheRepositories_passesTheFailureOn() {
        // when the storage itself is gone, the repository is not known to be missing: the callers answer the failure of the remote as an unavailable checkout (503)
        var repositoryUri = new LocalVCRepositoryUri(URI.create("https://artemis.example.com"), "ABC", "abc-student");
        var gitService = gitServiceOn(tempDir.resolve("unmounted"));

        assertThatExceptionOfType(InvalidRemoteException.class)
                .isThrownBy(() -> gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, tempDir.resolve("checkout"), true, false));
        assertThat(tempDir.resolve("checkout")).doesNotExist();
    }

    @Test
    void getOrCheckoutRepository_whoseRepositoryWasDeletedAfterTheCheckout_isNotFound() throws Exception {
        // the server kept a working copy from an earlier request, so the deleted repository is noticed by the pull and not by a clone
        var repositoryUri = new LocalVCRepositoryUri(URI.create("https://artemis.example.com"), "ABC", "abc-student");
        Path repositories = tempDir.resolve("repositories");
        Path bareRepository = repositoryUri.getLocalRepositoryPath(repositories);
        Git.init().setBare(true).setInitialBranch("main").setDirectory(bareRepository.toFile()).call().close();
        var gitService = gitServiceOn(repositories);
        Path checkout = tempDir.resolve("checkout");
        gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, checkout, false, false).close();
        FileUtils.deleteDirectory(bareRepository.toFile());

        assertThatExceptionOfType(MissingRepositoryException.class).isThrownBy(() -> gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, checkout, true, false))
                .withMessageContaining("abc-student");
        // the working copy of a repository that is gone is not kept
        assertThat(checkout).doesNotExist();
    }

    @Test
    void getOrCheckoutRepository_whoseStorageIsUnavailableAfterTheCheckout_passesTheFailureOn() throws Exception {
        // the callers answer the failure of the remote as an unavailable checkout; only a repository missing from an existing storage is a 404
        var repositoryUri = new LocalVCRepositoryUri(URI.create("https://artemis.example.com"), "ABC", "abc-student");
        Path repositories = tempDir.resolve("repositories");
        Git.init().setBare(true).setInitialBranch("main").setDirectory(repositoryUri.getLocalRepositoryPath(repositories).toFile()).call().close();
        var gitService = gitServiceOn(repositories);
        Path checkout = tempDir.resolve("checkout");
        gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, checkout, false, false).close();
        FileUtils.deleteDirectory(repositories.toFile());

        assertThatExceptionOfType(InvalidRemoteException.class).isThrownBy(() -> gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, checkout, true, false));
        // the working copy is kept for when the storage is back, so that the next request is answered the same way and not by a failed clone
        assertThat(checkout.resolve(".git")).isDirectory();
        assertThatExceptionOfType(InvalidRemoteException.class).isThrownBy(() -> gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, checkout, true, false));
    }

    private static GitService gitServiceOn(Path localVCBasePath) {
        var gitService = new GitService();
        gitService.defaultBranch = "main";
        ReflectionTestUtils.setField(gitService, "localVCBasePath", localVCBasePath);
        return gitService;
    }
}
