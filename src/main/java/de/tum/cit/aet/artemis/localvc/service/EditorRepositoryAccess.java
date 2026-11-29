package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.revwalk.RevWalk;
import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.localvc.service.GitService.EditorRead;
import de.tum.cit.aet.artemis.localvc.service.GitService.EditorWrite;
import de.tum.cit.aet.artemis.programming.domain.Repository;

/** Selects the editor's working copy or archived generation and admits writes to the corresponding bare repository. */
final class EditorRepositoryAccess {

    private EditorRepositoryAccess() {
    }

    static @Nullable EditorWrite tryAdmitLiveWrite(Path live) throws IOException {
        var lease = LocalVCRepositoryStorageService.admit(live);
        if (!LocalVCRepositoryStorageService.archived(live, lease)) {
            return lease::close;
        }
        lease.close();
        return null;
    }

    static EditorRead openRead(GitService gitService, LocalVCRepositoryUri uri, Path localVCBasePath, GitService.EditorCheckout checkout) throws IOException, GitAPIException {
        Path localPath = gitService.getDefaultLocalCheckOutPathOfRepo(uri);
        Path live = uri.getLocalRepositoryPath(localVCBasePath);
        // Checkout, pull and push take the working-copy lock before accessing the bare volume.
        try (var ignored = gitService.workingCopyLocks.acquire(localPath); var pin = LocalVCRepositoryStorageService.admit(live)) {
            if (!LocalVCRepositoryStorageService.archived(live, pin)) {
                return new EditorRead(checkout.open(), false);
            }
            try (var archive = LocalVCRepositoryStorageService.openRead(live)) {
                if (!Files.notExists(localPath)) {
                    // Open directly: an unreadable working copy must be reported and must never enter checkout's repair/deletion path.
                    try (var existing = AbstractGitService.linkRepositoryForExistingGit(localPath, uri, gitService.defaultBranch, false, false)) {
                        if (!gitService.isWorkingCopyClean(existing) || hasUnpublishedHead(existing, archive)) {
                            existing.incrementOpen();
                            return new EditorRead(existing, true);
                        }
                    }
                }
                archive.incrementOpen();
                return new EditorRead(archive, false);
            }
        }
        catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private static boolean hasUnpublishedHead(Repository checkout, org.eclipse.jgit.lib.Repository archive) throws IOException {
        var localHead = checkout.resolve(Constants.HEAD);
        if (localHead == null) {
            return false;
        }
        var published = archive.resolve(Constants.HEAD);
        if (published == null || localHead.equals(published)) {
            return published == null;
        }
        try (var walk = new RevWalk(archive)) {
            return !walk.isMergedInto(walk.parseCommit(localHead), walk.parseCommit(published));
        }
        catch (MissingObjectException e) {
            return true;
        }
    }
}
