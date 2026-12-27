package de.tum.cit.aet.artemis.localvc.service;

import java.nio.file.Files;
import java.nio.file.Path;

import de.tum.cit.aet.artemis.programming.exception.MissingRepositoryException;

/**
 * Checks of the bare repositories in the storage of the server.
 */
final class RepositoryStorage {

    private RepositoryStorage() {
    }

    /**
     * A clone of or a pull from a repository that does not exist fails with "Invalid remote: origin", which reached the client as an error of the server. The
     * repository only counts as missing if the storage of the repositories is there: when the storage itself is unavailable, the clone or pull fails as before.
     *
     * @param repositoryUri   the repository
     * @param localVCBasePath the storage of the repositories, as configured
     * @throws MissingRepositoryException if the storage exists but the repository does not
     */
    static void requireExistingRepository(LocalVCRepositoryUri repositoryUri, Path localVCBasePath) {
        if (isMissing(repositoryUri, localVCBasePath)) {
            throw new MissingRepositoryException("The repository " + repositoryUri.repositorySlug() + " does not exist");
        }
    }

    /**
     * Whether the storage of the repositories exists but the repository does not. False when the storage itself is unavailable.
     *
     * @param repositoryUri   the repository
     * @param localVCBasePath the storage of the repositories, as configured
     * @return true if the repository is missing from an existing storage
     */
    static boolean isMissing(LocalVCRepositoryUri repositoryUri, Path localVCBasePath) {
        // The path as written is examined, as clone and pull use it: normalizing it could resolve a symbolic link followed by ".." to another directory.
        Path bareRepositoryPath = repositoryUri.getLocalRepositoryPath(localVCBasePath);
        // The project key and slug are validated to be single path segments; this keeps the check inside the storage regardless.
        if (!bareRepositoryPath.toAbsolutePath().normalize().startsWith(localVCBasePath.toAbsolutePath().normalize())) {
            return false;
        }
        return Files.isDirectory(localVCBasePath) && Files.notExists(bareRepositoryPath);
    }
}
