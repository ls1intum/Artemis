package de.tum.cit.aet.artemis.programming.web.repository;

import static de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTOType.CLEAN;
import static de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTOType.CONFLICT;
import static de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTOType.UNCOMMITTED_CHANGES;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

import jakarta.servlet.http.HttpServletRequest;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.WrongRepositoryStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCPushProcessingService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCReceivePackLimits;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.WorkingCopyLocks;
import de.tum.cit.aet.artemis.programming.domain.File;
import de.tum.cit.aet.artemis.programming.domain.FileType;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.dto.FileMove;
import de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTO;
import de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTOType;
import de.tum.cit.aet.artemis.programming.exception.BuildOutsideTimeWindowException;
import de.tum.cit.aet.artemis.programming.exception.ContinuousIntegrationException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.programming.service.RepositoryAccessService;
import de.tum.cit.aet.artemis.programming.service.RepositoryService;
import de.tum.cit.aet.artemis.programming.web.repository.util.RepositoryExecutor;

/**
 * Abstract class that can be extended to make repository endpoints available that retrieve the repository based on the implemented method getRepository. This way the retrieval of
 * the repository and the permission checks can be outsourced to child classes. The domain could be any ID needed to make API calls (exercise, participation, etc.).
 */
public abstract class RepositoryResource {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    protected final AuthorizationCheckService authCheckService;

    protected final GitService gitService;

    protected final UserRepository userRepository;

    protected final RepositoryService repositoryService;

    protected final ProgrammingExerciseRepository programmingExerciseRepository;

    protected final RepositoryAccessService repositoryAccessService;

    protected final ProgrammingExerciseMutationGuardService programmingExerciseMutationGuard;

    private final Optional<LocalVCPushProcessingService> localVCPushProcessingService;

    public RepositoryResource(UserRepository userRepository, AuthorizationCheckService authCheckService, GitService gitService, RepositoryService repositoryService,
            ProgrammingExerciseRepository programmingExerciseRepository, RepositoryAccessService repositoryAccessService,
            Optional<LocalVCPushProcessingService> localVCPushProcessingService, ProgrammingExerciseMutationGuardService programmingExerciseMutationGuard) {
        this.userRepository = userRepository;
        this.authCheckService = authCheckService;
        this.gitService = gitService;
        this.repositoryService = repositoryService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.repositoryAccessService = repositoryAccessService;
        this.localVCPushProcessingService = localVCPushProcessingService;
        this.programmingExerciseMutationGuard = programmingExerciseMutationGuard;
    }

    /** Authorize and open the editable working copy for an explicit operation. */
    Repository getRepository(Long domainId, RepositoryActionType action, boolean pull, boolean writeAccess) throws GitAPIException {
        return authorizeRepository(domainId, action).checkout().open(pull, writeAccess);
    }

    @FunctionalInterface
    protected interface Checkout {

        Repository open(boolean pull, boolean writeAccess) throws GitAPIException;
    }

    /** Authorization resolves the URI once. Checkout remains lazy so historical readers can use the same access decision. */
    protected record AuthorizedRepository(LocalVCRepositoryUri uri, Checkout checkout) {
    }

    abstract AuthorizedRepository authorizeRepository(Long domainId, RepositoryActionType action);

    protected GitService.EditorRead openEditorRead(AuthorizedRepository target) throws GitAPIException, IOException {
        if (gitService.archiveAccessEnabled(target.uri())) {
            return gitService.openEditorRead(target.uri(), () -> target.checkout().open(true, false));
        }
        return new GitService.EditorRead(target.checkout().open(true, false), false);
    }

    protected Map<String, FileType> readEditorFiles(org.eclipse.jgit.lib.Repository repository) throws IOException {
        return repository instanceof Repository workingCopy ? repositoryService.getFiles(workingCopy) : repositoryService.listCommittedFiles(repository);
    }

    protected ResponseEntity<byte[]> readEditorFile(org.eclipse.jgit.lib.Repository repository, String filename) throws IOException {
        return repository instanceof Repository workingCopy ? repositoryService.getFileFromRepository(filename, workingCopy)
                : repositoryService.readCommittedFile(repository, filename);
    }

    /**
     * Get the url for a repository.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @return the repositoryUri.
     */
    abstract LocalVCRepositoryUri getRepositoryUri(Long domainId);

    /**
     * Check if the current user can access the given repository.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @return true if the user can access the repository.
     */
    abstract boolean canAccessRepository(Long domainId);

    /**
     * Gets or retrieves the default branch from the domain object
     *
     * @param domainID the id of the domain object
     * @return the name of the default branch of that domain object
     */
    abstract String getOrRetrieveBranchOfDomainObject(Long domainID);

    /** Resolves the exercise mutation slot for Hyperion-owned repositories; unrelated repositories return empty. */
    abstract OptionalLong getExerciseIdForMutation(Long domainId, RepositoryActionType repositoryAction);

    @FunctionalInterface
    protected interface RepositoryLoader {

        Repository load() throws IOException, GitAPIException;
    }

    /**
     * Get a map of files for the given domainId.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @return the map of files with an indicator if the file is a file or a folder.
     */
    public ResponseEntity<Map<String, FileType>> getFiles(Long domainId) {
        log.debug("REST request to files for domainId : {}", domainId);

        return executeAndCheckForExceptions(() -> {
            try (var view = openEditorRead(authorizeRepository(domainId, RepositoryActionType.READ))) {
                return ResponseEntity.ok(readEditorFiles(view.repository()));
            }
        });
    }

    /**
     * Get the content of a file.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @param filename of the file to retrieve.
     * @return the file if available.
     */
    public ResponseEntity<byte[]> getFile(Long domainId, String filename) {
        log.debug("REST request to file {} for domainId : {}", filename, domainId);

        return executeAndCheckForExceptions(() -> {
            try (var view = openEditorRead(authorizeRepository(domainId, RepositoryActionType.READ))) {
                return readEditorFile(view.repository(), filename);
            }
        });
    }

    /**
     * Create new file.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @param filePath of the file to create.
     * @param request  to retrieve input stream from.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    public ResponseEntity<Void> createFile(Long domainId, String filePath, HttpServletRequest request) {
        log.debug("REST request to create file {} for domainId : {}", filePath, domainId);

        return executeAndCheckForExceptions(() -> {
            try (var ignored = programmingExerciseMutationGuard.claimExternalMutation(getExerciseIdForMutation(domainId, RepositoryActionType.WRITE));
                    var inputStream = request.getInputStream()) {
                Repository repository = getRepository(domainId, RepositoryActionType.WRITE, true, false);
                repositoryService.createFile(repository, filePath, inputStream);
            }
            return new ResponseEntity<>(HttpStatus.OK);
        });
    }

    /**
     * Create new folder.
     *
     * @param domainId   that serves as an abstract identifier for retrieving the repository.
     * @param folderPath of the folder to create.
     * @param request    to retrieve inputStream from.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    public ResponseEntity<Void> createFolder(Long domainId, String folderPath, HttpServletRequest request) {
        log.debug("REST request to create file {} for domainId : {}", folderPath, domainId);

        return executeAndCheckForExceptions(() -> {
            try (var ignored = programmingExerciseMutationGuard.claimExternalMutation(getExerciseIdForMutation(domainId, RepositoryActionType.WRITE));
                    InputStream inputStream = request.getInputStream()) {
                Repository repository = getRepository(domainId, RepositoryActionType.WRITE, true, false);
                repositoryService.createFolder(repository, folderPath, inputStream);
            }
            return new ResponseEntity<>(HttpStatus.OK);
        });
    }

    /**
     * Change the name of a file.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @param fileMove defines current and new path in git repository.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    public ResponseEntity<Void> renameFile(Long domainId, FileMove fileMove) {
        log.debug("REST request to rename file {} to {} for domainId : {}", fileMove.currentFilePath(), fileMove.newFilename(), domainId);

        return executeAndCheckForExceptions(() -> {
            try (var ignored = programmingExerciseMutationGuard.claimExternalMutation(getExerciseIdForMutation(domainId, RepositoryActionType.WRITE))) {
                Repository repository = getRepository(domainId, RepositoryActionType.WRITE, true, false);
                repositoryService.renameFile(repository, fileMove);
            }
            return new ResponseEntity<>(HttpStatus.OK);
        });
    }

    /**
     * Delete the file or the folder specified. If the path is a folder, all files in it will be deleted, too.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @param filename path of file or folder to delete.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    public ResponseEntity<Void> deleteFile(Long domainId, String filename) {
        log.debug("REST request to delete file {} for domainId : {}", filename, domainId);

        return executeAndCheckForExceptions(() -> {
            try (var ignored = programmingExerciseMutationGuard.claimExternalMutation(getExerciseIdForMutation(domainId, RepositoryActionType.WRITE))) {
                Repository repository = getRepository(domainId, RepositoryActionType.WRITE, true, false);
                repositoryService.deleteFile(repository, filename);
            }
            return new ResponseEntity<>(HttpStatus.OK);
        });
    }

    /**
     * Pull into the participation repository.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    public ResponseEntity<Void> pullChanges(Long domainId) {
        log.debug("REST request to pull Repository for domainId : {}", domainId);

        return executeAndCheckForExceptions(() -> {
            try (var ignored = programmingExerciseMutationGuard.claimExternalMutation(getExerciseIdForMutation(domainId, RepositoryActionType.READ));
                    var view = openEditorRead(authorizeRepository(domainId, RepositoryActionType.READ))) {
                // A committed archive already shows the current remote tree. Only an existing working copy needs a pull.
                if (view.repository() instanceof Repository workingCopy) {
                    repositoryService.pullChanges(workingCopy);
                }
                return new ResponseEntity<>(HttpStatus.OK);
            }
        });
    }

    /**
     * Save files and commit changes.
     *
     * @param domainId         that serves as an abstract identifier for retrieving the repository.
     * @param submissions      list of file submissions to save.
     * @param commit           if the changes should be committed.
     * @param repositoryLoader retrieves the authorized repository after the mutation slot has been claimed
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    protected ResponseEntity<Map<String, String>> saveFilesAndCommitChanges(Long domainId, List<FileSubmission> submissions, boolean commit, RepositoryLoader repositoryLoader) {
        OptionalLong exerciseId = getExerciseIdForMutation(domainId, RepositoryActionType.WRITE);
        return executeAndCheckForExceptions(() -> {
            try (var ignored = programmingExerciseMutationGuard.claimExternalMutation(exerciseId);
                    Repository repository = repositoryLoader.load();
                    var checkout = WorkingCopyLocks.lockEditor(repository.getLocalPath())) {
                Map<String, String> fileSaveResult = saveFileSubmissions(submissions, repository);

                if (commit) {
                    commitChanges(domainId, repository, userRepository.getUser());
                }

                return ResponseEntity.ok(fileSaveResult);
            }
        });
    }

    /**
     * Commit into the participation repository.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    public ResponseEntity<Void> commitChanges(Long domainId) {
        User user = userRepository.getUser();
        log.debug("REST request to commit Repository for domainId : {}", domainId);

        return executeAndCheckForExceptions(() -> {
            try (var ignored = programmingExerciseMutationGuard.claimExternalMutation(getExerciseIdForMutation(domainId, RepositoryActionType.WRITE))) {
                Repository repository = getRepository(domainId, RepositoryActionType.WRITE, true, true);
                return commitChanges(domainId, repository, user);
            }
        });
    }

    private ResponseEntity<Void> commitChanges(Long domainId, Repository repository, User user) throws GitAPIException {
        // Loading, saving and staging a large repository can span the deadline. Reauthorize before the commit is published.
        var uri = repository.getRemoteRepositoryUri();
        String createdCommitHash = repositoryService.commitChanges(repository, user,
                commit -> programmingExerciseRepository.publishRepositoryRefs(uri.getProjectKey(), uri.toString(), (exercise, participations) -> {
                    var target = authorizeRepository(domainId, RepositoryActionType.WRITE);
                    if (!uri.equals(target.uri())) {
                        throw new AccessForbiddenException("The repository changed during publication.");
                    }
                    commit.run();
                    return null;
                }));
        var vcsAccessLog = repositoryService.savePreliminaryCodeEditorAccessLog(repository, user, domainId);

        // Trigger a build, and process the result. Jenkins webhooks perform the equivalent notification for remote repositories.
        try {
            localVCPushProcessingService.orElseThrow().processNewPush(null, repository, user, Optional.empty(), Optional.empty(), vcsAccessLog, createdCommitHash);
        }
        catch (BuildOutsideTimeWindowException e) {
            // The commit is saved, it is only not built. The client knows the build time window and tells the student, so this is no error.
            log.debug("Commit {} of the online editor was not built: {}", createdCommitHash, e.getMessage());
        }
        return new ResponseEntity<>(HttpStatus.OK);
    }

    /**
     * Reset a repository to the last commit. This will remove all staged / unstaged changes. Use with care as lost data can't be retrieved!
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    public ResponseEntity<Void> resetToLastCommit(Long domainId) {
        return executeAndCheckForExceptions(() -> {
            try (var ignored = programmingExerciseMutationGuard.claimExternalMutation(getExerciseIdForMutation(domainId, RepositoryActionType.WRITE))) {
                Repository repository = getRepository(domainId, RepositoryActionType.RESET, false, true);
                gitService.resetToOriginHead(repository);
            }
            return new ResponseEntity<>(HttpStatus.OK);
        });
    }

    /**
     * Get the "clean" status of the repository. Clean = No uncommitted changes.
     *
     * @param domainId that serves as an abstract identifier for retrieving the repository.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     * @throws GitAPIException if the repository can't be checked out to retrieve the status.
     */
    public ResponseEntity<RepositoryStatusDTO> getStatus(Long domainId) throws GitAPIException {
        log.debug("REST request to get clean status for Repository for domainId : {}", domainId);

        if (!canAccessRepository(domainId)) {
            throw new AccessForbiddenException();
        }

        RepositoryStatusDTOType repositoryStatus;
        LocalVCRepositoryUri repositoryUri = getRepositoryUri(domainId);

        try {
            String branch = getOrRetrieveBranchOfDomainObject(domainId);
            boolean isClean = repositoryService.isWorkingCopyClean(repositoryUri, branch);
            repositoryStatus = isClean ? CLEAN : UNCOMMITTED_CHANGES;
        }
        catch (CheckoutConflictException | WrongRepositoryStateException ex) {
            repositoryStatus = CONFLICT;
        }

        return new ResponseEntity<>(new RepositoryStatusDTO(repositoryStatus), HttpStatus.OK);
    }

    /**
     * This method is used to check the executed statements for exceptions. Will return an appropriate ResponseEntity for every kind of possible exception.
     *
     * @param executor lambda function to execute.
     * @return ResponseEntity with appropriate status (e.g. ok or forbidden).
     */
    protected <T> ResponseEntity<T> executeAndCheckForExceptions(RepositoryExecutor<T> executor) {
        ResponseEntity<T> responseEntitySuccess;
        try {
            responseEntitySuccess = executor.exec();
        }
        catch (IllegalArgumentException | FileAlreadyExistsException ex) {
            log.error("Illegal argument during operation or file already exists", ex);
            throw new BadRequestAlertException("Illegal argument during operation or file already exists", "Repository", "illegalArgumentFileAlreadyExists");
        }
        catch (CheckoutConflictException | WrongRepositoryStateException ex) {
            // The user's own changes conflict with the repository, or it is in a state the operation cannot start from. That is answered with a 409 that the user resolves,
            // and is no error of the server, so there is no stack trace to analyse.
            log.warn("The repository operation ended in a conflict: {}", ex.getMessage());
            return new ResponseEntity<>(HttpStatus.CONFLICT);
        }
        catch (FileNotFoundException ex) {
            log.error("FileNotFoundException during repository operation", ex);
            throw new EntityNotFoundException("File not found");
        }
        catch (GitAPIException | IOException | ContinuousIntegrationException ex) {
            log.error("GitAPIException | IOException | ContinuousIntegrationException during repository operation", ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
        return responseEntitySuccess;
    }

    /**
     * Iterate through the file submissions and try to save each one. Will continue iterating when an error is encountered on updating a file and store its error in the resulting
     * Map.
     *
     * @param submissions the file submissions (changes) that should be saved in the repository
     * @param repository  the git repository in which the file changes should be saved
     * @return a map of <filename, error | null>
     */
    private Map<String, String> saveFileSubmissions(List<FileSubmission> submissions, Repository repository) {
        // If updating the file fails due to an IOException, we send an error message for the specific file and try to update the rest
        Map<String, String> fileSaveResult = new HashMap<>();
        submissions.forEach(submission -> {
            try {
                fetchAndUpdateFile(submission, repository);
                fileSaveResult.put(submission.getFileName(), null);
            }
            catch (IOException ex) {
                fileSaveResult.put(submission.getFileName(), ex.getMessage());
            }
        });
        return fileSaveResult;
    }

    /**
     * Retrieve the file from repository and update its content with the submission's content. Throws exceptions if the user doesn't have permissions, the file can't be retrieved
     * or it can't be updated.
     *
     * @param submission information about file update
     * @param repository repository in which to fetch and update the file
     * @throws IOException exception when the file in the file submission parameter is empty
     */
    private void fetchAndUpdateFile(FileSubmission submission, Repository repository) throws IOException {
        Optional<File> file = gitService.getFileByName(repository, submission.getFileName());

        if (file.isEmpty()) {
            throw new IOException("File could not be found.");
        }

        byte[] content = submission.getFileContent().getBytes(StandardCharsets.UTF_8);
        if (content.length > LocalVCReceivePackLimits.MAX_BLOB_SIZE_BYTES) {
            throw new IOException("The file exceeds the size limit of " + LocalVCReceivePackLimits.MAX_BLOB_SIZE_BYTES + " bytes.");
        }

        var path = file.get().toPath();
        try (var live = gitService.tryAdmitLiveEditorWrite(repository)) {
            if (live != null) {
                FileUtils.writeByteArrayToFile(file.get(), content);
                return;
            }
        }
        if (Files.size(path) == content.length) {
            try (var existing = Files.newInputStream(path)) {
                if (IOUtils.contentEquals(existing, new ByteArrayInputStream(content))) {
                    return;
                }
            }
        }
        try (var ignored = gitService.admitEditorWrite(repository)) {
            FileUtils.writeByteArrayToFile(file.get(), content);
        }
    }
}
