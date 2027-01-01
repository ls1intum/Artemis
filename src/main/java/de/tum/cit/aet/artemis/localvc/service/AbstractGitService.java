package de.tum.cit.aet.artemis.localvc.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.CloneCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.LsRemoteCommand;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.InvalidRefNameException;
import org.eclipse.jgit.api.errors.JGitInternalException;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevSort;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.exception.GitException;

public abstract class AbstractGitService {

    private static final Logger log = LoggerFactory.getLogger(AbstractGitService.class);

    protected static final int JGIT_TIMEOUT_IN_SECONDS = 5;

    protected static final String REMOTE_NAME = "origin";

    @Value("${artemis.version-control.url}")
    protected URI localVCBaseUri;

    @Value("${artemis.version-control.default-branch:main}")
    protected String defaultBranch;

    @Value("${artemis.git.name}")
    protected String artemisGitName;

    @Value("${artemis.git.email}")
    protected String artemisGitEmail;

    protected final WorkingCopyLocks workingCopyLocks = WorkingCopyLocks.shared();

    protected AbstractGitService() {
        log.debug("file.encoding={}", Charset.defaultCharset().displayName());
        log.debug("sun.jnu.encoding={}", System.getProperty("sun.jnu.encoding"));
        log.debug("Default Charset={}", Charset.defaultCharset());
        log.debug("Default Charset in Use={}", new OutputStreamWriter(new ByteArrayOutputStream()).getEncoding());
    }

    /**
     * Creates a JGit repository instance using the provided local path and remote repository URI with specific configurations.
     * This method sets up the repository to avoid auto garbage collection and disables the use of symbolic links to enhance security.
     * It also makes sure that the default branch and HEAD are correctly configured.
     * Works for both, local checkout repositories and bare repositories (without working directory).
     * The method disables automatic garbage collection of the repository to prevent potential issues with file deletion
     * as discussed in multiple resources. It also avoids the use of symbolic links for security reasons,
     * following best practices against remote code execution vulnerabilities.
     * References:
     * <ul>
     * <li><a href="https://stackoverflow.com/questions/45266021/java-jgit-files-delete-fails-to-delete-a-file-but-file-delete-succeeds">JGit
     * Files.delete() fails to delete a file, but file.delete() succeeds</a></li>
     * <li><a href="https://git-scm.com/docs/git-gc">Git garbage collection</a></li>
     * <li><a href="https://www.eclipse.org/lists/jgit-dev/msg03734.html">How to completely disable auto GC in JGit</a></li>
     * </ul>
     *
     * @param localPath           The path to the local repository directory, not null.
     * @param remoteRepositoryUri The URI of the remote repository, not null.
     * @param defaultBranch       The name of the default branch to be checked out, not null.
     * @param isBare              Whether the repository is a bare repository (without working directory)
     * @param writeAccess         Whether we write to the repository or not. If true, the method sets the git Repo config for better performance.
     * @return The configured Repository instance.
     * @throws IOException             If an I/O error occurs during repository initialization or configuration.
     * @throws InvalidRefNameException If the provided default branch name is invalid.
     */
    @NonNull
    public static Repository linkRepositoryForExistingGit(Path localPath, LocalVCRepositoryUri remoteRepositoryUri, String defaultBranch, boolean isBare, boolean writeAccess)
            throws IOException, InvalidRefNameException {
        if (isBare && RepositoryArchive.isArchived(localPath)) {
            return openArchivedBareRepository(localPath, remoteRepositoryUri, defaultBranch, writeAccess);
        }
        // Configure a JGit repository builder for an already existing repository on disk
        FileRepositoryBuilder builder = new FileRepositoryBuilder();

        if (isBare) {
            // Bare repository: repository lives directly in localPath (no working tree), this is typically used for the "remote" repository
            builder.setBare();
            builder.setGitDir(localPath.toFile());
        }
        else {
            // Non-bare repository: working tree at localPath, metadata in .git/
            builder.setGitDir(localPath.resolve(".git").toFile());
        }

        builder.setInitialBranch(defaultBranch) // used when initializing / linking branches
                .setMustExist(true)              // fail fast if the repository does not exist
                .readEnvironment()               // honor standard GIT_* environment variables
                .findGitDir()                    // keep builder behavior consistent if GIT_DIR is set
                .setup();                        // finalize builder configuration

        Repository repository = new Repository(builder, localPath, remoteRepositoryUri);
        // Apply safe default Git configuration (GC, symlinks, commit signing, HEAD, etc.)
        // Only modify config if write access to the repository is needed
        if (writeAccess) {
            setRepoConfig(defaultBranch, repository);
        }

        return repository;
    }

    /**
     * Opens an archived repository for reading. The readers of the server work on a repository directory, so the archive is extracted to a directory next to it that is deleted
     * when the repository is closed. Cloning from a repository over the git protocol does not take this way, it reads the archive in place.
     *
     * @param localPath           the path the repository has when it is live
     * @param remoteRepositoryUri the URI of the repository
     * @param defaultBranch       the default branch
     * @param writeAccess         whether the caller wants to write, which is refused because an archived repository is read-only
     * @return the repository, which the caller has to close
     * @throws IOException             if the repository is archived and shall be written, or the archive cannot be read
     * @throws InvalidRefNameException if the default branch is invalid
     */
    private static Repository openArchivedBareRepository(Path localPath, LocalVCRepositoryUri remoteRepositoryUri, String defaultBranch, boolean writeAccess)
            throws IOException, InvalidRefNameException {
        if (writeAccess) {
            throw new IOException("The repository " + remoteRepositoryUri + " is archived and read-only");
        }
        Path extracted = RepositoryArchive.extractForReading(localPath);
        try {
            FileRepositoryBuilder builder = new FileRepositoryBuilder();
            builder.setBare().setGitDir(extracted.toFile()).setInitialBranch(defaultBranch).setMustExist(true).setup();
            return new ExtractedRepository(builder, extracted, remoteRepositoryUri);
        }
        catch (IOException | RuntimeException e) {
            FileUtils.deleteQuietly(extracted.toFile());
            throw e;
        }
    }

    /** The extracted copy of an archived repository, which is deleted when the repository is closed. */
    private static final class ExtractedRepository extends Repository {

        private final Path directory;

        private ExtractedRepository(FileRepositoryBuilder builder, Path directory, LocalVCRepositoryUri remoteRepositoryUri) throws IOException {
            super(builder, directory, remoteRepositoryUri);
            this.directory = directory;
        }

        @Override
        protected void doClose() {
            super.doClose();
            FileUtils.deleteQuietly(directory.toFile());
        }
    }

    /**
     * Configures essential repository settings for a newly created or existing Git repository.
     * <p>
     * This method adjusts several Git configuration options to ensure predictable,
     * secure, and stable behavior when the repository is used programmatically.
     * Key aspects include:
     * </p>
     *
     * <ul>
     * <li><strong>Garbage collection:</strong> Disables automatic GC, auto-detach,
     * and auto-pack operations to avoid unexpected background maintenance tasks
     * that may interfere with server-side automation or testing workflows.</li>
     *
     * <li><strong>Security hardening:</strong> Explicitly disables symbolic links
     * to prevent potential security vulnerabilities such as remote code
     * execution on systems where symlink handling may be unsafe.</li>
     *
     * <li><strong>Commit signing:</strong> Turns off automatic GPG signing, ensuring
     * consistent commit creation in environments where signing keys may not be
     * available.</li>
     *
     * <li><strong>Branch configuration:</strong> Sets the remote tracking branch
     * and merge reference for the given {@code defaultBranch} so that Git
     * operations (e.g., merges or pulls) behave correctly.</li>
     *
     * <li><strong>HEAD initialization:</strong> For empty repositories, forcefully
     * links {@code HEAD} to the default branch. This is required to ensure the
     * new branch becomes the initial checked-out branch.</li>
     * </ul>
     *
     * <p>
     * After applying all settings, the updated configuration is persisted to disk.
     * </p>
     *
     * @param defaultBranch the name of the default branch (e.g. {@code "main"})
     * @param repository    the JGit {@link Repository} to configure
     * @throws IOException if the configuration cannot be written to disk
     */
    // Every value here is a constant, so after the first call there is nothing to write. Saving anyway costs a
    // config.lock create, a write and a rename on every repository this is called for, and the repository store is on
    // NFS, where each of those is a network round trip - a 2000 student exam creates two thousand repositories in the
    // preparation phase alone. The same goes for relinking HEAD, which is only needed while it still points elsewhere.
    private static void setRepoConfig(String defaultBranch, Repository repository) throws IOException {
        StoredConfig gitRepoConfig = repository.getConfig();
        boolean changed = setInt(gitRepoConfig, ConfigConstants.CONFIG_GC_SECTION, ConfigConstants.CONFIG_KEY_AUTO, 0);
        changed |= setBoolean(gitRepoConfig, ConfigConstants.CONFIG_GC_SECTION, ConfigConstants.CONFIG_KEY_AUTODETACH, false);
        changed |= setInt(gitRepoConfig, ConfigConstants.CONFIG_GC_SECTION, ConfigConstants.CONFIG_KEY_AUTOPACKLIMIT, 0);
        changed |= setBoolean(gitRepoConfig, ConfigConstants.CONFIG_RECEIVE_SECTION, ConfigConstants.CONFIG_KEY_AUTOGC, false);

        // disable symlinks to avoid security issues such as remote code execution
        changed |= setBoolean(gitRepoConfig, ConfigConstants.CONFIG_CORE_SECTION, ConfigConstants.CONFIG_KEY_SYMLINKS, false);
        changed |= setBoolean(gitRepoConfig, ConfigConstants.CONFIG_COMMIT_SECTION, ConfigConstants.CONFIG_KEY_GPGSIGN, false);
        changed |= setBranchString(gitRepoConfig, defaultBranch, ConfigConstants.CONFIG_REMOTE_SECTION, REMOTE_NAME);
        changed |= setBranchString(gitRepoConfig, defaultBranch, ConfigConstants.CONFIG_MERGE_SECTION, "refs/heads/" + defaultBranch);

        // Important for new / empty repositories so the default branch is set correctly.
        Ref head = repository.getRefDatabase().exactRef(Constants.HEAD);
        if (head == null || !head.isSymbolic() || !("refs/heads/" + defaultBranch).equals(head.getTarget().getName())) {
            RefUpdate refUpdate = repository.getRefDatabase().newUpdate(Constants.HEAD, false);
            refUpdate.setForceUpdate(true);
            refUpdate.link("refs/heads/" + defaultBranch);
        }

        // The settings that Repository.getConfig() applies are already in memory, so setting them again above changes nothing, while the file may still hold other values
        if (changed || repository.hasUnsavedConfigOverride()) {
            gitRepoConfig.save();
            repository.markConfigOverrideSaved();
        }
    }

    /**
     * Sets an integer configuration value and reports whether that changed anything.
     *
     * @param config  the repository configuration
     * @param section the configuration section
     * @param key     the configuration key
     * @param value   the value the key has to hold
     * @return true if the key did not already hold that value
     */
    private static boolean setInt(StoredConfig config, String section, String key, int value) {
        if (readsBackAs(config, section, key, () -> config.getInt(section, null, key, value), value)) {
            return false;
        }
        config.setInt(section, null, key, value);
        return true;
    }

    /**
     * Sets a boolean configuration value and reports whether that changed anything.
     *
     * @param config  the repository configuration
     * @param section the configuration section
     * @param key     the configuration key
     * @param value   the value the key has to hold
     * @return true if the key did not already hold that value
     */
    private static boolean setBoolean(StoredConfig config, String section, String key, boolean value) {
        if (readsBackAs(config, section, key, () -> config.getBoolean(section, null, key, !value), value)) {
            return false;
        }
        config.setBoolean(section, null, key, value);
        return true;
    }

    /**
     * Whether the key is already stored with the value it has to hold, so that writing it would change nothing.
     * <p>
     * A key that is absent, or whose stored value JGit refuses to parse, reads back as something else and therefore has
     * to be written. JGit throws rather than falling back to the given default when it cannot parse a value, so a
     * repository carrying {@code gc.auto = invalid} would otherwise fail here instead of being repaired - the
     * unconditional setters this check replaced overwrote such an entry.
     *
     * @param config        the repository configuration
     * @param section       the configuration section
     * @param key           the configuration key
     * @param storedValue   reads the stored value in the type the key is written in
     * @param requiredValue the value the key has to hold
     * @param <T>           the type the key is written in
     * @return true if the key already holds that value
     */
    private static <T> boolean readsBackAs(StoredConfig config, String section, String key, Supplier<T> storedValue, T requiredValue) {
        if (config.getString(section, null, key) == null) {
            return false;
        }
        try {
            return requiredValue.equals(storedValue.get());
        }
        catch (IllegalArgumentException malformedValue) {
            return false;
        }
    }

    /**
     * Sets a string value in the branch section and reports whether that changed anything.
     *
     * @param config        the repository configuration
     * @param defaultBranch the branch the value belongs to
     * @param key           the configuration key
     * @param value         the value the key has to hold
     * @return true if the key did not already hold that value
     */
    private static boolean setBranchString(StoredConfig config, String defaultBranch, String key, String value) {
        if (value.equals(config.getString(ConfigConstants.CONFIG_BRANCH_SECTION, defaultBranch, key))) {
            return false;
        }
        config.setString(ConfigConstants.CONFIG_BRANCH_SECTION, defaultBranch, key, value);
        return true;
    }

    /**
     * Opens an existing bare repository from the filesystem. Avoids write operations for git settings necessary for new repositories
     * and ensures that the repository is set up correctly with the specified default branch.
     *
     * @param localPath         The path to the local repository directory, not null.
     * @param bareRepositoryUri The URI of the bare repository, not null.
     * @param defaultBranch     The name of the default branch to be checked out, not null.
     * @return The configured Repository instance.
     * @throws IOException             If an I/O error occurs during repository initialization or configuration.
     * @throws InvalidRefNameException If the provided default branch name is invalid.
     */
    @NonNull
    public static Repository getExistingBareRepository(Path localPath, LocalVCRepositoryUri bareRepositoryUri, String defaultBranch) throws IOException, InvalidRefNameException {
        if (RepositoryArchive.isArchived(localPath)) {
            return openArchivedBareRepository(localPath, bareRepositoryUri, defaultBranch, false);
        }
        // Open the repository from the filesystem
        FileRepositoryBuilder builder = new FileRepositoryBuilder();
        builder.setBare();
        builder.setGitDir(localPath.toFile());
        builder.setInitialBranch(defaultBranch).setMustExist(true).readEnvironment().findGitDir().setup(); // scan environment GIT_* variables

        return new Repository(builder, localPath, bareRepositoryUri);
    }

    @NonNull
    protected static Repository openCheckedOutRepositoryFromFileSystem(Path localPath, LocalVCRepositoryUri remoteRepositoryUri, String defaultBranch)
            throws IOException, InvalidRefNameException {

        return linkRepositoryForExistingGit(localPath, remoteRepositoryUri, defaultBranch, false, false);
    }

    /**
     * Get last commit hash from HEAD
     *
     * @param repoUri to get the latest hash from.
     * @return the latestHash of the given repo as a String.
     * @throws EntityNotFoundException if retrieving the latestHash from the git repo failed.
     */
    @Nullable
    public String getLastCommitHash(@Nullable LocalVCRepositoryUri repoUri) throws EntityNotFoundException {
        if (repoUri == null || repoUri.getURI() == null) {
            return null;
        }
        // Get HEAD ref of repo without cloning it locally
        try {
            log.debug("getLastCommitHash {}", repoUri);
            var headRef = remoteRefs(repoUri).get(Constants.HEAD);

            if (headRef == null) {
                return null;
            }

            ObjectId objectId = headRef.getObjectId();
            return objectId != null ? objectId.getName() : null;
        }
        catch (GitAPIException | URISyntaxException | IOException ex) {
            throw new EntityNotFoundException("Could not retrieve the last commit hash for repoUri " + repoUri + " due to the following exception: " + ex);
        }
    }

    /**
     * The refs of a repository as the remote advertises them, read from the archive if the repository is archived.
     *
     * @param repoUri the repository
     * @return the refs by name, including HEAD
     * @throws GitAPIException    if listing the refs fails
     * @throws URISyntaxException if the repository URI is invalid
     * @throws IOException        if the archive cannot be read
     */
    private Map<String, Ref> remoteRefs(LocalVCRepositoryUri repoUri) throws GitAPIException, URISyntaxException, IOException {
        URI gitUri = getGitUri(repoUri);
        if ("file".equals(gitUri.getScheme()) && RepositoryArchive.isArchived(Path.of(gitUri))) {
            try (var archived = RepositoryArchive.open(Path.of(gitUri))) {
                var refs = new HashMap<String, Ref>();
                refs.put(Constants.HEAD, archived.exactRef(Constants.HEAD));
                for (Ref ref : archived.getRefDatabase().getRefsByPrefix(Constants.R_REFS)) {
                    refs.put(ref.getName(), ref);
                }
                return refs;
            }
        }
        return lsRemoteCommand().setRemote(gitUri.toString()).callAsMap();
    }

    /**
     * Gets the last commit hash of a specific remote branch without relying on the repository's symbolic {@code HEAD}.
     *
     * @param repoUri the repository to inspect
     * @param branch  the short branch name
     * @return the branch head, or {@code null} when the repository or branch does not exist
     * @throws EntityNotFoundException if querying the remote repository fails
     */
    @Nullable
    public String getLastCommitHash(@Nullable LocalVCRepositoryUri repoUri, String branch) throws EntityNotFoundException {
        if (repoUri == null || repoUri.getURI() == null) {
            return null;
        }
        try {
            log.debug("getLastCommitHash {} branch {}", repoUri, branch);
            Ref branchRef = remoteRefs(repoUri).get(Constants.R_HEADS + branch);
            if (branchRef == null) {
                return null;
            }
            ObjectId objectId = branchRef.getObjectId();
            return objectId != null ? objectId.getName() : null;
        }
        catch (GitAPIException | URISyntaxException | IOException ex) {
            throw new EntityNotFoundException("Could not retrieve the last commit hash for branch " + branch + " of repoUri " + repoUri + " due to the following exception: " + ex);
        }
    }

    /**
     * Clones a repository and checks it out without creating symbolic links. The clone does not check out, the setting is made in the configuration of the new repository, and the
     * files are written afterwards, so that an entry that is a link becomes a plain file also in the first checkout.
     *
     * @param cloneCommand the prepared clone command
     * @throws GitAPIException if the clone or the checkout fails
     * @throws IOException     if the configuration cannot be written or the head cannot be read
     */
    protected static void cloneWithoutSymbolicLinks(CloneCommand cloneCommand) throws GitAPIException, IOException {
        try (Git git = cloneCommand.setNoCheckout(true).call()) {
            StoredConfig config = git.getRepository().getConfig();
            config.setBoolean(ConfigConstants.CONFIG_CORE_SECTION, null, ConfigConstants.CONFIG_KEY_SYMLINKS, false);
            config.save();
            // a repository without a commit has nothing to check out
            if (git.getRepository().resolve(Constants.HEAD) != null) {
                git.reset().setMode(ResetCommand.ResetType.HARD).setRef(Constants.HEAD).call();
            }
        }
    }

    /**
     * Retrieves the hash of the first commit in a bare Git repository whose commit message contains
     * a given search string. The method iterates commits in chronological order (oldest to newest)
     * to ensure that the earliest matching commit is returned.
     *
     * <p>
     * If no commit message contains the specified string, the method falls back to returning the
     * hash of the very first (oldest) commit in the repository. This guarantees that the method always
     * returns a deterministic commit reference, even when no match is found.
     *
     * <p>
     * The repository is assumed to be a bare Git repository (i.e., without a working tree).
     * The method opens it directly using {@link FileRepositoryBuilder} and performs a {@link RevWalk}
     * to traverse commit history starting from all available branch heads.
     *
     * <p>
     * Algorithmic details:
     * <ul>
     * <li>Commits are sorted in ascending chronological order using {@code RevSort.REVERSE}.</li>
     * <li>The iteration stops immediately when a commit message containing the given substring is found.</li>
     * <li>If no such commit exists, the first (oldest) commit encountered is returned as a fallback.</li>
     * <li>The method operates in O(N) time, where N is the number of commits, but performs efficiently
     * even for hundreds of commits (a few milliseconds for ~200 commits).</li>
     * </ul>
     *
     * @param repository the Git repository (bare) to search within.
     * @param message    the commit message substring to search for (case-sensitive).
     * @return the commit hash as a String of the first commit whose message contains {@code message},
     *         or the commit hash of the oldest commit if no match is found;
     *         or {@code null} if the repository URI is invalid or inaccessible.
     * @throws EntityNotFoundException if the repository cannot be opened or traversed.
     */
    @Nullable
    public String getFirstCommitWithMessage(Repository repository, String message) throws EntityNotFoundException {

        try {
            try (RevWalk walk = new RevWalk(repository)) {

                // Sort oldest → newest
                walk.sort(RevSort.COMMIT_TIME_DESC, true);
                walk.sort(RevSort.REVERSE, true);

                // Mark all branch heads as starting points
                for (Ref ref : repository.getRefDatabase().getRefsByPrefix(Constants.R_HEADS)) {
                    ObjectId tip = ref.getObjectId();
                    if (tip != null) {
                        walk.markStart(walk.parseCommit(tip));
                    }
                }

                RevCommit firstCommit = null;

                for (RevCommit commit : walk) {
                    // Remember the first (oldest) commit as fallback
                    if (firstCommit == null) {
                        firstCommit = commit;
                    }

                    String msg = commit.getFullMessage();
                    if (msg != null && msg.contains(message)) {
                        return commit.getId().getName(); // Found a match, return early
                    }
                }

                // Fallback: return the first (oldest) commit if no message matched
                if (firstCommit != null) {
                    return firstCommit.getId().getName();
                }

                return null;
            }
        }
        catch (Exception ex) {
            throw new EntityNotFoundException(
                    "Could not retrieve the commit hash with message '" + message + "' for repository " + repository.getRemoteRepositoryUri() + ": " + ex);
        }
    }

    public String getGitUriAsString(LocalVCRepositoryUri vcsRepositoryUri) throws URISyntaxException {
        return getGitUri(vcsRepositoryUri).toString();
    }

    protected abstract URI getGitUri(LocalVCRepositoryUri vcsRepositoryUri) throws URISyntaxException;

    protected static URI getSshUri(LocalVCRepositoryUri vcsRepositoryUri, Optional<String> sshUrlTemplate) throws URISyntaxException {
        URI templateUri = new URI(sshUrlTemplate.orElseThrow());
        // Example: ssh://git@artemis.tum.de:2222/se2021w07h02/se2021w07h02-ga27yox.git
        final var repositoryUri = vcsRepositoryUri.getURI();
        final var path = repositoryUri.getPath();
        return new URI(templateUri.getScheme(), templateUri.getUserInfo(), templateUri.getHost(), templateUri.getPort(), path, null, repositoryUri.getFragment());
    }

    /**
     * Deletes a local repository folder.
     * <p>
     * The folder is first renamed to a sibling and only then deleted. On a network file system, files that are still open (e.g. by another instance of the same
     * repository) cannot be removed, so deleting in place can fail half-way and leave a folder without HEAD and config behind that still looks like a repository.
     * A rename also works with open files and frees the path at once, so a failure to delete the renamed folder no longer affects the repository.
     *
     * @param repository Local Repository Object.
     * @throws IOException if the repository folder could neither be renamed nor deleted.
     */
    public void deleteLocalRepository(@NonNull Repository repository) throws IOException {
        Path repoPath = repository.getLocalPath();
        // if repository is not closed, it causes weird IO issues when trying to delete the repository again
        // java.io.IOException: Unable to delete file: ...\.git\objects\pack\...
        repository.closeBeforeDelete();
        if (Files.notExists(repoPath)) {
            return;
        }
        Path renamedPath = repoPath.resolveSibling(repoPath.getFileName() + ".deleted-" + UUID.randomUUID());
        // A plain rename within the same folder: unlike a move, it never falls back to copying and deleting
        if (!repoPath.toFile().renameTo(renamedPath.toFile())) {
            log.warn("Could not rename the repository folder {} before deleting it, deleting it in place", repoPath);
            FileUtils.deleteDirectory(repoPath.toFile());
            log.debug("Deleted Repository at {}", repoPath);
            return;
        }
        try {
            FileUtils.deleteDirectory(renamedPath.toFile());
            log.debug("Deleted Repository at {}", repoPath);
        }
        catch (IOException e) {
            log.warn("Could not delete the renamed repository folder {} of {}: {}", renamedPath, repoPath, e.getMessage());
        }
    }

    /**
     * Returns the checked-out repository's current local HEAD. Unlike {@link #getLastCommitHash(LocalVCRepositoryUri)}, this reads the exact working copy after checkout/pull and
     * after a local commit, avoiding a second remote read that could observe an unrelated concurrent push.
     *
     * @param repository the checked-out repository
     * @return the local HEAD commit hash, or {@code null} when the repository has no HEAD yet
     * @throws IOException if HEAD cannot be resolved
     */
    public String getLocalHeadHash(Repository repository) throws IOException {
        ObjectId head = repository.resolve(Constants.HEAD);
        return head == null ? null : head.name();
    }

    protected static void assertPushAccepted(Iterable<PushResult> pushResults, String remoteRef) throws TransportException {
        boolean foundTargetRef = false;
        for (PushResult pushResult : pushResults) {
            for (RemoteRefUpdate update : pushResult.getRemoteUpdates()) {
                if (!remoteRef.equals(update.getRemoteName())) {
                    continue;
                }
                foundTargetRef = true;
                if (update.getStatus() != RemoteRefUpdate.Status.OK && update.getStatus() != RemoteRefUpdate.Status.UP_TO_DATE) {
                    throw new TransportException("Leased push of " + remoteRef + " was rejected with status " + update.getStatus() + ": " + update.getMessage());
                }
            }
        }
        if (!foundTargetRef) {
            throw new TransportException("Push result did not contain an update for " + remoteRef);
        }
    }

    protected static Path workingCopyPath(Repository repo) {
        return repo.isBare() ? repo.getDirectory().toPath() : repo.getWorkTree().toPath();
    }

    /**
     * Stages all changes in the repository, including new, modified, and deleted files.
     *
     * <p>
     * The method first updates the index for deleted files (using {@code setUpdate(true)})
     * and then stages new or modified files. It returns {@code true} if any files were staged
     * (i.e., if there were changes in the working tree that were added to the index),
     * or {@code false} if the repository was already clean.
     *
     * <p>
     * This operation is safe for both normal and bare repositories.
     *
     * @param repo the local {@link Repository} to stage changes in.
     * @return {@code true} if any changes were staged, {@code false} if nothing changed.
     * @throws GitAPIException if staging fails.
     */
    public boolean stageAllChanges(Repository repo) throws GitAPIException {
        return workingCopyLocks.withLock(workingCopyPath(repo), () -> {
            try (Git git = new Git(repo)) {
                // Check repository status before staging
                Status preStatus = git.status().call();
                boolean hasChanges = !preStatus.isClean();

                if (hasChanges) {
                    // Stage deleted files
                    git.add().setUpdate(true).addFilepattern(".").call();

                    // Stage new and modified files
                    git.add().addFilepattern(".").call();
                }

                // Return true only if there were any changes to stage
                return hasChanges;
            }
        });
    }

    /**
     * Checks if no differences exist between the working-tree, the index, and the current HEAD.
     *
     * @param repo Local Repository Object.
     * @return True if the status is clean
     * @throws GitAPIException if the state of the repository could not be retrieved.
     */
    public boolean isWorkingCopyClean(Repository repo) throws GitAPIException {
        try (Git git = new Git(repo)) {
            Status status = git.status().call();
            return status.isClean();
        }
    }

    protected abstract LsRemoteCommand lsRemoteCommand();

    /**
     * The identity that the server configures for commits it makes itself, {@code artemis.git.name} and {@code artemis.git.email}.
     *
     * @return the placeholder identity
     */
    public PersonIdent getPlaceholderIdentity() {
        return new PersonIdent(artemisGitName, artemisGitEmail);
    }

    /**
     * Refreshes the editor after a final push before archiving. Only fast-forward the same branch to preserve local edits.
     *
     * @param repository the existing working copy
     * @throws GitAPIException if fetching or updating the working copy fails
     */
    protected void pullFromArchivedOrigin(Repository repository) throws GitAPIException {
        String branch = fetchFromArchivedOrigin(repository);
        try (Git git = new Git(repository)) {
            if (branch != null && branch.equals(repository.getBranch())) {
                Ref tip = repository.exactRef(Constants.R_REMOTES + REMOTE_NAME + "/" + branch);
                if (!git.merge().include(tip).setFastForward(MergeCommand.FastForwardMode.FF_ONLY).call().getMergeStatus().isSuccessful()) {
                    throw new GitException("Cannot fast-forward the working copy to the archived submission");
                }
            }
        }
        catch (IOException e) {
            throw new GitException(e);
        }
    }

    /**
     * Brings the remote-tracking refs of a working copy up to date with its archived origin.
     * <p>
     * An archive never changes, but the working copy can be older than the last push before the repository was archived. Only then the archive is extracted and fetched
     * from, a working copy that already has the head of the archive is left as it is.
     *
     * @param repo Local Repository Object.
     * @return name of the branch the head of the archive points to, or null if the archive is empty
     */
    protected String fetchFromArchivedOrigin(Repository repo) throws GitAPIException {
        Path extracted = null;
        try {
            Path origin = Path.of(getGitUri(repo.getRemoteRepositoryUri()));
            String branch;
            try (var archive = RepositoryArchive.open(origin)) {
                Ref head = archive.exactRef(Constants.HEAD);
                if (head == null || head.getObjectId() == null) {
                    return null;
                }
                String fullName = head.getTarget().getName();
                branch = fullName.startsWith(Constants.R_HEADS) ? fullName.substring(Constants.R_HEADS.length()) : fullName;
                Ref tracked = repo.exactRef(Constants.R_REMOTES + REMOTE_NAME + "/" + branch);
                if (tracked != null && head.getObjectId().equals(tracked.getObjectId())) {
                    return branch;
                }
            }
            extracted = RepositoryArchive.extractForReading(origin);
            try (Git git = new Git(repo)) {
                git.fetch().setRemote(extracted.toUri().toString()).setRefSpecs(new RefSpec("+" + Constants.R_HEADS + "*:" + Constants.R_REMOTES + REMOTE_NAME + "/*"))
                        .setRemoveDeletedRefs(true).call();
            }
            return branch;
        }
        catch (IOException | URISyntaxException e) {
            throw new JGitInternalException("Cannot read the archived origin of " + repo.getLocalPath(), e);
        }
        finally {
            if (extracted != null) {
                FileUtils.deleteQuietly(extracted.toFile());
            }
        }
    }

    /**
     * Removes all remote configurations and their associated tracking branches from a Git repository.
     * <p>
     * This method performs a complete cleanup of remote-related data by:
     * <ol>
     * <li>Removing each remote configuration (e.g., "origin") from the repository</li>
     * <li>Deleting all remote tracking branches (refs under "refs/remotes/") for each remote</li>
     * </ol>
     * This is particularly useful when anonymizing repositories for export, as remote URLs
     * may contain sensitive information about the repository's origin or student identity.
     * </p>
     * <p>
     * Note: JGit's {@code remoteRemove()} does not automatically clean up remote tracking branches,
     * so this method manually deletes them to ensure complete removal.
     * </p>
     *
     * @param repository the JGit Git instance wrapping the repository to clean
     * @throws IOException     if an I/O error occurs when accessing the ref database
     * @throws GitAPIException if a JGit operation fails while listing or removing remotes
     */
    public void removeRemotes(Git repository) throws IOException, GitAPIException {
        for (RemoteConfig remote : repository.remoteList().call()) {
            // Remove the remote configuration (e.g., [remote "origin"] section in .git/config)
            repository.remoteRemove().setRemoteName(remote.getName()).call();

            // JGit does not automatically delete remote tracking branches when removing a remote,
            // so we must manually find and delete all refs under refs/remotes/<remote-name>/
            for (Ref ref : repository.getRepository().getRefDatabase().getRefs()) {
                if (ref.getName().startsWith("refs/remotes/" + remote.getName())) {
                    RefUpdate update = repository.getRepository().updateRef(ref.getName());
                    update.setForceUpdate(true);
                    update.delete();
                }
            }
        }
    }

    /**
     * Convenience method that removes all remotes from a repository and handles resource cleanup.
     * <p>
     * This is a wrapper around {@link #removeRemotes(Git)} that:
     * <ul>
     * <li>Creates a Git instance from the repository</li>
     * <li>Removes all remotes and their tracking branches</li>
     * <li>Handles exceptions gracefully (logs warnings instead of throwing)</li>
     * <li>Ensures the repository is properly closed afterward</li>
     * </ul>
     * </p>
     *
     * @param repository the repository from which to remove all remotes
     * @see #removeRemotes(Git)
     */
    public void removeRemotesFromRepository(Repository repository) {
        try (Git gitRepo = new Git(repository)) {
            removeRemotes(gitRepo);
        }
        catch (EntityNotFoundException | GitAPIException | JGitInternalException | IOException ex) {
            log.warn("Cannot remove the remotes of the repo {} due to the following exception: {}", repository.getLocalPath(), ex.getMessage());
        }
        finally {
            repository.close();
        }
    }
}
