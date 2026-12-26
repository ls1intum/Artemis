package de.tum.cit.aet.artemis.localvc.service.vcs;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.exception.VersionControlException;

public interface VersionControlService {

    /**
     * Deletes the project for the given project key
     *
     * @param projectKey of the project that should be deleted
     */
    void deleteProject(String projectKey);

    /**
     * Deletes the repository at the given uri
     *
     * @param repositoryUri of the repository that should be deleted
     */
    void deleteRepository(LocalVCRepositoryUri repositoryUri);

    /**
     * Get the clone URL used for cloning
     *
     * @param projectKey     The project key
     * @param repositorySlug The repository slug
     * @return The clone URL
     */
    LocalVCRepositoryUri getCloneRepositoryUri(String projectKey, String repositorySlug);

    /**
     * Check if the given repository uri is valid and accessible.
     *
     * @param repositoryUri the VCS repository URI
     * @return whether the repository is valid
     */
    boolean repositoryUriIsValid(@Nullable LocalVCRepositoryUri repositoryUri);

    /**
     * Creates a project on the VCS.
     *
     * @param programmingExercise for which a project should be created
     * @throws VersionControlException if the project could not be created
     */
    void createProjectForExercise(ProgrammingExercise programmingExercise) throws VersionControlException;

    /**
     * Creates a repository on the VCS.
     *
     * @param projectKey The key of the project that contains the repository (must exist)
     * @param repoName   The name of the repository
     * @throws VersionControlException if the repository could not be created
     */
    void createRepository(String projectKey, String repoName) throws VersionControlException;

    /**
     * Checks if the project with the given projectKey already exists
     *
     * @param projectKey  to check if a project with this unique key already exists
     * @param projectName to check if a project with the same name already exists
     * @return true if the project exists, false otherwise
     */
    boolean checkIfProjectExists(String projectKey, String projectName);

    /**
     * Checks if a valid git repository exists for the given URI on the VCS server. This goes beyond a simple existence check of the directory:
     * it also verifies that the directory actually contains a git repository (object database, refs and a valid HEAD).
     *
     * @param repositoryUri the repository URI to check
     * @return true if a valid git repository exists, false if it is missing or corrupt
     */
    boolean isValidGitRepository(LocalVCRepositoryUri repositoryUri);

    /**
     * Checks the destination used by a repository copy before reserving a new attempt.
     *
     * @param projectKey            the exercise project
     * @param participantIdentifier the student login or team short name
     * @param attempt               the candidate attempt number
     * @return whether the destination is occupied by more than an empty repository skeleton
     */
    boolean repositoryExistsForAttempt(String projectKey, String participantIdentifier, int attempt);

    /**
     * Copies a repository from one project to another one. The project can be the same. The commit history is not preserved
     *
     * @param sourceProjectKey     The key of the template project (normally based on the course and exercise short name)
     * @param sourceRepositoryName The name of the repository which should be copied
     * @param sourceBranch         The default branch of the source repository
     * @param targetProjectKey     The key of the target project to which to copy the new repository to
     * @param targetRepositoryName The desired name of the target repository
     * @param attempt              The attempt number
     * @param setupCommit          The files to add to the copy's commit and the identity that authors it
     * @return The URL for cloning the repository
     * @throws VersionControlException if the repository could not be copied on the VCS server (e.g. because the source repo does not exist)
     */
    LocalVCRepositoryUri copyRepositoryWithoutHistory(String sourceProjectKey, String sourceRepositoryName, String sourceBranch, String targetProjectKey,
            String targetRepositoryName, Integer attempt, SetupCommit setupCommit) throws VersionControlException;

    /**
     * Copies a repository from one project to another one. The project can be the same. The commit history is preserved.
     *
     * @param sourceProjectKey     The key of the template project (normally based on the course and exercise short name)
     * @param sourceRepositoryName The name of the repository which should be copied
     * @param sourceBranch         The default branch of the source repository
     * @param targetProjectKey     The key of the target project to which to copy the new repository to
     * @param targetRepositoryName The desired name of the target repository
     * @param attempt              The attempt number
     * @return The URL for cloning the repository
     * @throws VersionControlException if the repository could not be copied on the VCS server (e.g. because the source repo does not exist)
     */
    LocalVCRepositoryUri copyRepositoryWithHistory(String sourceProjectKey, String sourceRepositoryName, String sourceBranch, String targetProjectKey, String targetRepositoryName,
            Integer attempt) throws VersionControlException;
}
