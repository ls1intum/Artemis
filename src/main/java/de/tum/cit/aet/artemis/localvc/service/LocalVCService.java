package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALVC;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.UUID;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryCache;
import org.eclipse.jgit.util.FS;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCInternalException;
import de.tum.cit.aet.artemis.localvc.service.vcs.AbstractVersionControlService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.TemplateProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.UriService;

/**
 * Implementation of VersionControlService for the local VC server.
 */
@Lazy
@Service
@Profile(PROFILE_LOCALVC)
public class LocalVCService extends AbstractVersionControlService {

    private static final Logger log = LoggerFactory.getLogger(LocalVCService.class);

    /** Marks a broken repository that was moved aside so a copy can recreate it, see {@link #quarantineBrokenRepository}. */
    private static final String QUARANTINE_DIRECTORY_SUFFIX = ".broken-";

    @Value("${artemis.version-control.default-branch:main}")
    protected String defaultBranch;

    @Value("${artemis.version-control.url}")
    private URI localVCBaseUri;

    @Value("${artemis.version-control.local-vcs-repo-path}")
    private Path localVCBasePath;

    public LocalVCService(UriService uriService, BareGitRepositoryService bareGitRepositoryService,
            ProgrammingExerciseStudentParticipationRepository studentParticipationRepository, ProgrammingExerciseRepository programmingExerciseRepository,
            TemplateProgrammingExerciseParticipationRepository templateProgrammingExerciseParticipationRepository,
            ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository) {
        super(bareGitRepositoryService, uriService, studentParticipationRepository, programmingExerciseRepository, templateProgrammingExerciseParticipationRepository,
                programmingExerciseBuildConfigRepository);
    }

    /**
     * Delete the entire project including all repositories for a given project key.
     *
     * @param projectKey of the project that should be deleted.
     * @throws LocalVCInternalException if the project cannot be deleted.
     */
    @Override
    public void deleteProject(String projectKey) {
        // Validate that the resolved path is a direct child of the configured local VC base directory before accessing the file system.
        // Requiring a direct child rejects values such as "", ".", "ABC/.." (which resolve to the base itself) and nested or escaping paths.
        Path basePath = localVCBasePath.normalize();
        Path projectPath = localVCBasePath.resolve(projectKey).normalize();
        if (!projectPath.startsWith(basePath) || !basePath.equals(projectPath.getParent())) {
            throw new LocalVCInternalException("Resolved project path is outside the local VC base path for project key: " + projectKey);
        }
        try (var ignored = LocalVCRepositoryStorageService.deleteProject(projectPath)) {
            FileUtils.deleteDirectory(projectPath.toFile());
        }
        catch (IOException e) {
            throw new LocalVCInternalException("Could not delete project " + projectKey, e);
        }
    }

    /**
     * Delete the repository at the given repository URI
     *
     * @param localVCRepositoryUri of the repository that should be deleted
     * @throws LocalVCInternalException if the repository cannot be deleted
     */
    @Override
    public void deleteRepository(LocalVCRepositoryUri localVCRepositoryUri) {

        // Validate that the resolved repository path is a direct child of its project directory within the local VC base directory before accessing the file system.
        Path basePath = localVCBasePath.normalize();
        Path expectedProjectPath = basePath.resolve(localVCRepositoryUri.getProjectKey()).normalize();
        Path localRepositoryPath = localVCRepositoryUri.getLocalRepositoryPath(localVCBasePath).normalize();
        if (!localRepositoryPath.startsWith(basePath) || !expectedProjectPath.equals(localRepositoryPath.getParent())) {
            throw new LocalVCInternalException("Resolved repository path is outside the local VC base path.");
        }

        try (var ignored = LocalVCRepositoryStorageService.transition(localRepositoryPath)) {
            RepositoryArchive.recover(localRepositoryPath);
            Files.deleteIfExists(RepositoryArchive.zipPath(localRepositoryPath));
            FileUtils.deleteDirectory(localRepositoryPath.toFile());
        }
        catch (IOException e) {
            throw new LocalVCInternalException("Could not delete repository at " + localRepositoryPath, e);
        }
    }

    /**
     * Get the LocalVCRepositoryUri for the given project key and repository slug
     *
     * @param projectKey     The project key
     * @param repositorySlug The repository slug
     * @return The LocalVCRepositoryUri
     * @throws LocalVCInternalException if the repository URI cannot be constructed
     */
    @Override
    public LocalVCRepositoryUri getCloneRepositoryUri(String projectKey, String repositorySlug) {
        return new LocalVCRepositoryUri(localVCBaseUri, projectKey, repositorySlug);
    }

    /**
     * Check if a project already exists in the file system to make sure the new projectKey is unique.
     *
     * @param projectKey  to check if a project with this unique key already exists.
     * @param projectName to check if a project with the same name already exists.
     * @return true or false depending on whether the respective folder exists.
     */
    @Override
    public boolean checkIfProjectExists(String projectKey, String projectName) {
        // Try to find the folder in the file system. If it is not found, return false.
        // Validate that the resolved path is a direct child of the configured local VC base directory before accessing the file system.
        Path basePath = localVCBasePath.normalize();
        Path projectPath = localVCBasePath.resolve(projectKey).normalize();
        if (!projectPath.startsWith(basePath) || !basePath.equals(projectPath.getParent())) {
            throw new LocalVCInternalException("Resolved project path is outside the local VC base path for project key: " + projectKey);
        }
        return Files.exists(projectPath);
    }

    @Override
    protected boolean repositoryExists(LocalVCRepositoryUri repositoryUri) {
        Path repositoryPath = resolveContainedRepositoryPath(repositoryUri);
        if (repositoryPath == null) {
            throw new LocalVCInternalException("Resolved repository path is outside the local VC base path.");
        }
        if (Files.notExists(repositoryPath.getParent())) {
            return false;
        }
        try (var lease = LocalVCRepositoryStorageService.admit(repositoryPath)) {
            return Files.exists(repositoryPath) || LocalVCRepositoryStorageService.archived(repositoryPath, lease);
        }
        catch (IOException e) {
            throw new LocalVCInternalException("Could not check whether the repository exists at " + repositoryPath, e);
        }
    }

    @Override
    protected boolean quarantineBrokenRepository(LocalVCRepositoryUri repositoryUri) {
        Path repositoryPath = resolveContainedRepositoryPath(repositoryUri);
        if (repositoryPath == null) {
            throw new LocalVCInternalException("Resolved repository path is outside the local VC base path.");
        }
        // A sibling, so the rename stays within one file system, and without the ".git" suffix a repository URL resolves to, so the leftover cannot be served while it is
        // waiting to be deleted.
        Path quarantinePath = repositoryPath.resolveSibling(repositoryPath.getFileName() + QUARANTINE_DIRECTORY_SUFFIX + UUID.randomUUID());
        try (var ignored = LocalVCRepositoryStorageService.transition(repositoryPath)) {
            RepositoryArchive.recover(repositoryPath);
            boolean archived = LocalVCRepositoryStorageService.archived(repositoryPath);
            if (BareGitRepositoryService.isBareRepositoryHealthy(repositoryPath, archived)) {
                return false;
            }
            Path generation = archived ? RepositoryArchive.zipPath(repositoryPath) : repositoryPath;
            if (archived) {
                try (var contents = ArchiveContents.open(generation)) {
                    contents.verifyEmptyForRepair();
                }
            }
            else if (Files.readAttributes(generation, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory()) {
                verifyEmptyLiveRepository(generation);
            }
            FileUtil.publishAtomically(generation, quarantinePath);
        }
        catch (NoSuchFileException alreadyTakenByAnotherRequest) {
            return false;
        }
        catch (IOException e) {
            throw new LocalVCInternalException("Could not move the broken repository at " + repositoryPath + " aside", e);
        }
        // Only this call can reach the quarantined directory, so deleting it can never take a repository another request owns. A leftover here costs disk space and nothing
        // else, which is why a failure to remove it does not fail the copy that is about to succeed.
        if (!FileUtils.deleteQuietly(quarantinePath.toFile())) {
            log.warn("Could not delete the broken repository moved aside to {}", quarantinePath);
        }
        return true;
    }

    /** A push or a restore can leave tags, reflogs or unreachable objects in a live repository with no branches. */
    private static void verifyEmptyLiveRepository(Path directory) throws IOException {
        var skeleton = Set.of(directory.resolve(Constants.HEAD), directory.resolve("config"));
        try (var paths = Files.find(directory, Integer.MAX_VALUE, (path, attrs) -> !attrs.isDirectory() && !(attrs.isRegularFile() && skeleton.contains(path)))) {
            if (paths.findAny().isPresent()) {
                throw new IOException("Branchless repository contains data at " + directory);
            }
        }
    }

    @Override
    public boolean isValidGitRepository(LocalVCRepositoryUri repositoryUri) {
        // A stored URI that resolves outside the base path is exactly the kind of broken URI this check exists to detect, so it is reported as invalid rather than
        // throwing: callers use the result to fall back to a repaired, canonical URI.
        Path repositoryPath = resolveContainedRepositoryPath(repositoryUri);
        if (repositoryPath == null || Files.notExists(repositoryPath.getParent())) {
            return false;
        }
        try (var lease = LocalVCRepositoryStorageService.admit(repositoryPath)) {
            if (lease.isLiveDirectory(repositoryPath)) {
                return RepositoryCache.FileKey.isGitRepository(repositoryPath.toFile(), FS.DETECTED);
            }
            if (!LocalVCRepositoryStorageService.archived(repositoryPath)) {
                return false;
            }
            // Opening the archived adapter validates its manifest, config and refs without reading the object packs.
            try (var ignored = RepositoryArchive.open(repositoryPath)) {
                return true;
            }
            catch (IOException e) {
                log.debug("Unreadable archived repository at {}", repositoryPath, e);
                return false;
            }
        }
        catch (IOException e) {
            throw new LocalVCInternalException("Could not check the repository at " + repositoryPath, e);
        }
    }

    /**
     * Resolves the local path of a repository and validates that it stays inside the configured local VC base directory.
     * <p>
     * {@link LocalVCRepositoryUri} parses the project key out of the URI, and a malformed stored URI can yield a traversal segment such as {@code ..}. Every caller
     * that touches the file system or hands the path to JGit must therefore check that the resolved path is a direct child of its own project directory below the
     * base path, and must do so on the normalized path so that traversal segments cannot slip through.
     *
     * @param repositoryUri the repository URI to resolve
     * @return the normalized repository path, or null if it would leave the local VC base path
     */
    private Path resolveContainedRepositoryPath(LocalVCRepositoryUri repositoryUri) {
        Path basePath = localVCBasePath.normalize();
        Path expectedProjectPath = basePath.resolve(repositoryUri.getProjectKey()).normalize();
        Path repositoryPath = repositoryUri.getLocalRepositoryPath(localVCBasePath).normalize();
        if (!repositoryPath.startsWith(basePath) || !expectedProjectPath.equals(repositoryPath.getParent())) {
            return null;
        }
        return repositoryPath;
    }

    /**
     * Create a new project
     *
     * @param programmingExercise the programming exercise for which the local git
     *                                Project should be created
     * @throws LocalVCInternalException if the project could not be created
     */
    @Override
    public void createProjectForExercise(ProgrammingExercise programmingExercise) {
        String projectKey = programmingExercise.getProjectKey();
        // Validate that the resolved path is a direct child of the configured local VC base directory before accessing the file system.
        Path basePath = localVCBasePath.normalize();
        Path projectPath = localVCBasePath.resolve(projectKey).normalize();
        if (!projectPath.startsWith(basePath) || !basePath.equals(projectPath.getParent())) {
            throw new LocalVCInternalException("Resolved project path is outside the local VC base path for project key: " + projectKey);
        }
        try {
            // Create a directory that will contain all repositories.
            Files.createDirectories(projectPath);
            log.debug("Created folder for local git project at {}", projectPath);
        }
        catch (IOException e) {
            throw new LocalVCInternalException("Error while creating local VC project.", e);
        }
    }

    /**
     * Create a new repository for the given project key and repository slug
     *
     * @param projectKey     The project key of the parent project
     * @param repositorySlug The name for the new repository
     * @throws LocalVCInternalException if the repository could not be created
     */
    @Override
    public void createRepository(String projectKey, String repositorySlug) {
        LocalVCRepositoryUri localVCRepositoryUri = new LocalVCRepositoryUri(localVCBaseUri, projectKey, repositorySlug);

        // Validate that the resolved repository path is a direct child of its project directory within the local VC base directory before accessing the file system.
        Path basePath = localVCBasePath.normalize();
        Path expectedProjectPath = basePath.resolve(projectKey).normalize();
        Path remoteDirPath = localVCRepositoryUri.getLocalRepositoryPath(localVCBasePath).normalize();
        if (!remoteDirPath.startsWith(basePath) || !expectedProjectPath.equals(remoteDirPath.getParent())) {
            throw new LocalVCInternalException("Resolved repository path is outside the local VC base path.");
        }

        try (var ignored = LocalVCRepositoryStorageService.admitCreation(remoteDirPath)) {
            RepositoryArchive.recover(remoteDirPath);
            if (LocalVCRepositoryStorageService.archived(remoteDirPath)) {
                return;
            }
            Files.createDirectories(remoteDirPath);

            // Create a bare local repository with JGit.
            try (Git git = Git.init().setDirectory(remoteDirPath.toFile()).setBare(true).call()) {
                // Change the default branch to the Artemis default branch.
                Repository repository = git.getRepository();
                RefUpdate refUpdate = repository.getRefDatabase().newUpdate(Constants.HEAD, false);
                refUpdate.setForceUpdate(true);
                refUpdate.link("refs/heads/" + defaultBranch);
            }
            log.debug("Created local git repository {} in folder {}", repositorySlug, remoteDirPath);
        }
        catch (GitAPIException | IOException e) {
            log.error("Could not create local git repo {} at location {}", repositorySlug, remoteDirPath, e);
            throw new LocalVCInternalException("Error while creating local git project.", e);
        }
    }

    @Override
    public boolean repositoryUriIsValid(@Nullable LocalVCRepositoryUri repositoryUri) {
        if (repositoryUri == null || repositoryUri.getURI() == null) {
            return false;
        }

        try {
            new LocalVCRepositoryUri(repositoryUri.toString());
        }
        catch (LocalVCInternalException e) {
            return false;
        }

        return true;
    }
}
