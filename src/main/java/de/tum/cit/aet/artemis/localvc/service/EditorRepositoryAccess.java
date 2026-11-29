package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.BranchConfig;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevWalk;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.localvc.service.GitService.EditorRead;
import de.tum.cit.aet.artemis.localvc.service.GitService.EditorWrite;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.exception.GitException;

/** Selects the editor's working copy or archived generation and admits writes to the corresponding bare repository. */
final class EditorRepositoryAccess {

    private static final Logger log = LoggerFactory.getLogger(EditorRepositoryAccess.class);

    private static final ScopedValue<Repository> RESET_CANDIDATE = ScopedValue.newInstance();

    private EditorRepositoryAccess() {
    }

    /** The candidate commit is recorded on the editor volume before the bare volume can accept its ref. */
    static void recordResetCommit(Repository repository, ObjectId commit) {
        if (!RESET_CANDIDATE.isBound() || RESET_CANDIDATE.get() != repository) {
            return;
        }
        var staging = repository.getLocalPath().getParent();
        var temporary = staging.resolve("writing");
        try {
            FileUtils.writeStringToFile(temporary.toFile(), repository.getFullBranch() + "\n" + commit.name(), StandardCharsets.UTF_8);
            RepositoryArchive.force(temporary);
            FileUtil.publishAtomically(temporary, staging.resolve("pending"));
            RepositoryArchive.force(staging);
            RepositoryArchive.force(staging.getParent());
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Publish a reset from a temporary checkout so a rejected update preserves the editor's files, index and local HEAD. */
    static void replaceWorkingCopy(GitService gitService, LocalVCRepositoryUri uri, Path editor, Path live, WorkingCopyReplacement replacement)
            throws IOException, GitAPIException {
        Path staging = resetDirectory(editor);
        Path checkout = staging.resolve("checkout");
        try (var ignored = gitService.workingCopyLocks.acquire(editor, checkout)) {
            recoverReset(editor, () -> live);
            Files.createDirectories(staging);
            try (var candidate = gitService.getOrCheckoutRepository(uri, uri, checkout, false, gitService.defaultBranch, true)) {
                ScopedValue.where(RESET_CANDIDATE, candidate).call(() -> {
                    try {
                        replacement.replace(candidate);
                    }
                    catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    return null;
                });
            }
            catch (GitAPIException | RuntimeException failure) {
                try {
                    if (!resetWasAccepted(staging, () -> live)) {
                        clearReset(staging);
                        throw failure;
                    }
                    // The remote accepted the ref before the reply was lost. Finish cache installation just as for an acknowledged reset.
                }
                catch (IOException recoveryFailure) {
                    failure.addSuppressed(recoveryFailure);
                    throw failure;
                }
            }
            // The remote ref is already authoritative. Cache maintenance must not turn an accepted reset into a failed request or suppress its build.
            try {
                var pending = staging.resolve("pending");
                if (Files.exists(pending, NOFOLLOW_LINKS)) {
                    FileUtil.publishAtomically(pending, staging.resolve("accepted"));
                    RepositoryArchive.force(staging);
                }
                installAccepted(editor, staging);
            }
            catch (IOException e) {
                log.warn("Reset of {} was published, but refreshing its editor at {} failed", uri, editor, e);
            }
        }
    }

    private static Path resetDirectory(Path editor) {
        return editor.resolveSibling("." + editor.getFileName() + ".reset");
    }

    /**
     * Recover an interrupted editor reset. Remove a partly deleted checkout if Git can no longer open its HEAD or config.
     *
     * @param localPath   the path of the working copy
     * @param destination the destination of an interrupted reset
     */
    static void prepareWorkingCopy(Path localPath, Supplier<Path> destination) {
        Path gitDirectory = localPath.resolve(".git");
        try {
            recoverReset(localPath, destination);
        }
        catch (IOException e) {
            throw new GitException(e);
        }
        if (!Files.isDirectory(gitDirectory)) {
            return;
        }
        if (Files.notExists(gitDirectory.resolve(Constants.HEAD)) || Files.notExists(gitDirectory.resolve(Constants.CONFIG))) {
            log.warn("Deleting the incomplete working copy {} so that it is cloned again", localPath);
            if (!FileUtils.deleteQuietly(localPath.toFile()) && Files.exists(localPath)) {
                log.error("Could not delete the incomplete working copy {}", localPath.toAbsolutePath());
            }
        }
    }

    /** Reconcile a reset interrupted before or after retiring the previous editor. Caller holds the editor lock. */
    private static void recoverReset(Path editor, Supplier<Path> live) throws IOException {
        var staging = resetDirectory(editor);
        if (Files.notExists(staging, NOFOLLOW_LINKS)) {
            return;
        }
        if (resetWasAccepted(staging, live)) {
            installAccepted(editor, staging);
        }
        else {
            clearReset(staging);
        }
    }

    private static boolean resetWasAccepted(Path staging, Supplier<Path> live) throws IOException {
        if (!Files.isDirectory(staging, NOFOLLOW_LINKS)) {
            throw new IOException("Invalid reset directory at " + staging);
        }
        // A retired checkout in a journal from an older server also proves that publication completed.
        boolean accepted = Files.exists(staging.resolve("previous"), NOFOLLOW_LINKS) || Files.exists(staging.resolve("accepted"), NOFOLLOW_LINKS);
        var pending = staging.resolve("pending");
        if (!accepted && !Files.notExists(pending, NOFOLLOW_LINKS)) {
            var ref = Files.readAllLines(pending);
            if (ref.size() != 2 || !ref.getFirst().startsWith(Constants.R_HEADS) || !ObjectId.isId(ref.getLast())) {
                throw new IOException("Invalid reset publication record at " + pending);
            }
            try (var remote = LocalVCRepositoryStorageService.openRead(live.get())) {
                var current = remote.resolve(ref.getFirst());
                accepted = current != null && containsCommit(remote, ObjectId.fromString(ref.getLast()), current);
            }
        }
        return accepted;
    }

    private static void installAccepted(Path editor, Path staging) throws IOException {
        var previous = staging.resolve("previous");
        var candidate = staging.resolve("checkout");
        if (Files.exists(previous, NOFOLLOW_LINKS) && !Files.isDirectory(previous, NOFOLLOW_LINKS)) {
            throw new IOException("Invalid retired editor at " + previous);
        }
        if (Files.notExists(previous, NOFOLLOW_LINKS) && !Files.notExists(editor, NOFOLLOW_LINKS)) {
            FileUtil.publishAtomically(editor, previous);
            RepositoryArchive.force(staging);
            RepositoryArchive.force(editor.getParent());
        }
        if (Files.notExists(editor, NOFOLLOW_LINKS) && Files.isDirectory(candidate, NOFOLLOW_LINKS) && Files.isDirectory(candidate.resolve(".git"), NOFOLLOW_LINKS)) {
            FileUtil.publishAtomically(candidate, editor);
            RepositoryArchive.force(editor.getParent());
            RepositoryArchive.force(staging);
        }
        Files.deleteIfExists(staging.resolve("pending"));
        Files.deleteIfExists(staging.resolve("accepted"));
        RepositoryArchive.force(staging);
        // If the accepted candidate is missing, the next ordinary checkout reads the authoritative remote.
        clearReset(staging);
    }

    private static void clearReset(Path staging) throws IOException {
        FileUtils.deleteDirectory(staging.resolve("checkout").toFile());
        FileUtils.deleteDirectory(staging.resolve("previous").toFile());
        Files.deleteIfExists(staging.resolve("writing"));
        Files.deleteIfExists(staging.resolve("pending"));
        Files.deleteIfExists(staging.resolve("accepted"));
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
            recoverReset(localPath, () -> live);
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
        var branch = new BranchConfig(checkout.getConfig(), checkout.getBranch()).getTrackingBranch();
        if (branch != null && branch.startsWith(Constants.R_REMOTES + AbstractGitService.REMOTE_NAME + "/")) {
            var lastFetched = checkout.resolve(branch);
            if (lastFetched != null && containsCommit(checkout, localHead, lastFetched)) {
                return false;
            }
        }
        var published = archive.resolve(Constants.HEAD);
        return published == null || !containsCommit(archive, localHead, published);
    }

    private static boolean containsCommit(org.eclipse.jgit.lib.Repository repository, ObjectId commit, ObjectId tip) throws IOException {
        if (commit.equals(tip)) {
            return true;
        }
        try (var walk = new RevWalk(repository)) {
            return walk.isMergedInto(walk.parseCommit(commit), walk.parseCommit(tip));
        }
        catch (MissingObjectException e) {
            return false;
        }
    }
}
