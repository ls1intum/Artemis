package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.revwalk.RevWalk;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.localvc.service.GitService.EditorRead;
import de.tum.cit.aet.artemis.localvc.service.GitService.EditorWrite;
import de.tum.cit.aet.artemis.programming.domain.Repository;

/** Selects the editor's working copy or archived generation and admits writes to the corresponding bare repository. */
final class EditorRepositoryAccess {

    private static final Logger log = LoggerFactory.getLogger(EditorRepositoryAccess.class);

    private EditorRepositoryAccess() {
    }

    /** Publish a reset from a temporary checkout so a rejected update preserves the editor's files, index and local HEAD. */
    static void replaceWorkingCopy(GitService gitService, LocalVCRepositoryUri uri, Path editor, WorkingCopyReplacement replacement) throws IOException, GitAPIException {
        Path staging = resetDirectory(editor);
        Path checkout = staging.resolve("checkout");
        try (var ignored = gitService.workingCopyLocks.acquire(editor, checkout)) {
            cleanReset(editor, staging);
            Files.createDirectories(staging);
            try (var candidate = gitService.getOrCheckoutRepository(uri, uri, checkout, false, gitService.defaultBranch, true)) {
                replacement.replace(candidate);
            }
            catch (IOException | GitAPIException | RuntimeException failure) {
                try {
                    cleanReset(editor, staging);
                }
                catch (IOException cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
                throw failure;
            }
            // The remote ref is already authoritative. Cache maintenance must not turn an accepted reset into a failed request or suppress its build.
            try {
                if (!Files.notExists(editor, NOFOLLOW_LINKS)) {
                    FileUtil.publishAtomically(editor, staging.resolve("previous"));
                }
                FileUtil.publishAtomically(checkout, editor);
                cleanReset(editor, staging);
            }
            catch (IOException e) {
                log.warn("Reset of {} was published, but refreshing its editor at {} failed", uri, editor, e);
            }
        }
    }

    private static Path resetDirectory(Path editor) {
        return editor.resolveSibling("." + editor.getFileName() + ".reset");
    }

    /** The old editor is retired only after publication. Install the approved candidate, or let the caller read the accepted remote if the candidate is unavailable. */
    static void recoverRetiredEditor(Path editor) throws IOException {
        if (Files.notExists(editor, NOFOLLOW_LINKS)) {
            var staging = resetDirectory(editor);
            var previous = staging.resolve("previous");
            if (!Files.notExists(previous, NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(staging, NOFOLLOW_LINKS) || !Files.isDirectory(previous, NOFOLLOW_LINKS)) {
                    throw new IOException("Invalid retired editor at " + previous);
                }
                var checkout = staging.resolve("checkout");
                if (Files.isDirectory(checkout.resolve(".git"), NOFOLLOW_LINKS) && Files.isDirectory(checkout, NOFOLLOW_LINKS)) {
                    try {
                        FileUtil.publishAtomically(checkout, editor);
                    }
                    catch (IOException e) {
                        log.warn("Could not install the approved checkout at {}. The editor will reopen from its remote", editor, e);
                    }
                }
            }
        }
    }

    private static void cleanReset(Path editor, Path staging) throws IOException {
        if (Files.notExists(staging, NOFOLLOW_LINKS)) {
            return;
        }
        if (!Files.isDirectory(staging, NOFOLLOW_LINKS)) {
            throw new IOException("Invalid reset directory at " + staging);
        }
        recoverRetiredEditor(editor);
        FileUtils.deleteDirectory(staging.resolve("checkout").toFile());
        FileUtils.deleteDirectory(staging.resolve("previous").toFile());
        Files.delete(staging);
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
            recoverRetiredEditor(localPath);
            try (var archive = LocalVCRepositoryStorageService.openRead(live)) {
                if (!Files.notExists(localPath) && !(Files.isDirectory(localPath) && FileUtils.isEmptyDirectory(localPath.toFile()))) {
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
