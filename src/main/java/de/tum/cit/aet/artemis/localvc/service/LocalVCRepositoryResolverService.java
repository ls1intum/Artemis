package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALVC;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.errors.RepositoryNotFoundException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.ServiceMayNotContinueException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.util.TimeLogUtil;

/**
 * Finds the bare repositories of the local version control on disk and reads what a git request or a repository path says about them.
 */
@Lazy
@Service
@Profile(PROFILE_LOCALVC)
public class LocalVCRepositoryResolverService {

    private static final Logger log = LoggerFactory.getLogger(LocalVCRepositoryResolverService.class);

    /** A carriage return or a line feed, replaced so that a logged path cannot forge a second log line. */
    private static final Pattern LINE_BREAK = Pattern.compile("[\\r\\n]");

    /** The git service suffix of a request path, which is not part of the repository path. */
    private static final Pattern GIT_SERVICE_SUFFIX = Pattern.compile("/(info/refs|git-(upload|receive)-pack)$");

    @Value("${artemis.version-control.url}")
    private URI localVCBaseUri;

    @Value("${artemis.version-control.local-vcs-repo-path}")
    private Path localVCBasePath;

    /**
     * Resolves the repository for the given path by creating a JGit repository and opening the local repository.
     * <p>
     * The returned {@link Repository} remains open after this method returns.
     * It is the caller's responsibility to close it when no longer needed.
     * <strong>Do not</strong> use try-with-resources inside this method, as that would close the repository
     * before the caller can use it.
     *
     * @param repositoryPath the path of the repository, as parsed out of the URL (everything after /git).
     * @return the opened repository instance.
     * @throws RepositoryNotFoundException    if the repository could not be found.
     * @throws ServiceMayNotContinueException if storage is temporarily busy
     */
    public Repository resolveRepository(String repositoryPath) throws RepositoryNotFoundException, ServiceMayNotContinueException {
        long timeNanoStart = System.nanoTime();
        // Sanitize once for all log statements to prevent CRLF injection
        String sanitizedPath = LINE_BREAK.matcher(repositoryPath).replaceAll("_");

        // Find the local repository depending on the name.
        Path normalizedBasePath = localVCBasePath.normalize();
        Path repositoryDir = normalizedBasePath.resolve(repositoryPath).normalize();

        // Prevent path traversal attacks by ensuring the resolved path stays within the base path
        if (!repositoryDir.startsWith(normalizedBasePath)) {
            log.error("Blocked path traversal attempt for repository path: {}", sanitizedPath);
            throw new RepositoryNotFoundException(repositoryPath);
        }

        log.debug("Path to resolve repository from: {}", sanitizedPath);
        try {
            Path live = checkedRepositoryPath(repositoryPath);
            Repository repository = LocalVCRepositoryStorageService.openRead(live);
            // Enable pushing without credentials, authentication is handled by the LocalVCPushFilter.
            repository.getConfig().setBoolean("http", null, "receivepack", true);

            if (log.isDebugEnabled()) {
                log.debug("Resolving repository for repository {} took {}", sanitizedPath, TimeLogUtil.formatDurationFrom(timeNanoStart));
            }
            return repository;
        }
        catch (RepositoryStorageLocks.BusyException e) {
            throw new ServiceMayNotContinueException("Repository is busy. Retry the Git request.", e, HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        }
        catch (NoSuchFileException e) {
            if (Files.isDirectory(normalizedBasePath)) {
                log.warn("Could not find local repository with name {}", sanitizedPath);
            }
            else {
                log.error("Could not find local repository with name {}, the storage of the repositories may be unavailable", sanitizedPath);
            }
            throw new RepositoryNotFoundException(repositoryPath, e);
        }
        catch (IOException e) {
            log.error("Unable to open local repository {}", sanitizedPath);
            throw new RepositoryNotFoundException(repositoryPath, e);
        }
    }

    /** Distinguish a missing remote from an authorization inventory error without opening either representation. */
    boolean isMissing(String name) {
        try {
            Path live = checkedRepositoryPath(name);
            return Files.isDirectory(localVCBasePath) && Files.notExists(live) && Files.notExists(RepositoryArchive.zipPath(live));
        }
        catch (IOException e) {
            return false;
        }
    }

    /**
     * Validate the public key for a live or archived repository.
     *
     * @param name project and repository name relative to the store
     * @return path of the repository on the configured volume
     */
    public Path checkedRepositoryPath(String name) throws IOException {
        Path relative = Path.of(name);
        if (relative.isAbsolute() || !relative.normalize().equals(relative) || relative.getNameCount() != 2 || !name.endsWith(".git")) {
            throw new RepositoryNotFoundException(name);
        }
        Path base = localVCBasePath.toAbsolutePath().normalize();
        Path live = base.resolve(relative);
        if (Files.isSymbolicLink(live.getParent()) || Files.isSymbolicLink(live)) {
            throw new RepositoryNotFoundException(name);
        }
        return live;
    }

    /**
     * Parses the repository a git request addresses, ignoring the git service suffix of its path.
     *
     * @param request the git request
     * @return the repository URI
     */
    public LocalVCRepositoryUri parseRepositoryUri(HttpServletRequest request) {
        String path = request.getRequestURI();
        String normalizedPath = GIT_SERVICE_SUFFIX.matcher(path).replaceFirst("");
        return new LocalVCRepositoryUri(localVCBaseUri, Path.of(normalizedPath));
    }

    /**
     * Parses the repository a path points to.
     *
     * @param repositoryPath the path of the repository, below the base path of the repositories
     * @return the repository URI
     */
    public LocalVCRepositoryUri parseRepositoryUri(Path repositoryPath) {
        return new LocalVCRepositoryUri(localVCBaseUri, repositoryPath);
    }

    /**
     * Retrieves the latest commit hash from the given repository.
     *
     * @param localVCRepositoryUri The {@link LocalVCRepositoryUri} representing the repository location.
     * @return The latest commit hash as a string, or an empty string if retrieval fails.
     */
    public String getCommitHash(LocalVCRepositoryUri localVCRepositoryUri) {
        try {
            String repositoryPath = localVCRepositoryUri.getRelativeRepositoryPath().toString();
            try (Repository repository = resolveRepository(repositoryPath)) {
                return getLatestCommitHash(repository);
            }
        }
        catch (GitAPIException | IOException e) {
            log.warn("Failed to obtain commit hash for repository {}. Error: {}", localVCRepositoryUri.getRelativeRepositoryPath(), e.getMessage());
        }
        return "";
    }

    /**
     * Read the live HEAD for a refused transfer without opening any archive.
     *
     * @param uri URI from the access audit
     * @return commit hash, or an empty string if unavailable
     */
    public String getLiveCommitHash(LocalVCRepositoryUri uri) {
        try {
            Path live = checkedRepositoryPath(uri.getRelativeRepositoryPath().toString());
            try (var pin = LocalVCRepositoryStorageService.tryAdmitForAudit(live)) {
                if (pin != null && !pin.needsRecovery(live) && pin.isLiveDirectory(live)) {
                    try (var repository = FileRepositoryBuilder.create(live.toFile())) {
                        var head = repository.resolve(Constants.HEAD);
                        return head == null ? "" : head.name();
                    }
                }
            }
        }
        catch (IOException e) {
            log.debug("Could not read HEAD for a refused transfer", e);
        }
        return "";
    }

    /**
     * Reads the hash of the newest commit of a repository.
     *
     * @param repository the repository to read
     * @return the hash of the latest commit
     * @throws GitAPIException if the log of the repository cannot be read
     */
    public String getLatestCommitHash(Repository repository) throws GitAPIException {
        try (Git git = new Git(repository)) {
            RevCommit latestCommit = git.log().setMaxCount(1).call().iterator().next();
            return latestCommit.getName();
        }
    }
}
