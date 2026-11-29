package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.BinaryFileExtensionConfiguration.isBinaryFile;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.io.function.IOConsumer;
import org.apache.commons.text.StringEscapeUtils;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevSort;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.config.BinaryFileExtensionConfiguration;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCReceivePackLimits;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.VcsAccessLogService;
import de.tum.cit.aet.artemis.localvc.service.WorkingCopyCommit;
import de.tum.cit.aet.artemis.programming.domain.File;
import de.tum.cit.aet.artemis.programming.domain.FileType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.VcsAccessLog;
import de.tum.cit.aet.artemis.programming.dto.FileMove;
import de.tum.cit.aet.artemis.programming.exception.GitException;

/**
 * Service that provides utilities for managing files in a git repository.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class RepositoryService {

    private final GitService gitService;

    private final BareGitRepositoryService bareGitRepositoryService;

    private final Optional<VcsAccessLogService> vcsAccessLogService;

    private static final Logger log = LoggerFactory.getLogger(RepositoryService.class);

    static final long MAX_SELECTED_FILE_SIZE_BYTES = 1024L * 1024;

    /**
     * The largest file whose content is read into memory when the files of a repository are read. A larger file is left out of a read of all files, and is an error for a read of
     * one file.
     */
    static final long MAX_FILE_CONTENT_BYTES = 10L * 1024 * 1024;

    /** The most that the files of one repository add up to when all of them are read into memory. A repository with more is an error, and not a smaller result. */
    static final long MAX_TOTAL_CONTENT_BYTES = 100L * 1024 * 1024;

    static final long MAX_SELECTED_FILES_TOTAL_SIZE_BYTES = 5L * 1024 * 1024;

    public RepositoryService(GitService gitService, BareGitRepositoryService bareGitRepositoryService, Optional<VcsAccessLogService> vcsAccessLogService) {
        this.gitService = gitService;
        this.bareGitRepositoryService = bareGitRepositoryService;
        this.vcsAccessLogService = vcsAccessLogService;
    }

    /**
     * Gets a participation as a {@link ProgrammingExerciseParticipation} if it belongs to the specified programming exercise.
     *
     * @param programmingExerciseId The ID of the programming exercise to which the participation belongs.
     * @param participation         The participation which to check and retrieve.
     * @param entityName            The name of the entity to include in the exception message if an error occurs.
     * @return The participation as a {@link ProgrammingExerciseParticipation} if it belongs to the specified programming exercise.
     *         An exception is thrown if the participation does not belong to the specified exercise or is not a programming exercise participation.
     */
    public ProgrammingExerciseParticipation getAsProgrammingExerciseParticipationOfExerciseElseThrow(long programmingExerciseId, Participation participation, String entityName) {
        if (!participation.getExercise().getId().equals(programmingExerciseId)) {
            throw new ConflictException("The specified participation does not belong to the specified exercise.", entityName, "exerciseIdsMismatch");
        }
        if (!(participation instanceof ProgrammingExerciseParticipation programmingExerciseParticipation)) {
            throw new ConflictException("The specified participation does not belong to a programming exercise.", entityName, "notProgrammingExerciseParticipation");
        }
        return programmingExerciseParticipation;
    }

    /**
     * Get the repository content (files and folders).
     *
     * @param repository VCS repository to get files for.
     * @return a map of files with the information if they are a file or a folder.
     */
    public Map<String, FileType> getFiles(Repository repository) {
        var iterator = gitService.listFilesAndFolders(repository).entrySet().iterator();

        Map<String, FileType> fileList = new HashMap<>();

        while (iterator.hasNext()) {
            Map.Entry<File, FileType> pair = iterator.next();
            fileList.put(pair.getKey().toString(), pair.getValue());
        }

        return fileList;
    }

    /**
     * Retrieves the content of files at a specific commit in a given repository.
     *
     * @param programmingExercise The programming exercise which contains the VCS repository. This is used to determine the repository URI for TESTS repositories.
     * @param commitId            The commit identifier from which to extract file contents.
     * @param repositoryType      The type of the repository (e.g., TESTS, TEMPLATE, etc.). Relevant for participations of type TESTS.
     * @param participation       The participation related to the repository.
     * @param selectedFilePaths   The repository-relative paths to retrieve, or null to retrieve all text files.
     * @return A map where each key is a file path and each value is the content of the file as a String. This represents the state of the repository at the given commit.
     * @throws IOException If an I/O error occurs during the file content retrieval process. This could be due to issues with file access, network problems, etc.
     */
    public Map<String, String> getFilesContentAtCommit(ProgrammingExercise programmingExercise, String commitId, RepositoryType repositoryType,
            ProgrammingExerciseParticipation participation, @Nullable Set<String> selectedFilePaths) throws IOException {
        log.debug("Getting files {} at commit {} for participation {}", selectedFilePaths, commitId, participation.getId());
        var repoUri = repositoryType == RepositoryType.TESTS ? programmingExercise.getVcsTestRepositoryUri() : participation.getVcsRepositoryUri();
        return getFilesContentAtCommit(repoUri, commitId, selectedFilePaths);
    }

    /**
     * Reads a commit from an already authorized repository, preserving the full and selected content limits.
     *
     * @param repositoryUri     the resolved repository URI
     * @param commitId          the requested commit
     * @param selectedFilePaths selected paths, or null for all text files
     * @return text files at the requested commit
     * @throws IOException if repository content cannot be read
     */
    public Map<String, String> getFilesContentAtCommit(LocalVCRepositoryUri repositoryUri, String commitId, @Nullable Set<String> selectedFilePaths) throws IOException {
        try (var repository = bareGitRepositoryService.getBareRepository(repositoryUri, false)) {
            ObjectId commitObjectId = resolveCommit(repository, commitId);
            if (commitObjectId == null) {
                return Map.of();
            }
            if (selectedFilePaths == null) {
                // The result is compared with another snapshot (commit details, exam timeline), where a file that is left out would show up as deleted: fail instead.
                return RepositoryContentReader.read(repository, commitObjectId, null, RepositoryContentReader.BinaryFileFilter.EXTENSION, MAX_FILE_CONTENT_BYTES,
                        MAX_TOTAL_CONTENT_BYTES, true, true);
            }
            return RepositoryContentReader.read(repository, commitObjectId, selectedFilePaths, RepositoryContentReader.BinaryFileFilter.CONTENT, MAX_SELECTED_FILE_SIZE_BYTES,
                    MAX_SELECTED_FILES_TOTAL_SIZE_BYTES, false, false);
        }
    }

    /**
     * Lists the files and folders of a participation repository exactly as they are in the given commit.
     * <p>
     * The commit is read from the bare repository, so neither the checked-out working copy (which the online editor may have left with uncommitted or locally committed edits)
     * nor a pull into it has any influence on the result. Symbolic links and submodules are left out, as in the working copy listing. Folders are derived from the file paths,
     * because git does not track empty folders.
     *
     * @param participation the participation whose repository is read
     * @param commitId      the full hash of the commit to read
     * @return a map with the repository-relative path as key and whether it is a file or a folder as value
     * @throws IOException             if the repository cannot be read
     * @throws EntityNotFoundException if the commit does not exist in the repository
     */
    public Map<String, FileType> getFilesAtCommit(ProgrammingExerciseParticipation participation, String commitId) throws IOException {
        try (var bareRepository = bareGitRepositoryService.getBareRepository(participation.getVcsRepositoryUri(), false)) {
            return filesAndFolders(getBlobIdsAtCommit(bareRepository, commitId));
        }
    }

    private Map<String, FileType> filesAndFolders(Map<String, ObjectId> blobs) {
        Map<String, FileType> files = new HashMap<>();
        for (String path : blobs.keySet()) {
            files.put(path, FileType.FILE);
            for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
                files.put(path.substring(0, slash), FileType.FOLDER);
            }
        }
        return files;
    }

    public Map<String, FileType> listCommittedFiles(org.eclipse.jgit.lib.Repository repository) throws IOException {
        return filesAndFolders(editorBlobIds(repository));
    }

    /**
     * Reads a regular file from the committed editor tree.
     *
     * @param repository the repository whose HEAD is shown
     * @param filename   the repository-relative file path
     * @return the file contents as an attachment
     * @throws IOException if the path is missing or its contents cannot be read
     */
    public ResponseEntity<byte[]> readCommittedFile(org.eclipse.jgit.lib.Repository repository, String filename) throws IOException {
        ObjectId head = repository.resolve(Constants.HEAD);
        if (head != null) {
            try (var walk = new RevWalk(repository); var file = TreeWalk.forPath(repository, filename, walk.parseCommit(head).getTree())) {
                if (file != null && file.getFileMode(0) != FileMode.SYMLINK && file.getFileMode(0).getObjectType() == Constants.OBJ_BLOB) {
                    try (var bytes = repository.open(file.getObjectId(0)).openStream()) {
                        return fileAttachment(filename, bytes.readAllBytes());
                    }
                }
            }
        }
        throw new FileNotFoundException("File not found in repository: " + filename);
    }

    public Map<String, String> readCommittedEditorContent(org.eclipse.jgit.lib.Repository repository, boolean omitBinaries) throws IOException {
        ObjectId head = repository.resolve(Constants.HEAD);
        var filter = omitBinaries ? RepositoryContentReader.BinaryFileFilter.EDITOR_OMIT_BINARIES : RepositoryContentReader.BinaryFileFilter.EDITOR;
        return head == null ? Map.of() : RepositoryContentReader.read(repository, head, null, filter, MAX_FILE_CONTENT_BYTES, MAX_TOTAL_CONTENT_BYTES, true, true);
    }

    /**
     * Compares the editor views of a repository and its template, including unpublished changes in either working copy.
     *
     * @param repository the repository being edited
     * @param template   its template
     * @return whether each repository file differs from the template
     * @throws IOException if either view cannot be read
     */
    public Map<String, Boolean> compareEditorFiles(org.eclipse.jgit.lib.Repository repository, org.eclipse.jgit.lib.Repository template) throws IOException {
        var templateIds = editorBlobIds(template);
        Map<String, Boolean> changes = new HashMap<>();
        editorBlobIds(repository).forEach((path, blob) -> changes.put(path, !blob.equals(templateIds.get(path))));
        return changes;
    }

    private Map<String, ObjectId> editorBlobIds(org.eclipse.jgit.lib.Repository repository) throws IOException {
        if (repository instanceof Repository workingCopy) {
            Map<String, ObjectId> ids = new HashMap<>();
            try (var formatter = new ObjectInserter.Formatter()) {
                for (var entry : gitService.listFilesAndFolders(workingCopy).entrySet()) {
                    if (entry.getValue() == FileType.FILE) {
                        Path path = entry.getKey().toPath();
                        try (InputStream bytes = Files.newInputStream(path)) {
                            ids.put(entry.getKey().toString(), formatter.idFor(Constants.OBJ_BLOB, Files.size(path), bytes));
                        }
                    }
                }
            }
            return ids;
        }
        ObjectId head = repository.resolve(Constants.HEAD);
        return head == null ? Map.of() : getBlobIdsAtCommit(repository, head);
    }

    /**
     * Reads one file of a participation repository exactly as it is in the given commit, see {@link #getFilesAtCommit}.
     *
     * @param participation the participation whose repository is read
     * @param commitId      the full hash of the commit to read
     * @param filename      the repository-relative path of the file
     * @return the file content as an attachment, so that the browser does not interpret it as HTML when it is opened directly
     * @throws IOException           if the repository cannot be read
     * @throws FileNotFoundException if the commit has no file with this path
     */
    public ResponseEntity<byte[]> getFileAtCommit(ProgrammingExerciseParticipation participation, String commitId, String filename) throws IOException {
        try (var bareRepository = bareGitRepositoryService.getBareRepository(participation.getVcsRepositoryUri(), false)) {
            ObjectId blobId = getBlobIdsAtCommit(bareRepository, commitId).get(filename);
            if (blobId == null) {
                throw new FileNotFoundException("File not found in commit " + commitId + ": " + filename);
            }
            byte[] content;
            try (InputStream inputStream = bareRepository.open(blobId).openStream()) {
                content = inputStream.readAllBytes();
            }
            return fileAttachment(filename, content);
        }
    }

    /**
     * Like {@link #getFilesWithInformationAboutChange(Repository, Repository)}, but for the files as they are in the given commit of the participation repository, compared with
     * the latest commit of the template repository. Both repositories are read from their bare repositories, so no working copy is involved.
     *
     * @param participation         the participation whose repository is read
     * @param commitId              the full hash of the commit to read
     * @param templateParticipation the template participation of the exercise
     * @return a map of files with the information if they were changed or are new
     * @throws IOException if one of the repositories cannot be read
     */
    public Map<String, Boolean> getFilesWithInformationAboutChangeAtCommit(ProgrammingExerciseParticipation participation, String commitId,
            ProgrammingExerciseParticipation templateParticipation) throws IOException {
        try (var bareRepository = bareGitRepositoryService.getBareRepository(participation.getVcsRepositoryUri(), false);
                var bareTemplateRepository = bareGitRepositoryService.getBareRepository(templateParticipation.getVcsRepositoryUri(), false)) {
            ObjectId templateCommitId = bareTemplateRepository.resolve(Constants.HEAD + "^{commit}");
            Map<String, ObjectId> templateBlobIds = templateCommitId == null ? Map.of() : getBlobIdsAtCommit(bareTemplateRepository, templateCommitId);
            Map<String, Boolean> filesWithInformationAboutChange = new HashMap<>();
            getBlobIdsAtCommit(bareRepository, commitId).forEach((path, blobId) -> filesWithInformationAboutChange.put(path, !blobId.equals(templateBlobIds.get(path))));
            return filesWithInformationAboutChange;
        }
    }

    private Map<String, ObjectId> getBlobIdsAtCommit(org.eclipse.jgit.lib.Repository bareRepository, String commitId) throws IOException {
        ObjectId commitObjectId;
        try {
            commitObjectId = resolveCommit(bareRepository, commitId);
        }
        catch (MissingObjectException e) {
            // a full object id is not looked up when it is parsed, only when it is resolved to a commit
            commitObjectId = null;
        }
        if (commitObjectId == null) {
            throw new EntityNotFoundException("Commit", commitId);
        }
        return getBlobIdsAtCommit(bareRepository, commitObjectId);
    }

    private Map<String, ObjectId> getBlobIdsAtCommit(org.eclipse.jgit.lib.Repository bareRepository, ObjectId commitObjectId) throws IOException {
        Map<String, ObjectId> blobIds = new HashMap<>();
        try (RevWalk revWalk = new RevWalk(bareRepository); TreeWalk treeWalk = new TreeWalk(bareRepository)) {
            treeWalk.addTree(revWalk.parseCommit(commitObjectId).getTree());
            treeWalk.setRecursive(true);
            while (treeWalk.next()) {
                FileMode fileMode = treeWalk.getFileMode(0);
                if (fileMode != FileMode.SYMLINK && fileMode.getObjectType() == Constants.OBJ_BLOB) {
                    blobIds.put(treeWalk.getPathString(), treeWalk.getObjectId(0));
                }
            }
        }
        return blobIds;
    }

    /**
     * Retrieves a mapping of file paths to their contents within a specified repository.
     * This method filters out all non-file type entries and reads the content of each file.
     * Note: If an I/O error occurs reading any file, this exception is caught internally and logged.
     *
     * @param repository   The repository from which files are to be fetched.
     * @param omitBinaries omit binary files for brevity and reducing size
     * @return A {@link Map} where each key is a file path (as a {@link String}) and each value is the content of the file (also as a {@link String}).
     *         The map includes only those files whose content could be decoded as UTF-8; files that cannot be are skipped, since the content is returned as a {@link String}.
     */
    public Map<String, String> getFilesContentFromWorkingCopy(Repository repository, boolean omitBinaries) {
        var files = gitService.listFilesAndFolders(repository, omitBinaries).entrySet().stream().filter(entry -> entry.getValue() == FileType.FILE).map(Map.Entry::getKey).toList();
        Map<String, String> fileListWithContent = new HashMap<>();

        files.forEach(file -> {
            // Only skip by extension when binaries were explicitly asked to be omitted. The classifier is
            // extension-based and also covers formats that are plain text (.sh, .bat, .ll, .wast, .hex), so skipping
            // it unconditionally would drop files the caller can legitimately display.
            if (omitBinaries && isBinaryFile(file.toString())) {
                return;
            }
            try {
                fileListWithContent.put(file.toString(), Files.readString(file.toPath(), StandardCharsets.UTF_8));
            }
            catch (CharacterCodingException e) {
                // Expected for genuinely binary content: it cannot be represented in the String response, so it is
                // simply left out. A Gradle wrapper jar alone used to produce a steady stream of errors in production.
                log.debug("Content of file {} is not valid UTF-8 and is therefore skipped", file);
            }
            catch (IOException e) {
                log.warn("Content of file {} could not be read and is therefore skipped: {}", file, e.getMessage());
            }
        });
        return fileListWithContent;
    }

    /**
     * Retrieves a mapping of file paths to their content for a specific commit in a bare Git repository.
     * This method extracts file content by traversing the repository's tree from the specified commit.
     * It is primarily designed to read text files, converting the binary content to a UTF-8 string.
     * Usage of this method with binary files may lead to data corruption or misrepresentation as
     * binary data does not convert cleanly into UTF-8 strings.
     * The result is a complete snapshot, which callers may compare with another one. A text file above {@link #MAX_FILE_CONTENT_BYTES}, files above
     * {@link #MAX_TOTAL_CONTENT_BYTES} in total or a tree with more than {@link RepositoryContentReader#MAX_TREE_ENTRIES} entries is therefore an error and never a smaller result.
     * Consumers that only need context use the methods for the last commit, which leave out what does not fit.
     *
     * @param repository The repository from which file contents are to be retrieved. Must be a bare repository.
     * @param commitHash The commit identifier from which to extract file contents.
     * @return A {@link Map} where each key is a file path and each value is the content of the file as a {@link String}.
     *         The content is encoded in UTF-8 and may not represent binary data accurately.
     * @throws IOException If an I/O error occurs during the file content retrieval process, including issues with
     *                         opening and reading the file stream.
     */
    public Map<String, String> getFilesContentFromBareRepository(org.eclipse.jgit.lib.Repository repository, @NonNull String commitHash) throws IOException {
        ObjectId commitId = resolveCommit(repository, commitHash);
        if (commitId == null) {
            return Map.of();
        }
        return RepositoryContentReader.read(repository, commitId, null, RepositoryContentReader.BinaryFileFilter.EXTENSION, MAX_FILE_CONTENT_BYTES, MAX_TOTAL_CONTENT_BYTES, true,
                true);
    }

    /**
     * Retrieves one raw blob as UTF-8 text from a commit in a bare repository.
     * This method deliberately does not classify the file by extension. Callers that export collections of files must apply their own binary-file policy.
     *
     * @param repository the bare repository
     * @param commitHash the commit identifier
     * @param filePath   repository-relative path to retrieve
     * @return the file content, or empty if the commit or blob does not exist
     * @throws IOException if the repository cannot be read
     */
    public Optional<String> getFileContentFromBareRepository(org.eclipse.jgit.lib.Repository repository, @NonNull String commitHash, String filePath) throws IOException {
        if (filePath.isBlank()) {
            return Optional.empty();
        }
        ObjectId commitId = resolveCommit(repository, commitHash);
        if (commitId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(RepositoryContentReader
                .read(repository, commitId, Set.of(filePath), RepositoryContentReader.BinaryFileFilter.NONE, MAX_FILE_CONTENT_BYTES, MAX_TOTAL_CONTENT_BYTES, true, true)
                .get(filePath));
    }

    /**
     * Retrieves the contents of text-based files from the latest commit in a bare repository.
     * Binary files, as defined by {@link BinaryFileExtensionConfiguration}, are excluded.
     *
     * @param repository the JGit {@link Repository} instance representing the bare repository.
     * @return a {@link Map} where keys are file paths and values are file contents as UTF-8 strings.
     * @throws IOException if an error occurs while accessing the repository.
     */
    public Map<String, String> getFilesContentFromBareRepositoryForLastCommit(org.eclipse.jgit.lib.Repository repository) throws IOException {
        ObjectId headCommitId = repository.resolve("HEAD"); // Resolve HEAD if no commit ID is provided
        if (headCommitId == null) {
            log.warn("Cannot resolve HEAD. The repository might be empty.");
            return Map.of();
        }

        return RepositoryContentReader.read(repository, headCommitId, null, RepositoryContentReader.BinaryFileFilter.EXTENSION, MAX_FILE_CONTENT_BYTES, MAX_TOTAL_CONTENT_BYTES,
                false, false);
    }

    /**
     * Retrieves the contents of text-based files from the latest commit in a bare repository identified by its URI.
     * If the bare repository is unavailable, falls back to retrieving files from the checked-out repository.
     * Binary files, as defined by {@link BinaryFileExtensionConfiguration}, are excluded.
     *
     * @param repositoryUri the {@link LocalVCRepositoryUri} identifying the repository location.
     * @return a {@link Map} where keys are file paths and values are file contents as UTF-8 strings.
     * @throws IOException if an error occurs while accessing the repository.
     */
    public Map<String, String> getFilesContentFromBareRepositoryForLastCommit(LocalVCRepositoryUri repositoryUri) throws IOException {

        try (var bareRepository = bareGitRepositoryService.getBareRepository(repositoryUri, false)) {
            return getFilesContentFromBareRepositoryForLastCommit(bareRepository);
        }
        catch (GitException exception) {
            log.debug("Bare repository for {} is unavailable, falling back to checked out repository", repositoryUri, exception);
            return getFilesContentFromCheckedOutRepository(repositoryUri, null);
        }
    }

    /**
     * Retrieves the text-based files of the latest commit as bounded context for a language model: a file larger than the given size (at most
     * {@link #MAX_SELECTED_FILE_SIZE_BYTES}) is skipped and the files together stay within {@link #MAX_SELECTED_FILES_TOTAL_SIZE_BYTES}. Only files accepted by the
     * filter are read and counted. An absent path does not prove that the file is new; use {@link #getCommittedContentOfPaths} for given paths.
     *
     * @param repositoryUri    the repository
     * @param pathFilter       accepts the repository-relative paths to read, or null to read all text files
     * @param maxFileSizeBytes the size above which a file is skipped
     * @return the file paths with their UTF-8 content
     * @throws IOException if an error occurs while accessing the repository.
     */
    public Map<String, String> getContextFilesContentFromBareRepositoryForLastCommit(LocalVCRepositoryUri repositoryUri, @Nullable Predicate<String> pathFilter,
            long maxFileSizeBytes) throws IOException {
        try (var bareRepository = bareGitRepositoryService.getBareRepository(repositoryUri, false)) {
            ObjectId headCommitId = bareRepository.resolve("HEAD");
            if (headCommitId == null) {
                return Map.of();
            }
            return RepositoryContentReader.read(bareRepository, headCommitId, null, RepositoryContentReader.BinaryFileFilter.EXTENSION,
                    Math.min(maxFileSizeBytes, MAX_SELECTED_FILE_SIZE_BYTES), MAX_SELECTED_FILES_TOTAL_SIZE_BYTES, false, false, pathFilter, null);
        }
        catch (GitException exception) {
            log.debug("Bare repository for {} is unavailable, falling back to checked out repository", repositoryUri, exception);
            return getFilesContentFromCheckedOutRepository(repositoryUri, null);
        }
    }

    /** The committed content of requested paths: those that fit the limits, and those that exist but exceed them. */
    public record CommittedPathContents(Map<String, String> files, Set<String> omitted) {
    }

    /**
     * Retrieves the content of the given paths from the latest commit within the context limits. A missing path is in neither part of the result, a path that exceeds the
     * limits is reported as omitted, which tells it apart from a new file.
     *
     * @param repositoryUri the repository
     * @param paths         the repository-relative paths to read
     * @return the content of the paths that fit and the paths that were left out
     * @throws IOException if an error occurs while accessing the repository.
     */
    public CommittedPathContents getCommittedContentOfPaths(LocalVCRepositoryUri repositoryUri, Set<String> paths) throws IOException {
        try (var bareRepository = bareGitRepositoryService.getBareRepository(repositoryUri, false)) {
            ObjectId headCommitId = bareRepository.resolve("HEAD");
            if (headCommitId == null) {
                return new CommittedPathContents(Map.of(), Set.of());
            }
            Set<String> omitted = new HashSet<>();
            Map<String, String> files = RepositoryContentReader.read(bareRepository, headCommitId, paths, RepositoryContentReader.BinaryFileFilter.NONE,
                    MAX_SELECTED_FILE_SIZE_BYTES, MAX_SELECTED_FILES_TOTAL_SIZE_BYTES, false, false, null, omitted);
            return new CommittedPathContents(files, omitted);
        }
        catch (GitException exception) {
            log.debug("Bare repository for {} is unavailable", repositoryUri, exception);
            return new CommittedPathContents(Map.of(), Set.of());
        }
    }

    /**
     * Retrieves the contents of text-based files from the most recent commit on or before the specified deadline.
     * Traverses the commit history from HEAD in descending commit time order and selects the first commit whose
     * committer time is less than or equal to the provided deadline.
     * Binary files and symlinks are excluded.
     *
     * @param repository the JGit {@link Repository} instance representing the bare repository.
     * @param deadline   the cutoff time; selects the last commit at or before this instant. If null, falls back to HEAD.
     * @return a map from file paths to UTF-8 content at the selected commit. Empty if no such commit exists.
     * @throws IOException if an error occurs while accessing the repository.
     */
    public Map<String, String> getFilesContentFromBareRepositoryForLastCommitBeforeOrAt(org.eclipse.jgit.lib.Repository repository, ZonedDateTime deadline) throws IOException {
        if (deadline == null) {
            return getFilesContentFromBareRepositoryForLastCommit(repository);
        }

        ObjectId headCommitId = repository.resolve("HEAD");
        if (headCommitId == null) {
            log.warn("Cannot resolve HEAD. The repository might be empty.");
            return Map.of();
        }

        long epochSeconds = deadline.toInstant().getEpochSecond();
        try (RevWalk walk = new RevWalk(repository)) {
            walk.markStart(walk.parseCommit(headCommitId));
            walk.sort(RevSort.COMMIT_TIME_DESC, true);

            for (RevCommit commit : walk) {
                if (((long) commit.getCommitTime()) <= epochSeconds) {
                    return RepositoryContentReader.read(repository, commit.getId(), null, RepositoryContentReader.BinaryFileFilter.EXTENSION, MAX_FILE_CONTENT_BYTES,
                            MAX_TOTAL_CONTENT_BYTES, false, false);
                }
            }
        }

        // No commit older than or equal to deadline
        return Map.of();
    }

    /**
     * Variant that opens the bare repository from a {@link LocalVCRepositoryUri} and applies
     * {@link #getFilesContentFromBareRepositoryForLastCommitBeforeOrAt(Repository, ZonedDateTime)}.
     *
     * @param repositoryUri the repository URI to open
     * @param deadline      the deadline for the last commit
     * @return a mapping of file paths to their content
     * @throws IOException if an I/O error occurs
     */
    public Map<String, String> getFilesContentFromBareRepositoryForLastCommitBeforeOrAt(LocalVCRepositoryUri repositoryUri, ZonedDateTime deadline) throws IOException {
        try (var bareRepository = bareGitRepositoryService.getBareRepository(repositoryUri, false)) {
            return getFilesContentFromBareRepositoryForLastCommitBeforeOrAt(bareRepository, deadline);
        }
        catch (GitException exception) {
            log.debug("Bare repository for {} before deadline {} is unavailable, falling back to checked out repository", repositoryUri, deadline, exception);
            return getFilesContentFromCheckedOutRepository(repositoryUri, deadline);
        }
    }

    @Nullable
    private ObjectId resolveCommit(org.eclipse.jgit.lib.Repository repository, String commitHash) throws IOException {
        ObjectId commitId = repository.resolve(commitHash + "^{commit}");
        if (commitId == null) {
            log.warn("Cannot resolve a commit in the repository {}", repository.getDirectory());
        }
        return commitId;
    }

    private Map<String, String> getFilesContentFromCheckedOutRepository(LocalVCRepositoryUri repositoryUri, ZonedDateTime deadline) throws IOException {
        try (Repository checkedOutRepository = gitService.getOrCheckoutRepository(repositoryUri, true, false)) {
            if (deadline == null) {
                return getFilesContentFromBareRepositoryForLastCommit(checkedOutRepository);
            }
            return getFilesContentFromBareRepositoryForLastCommitBeforeOrAt(checkedOutRepository, deadline);
        }
        catch (GitAPIException | GitException e) {
            throw new IOException("Failed to retrieve repository content for " + repositoryUri, e);
        }
    }

    /**
     * Deletes all content in the repository except the .git folder
     *
     * @param repository the repository the content should be deleted from
     **/
    public void deleteAllContentInRepository(Repository repository) throws IOException {
        try (var content = Files.list(repository.getLocalPath())) {
            content.filter(path -> !".git".equals(path.getFileName().toString())).forEach(path -> {
                try {
                    FileSystemUtils.deleteRecursively(path);
                }
                catch (IOException e) {
                    log.error("Error while deleting file {}", path, e);
                }
            });
        }
    }

    /**
     * Retrieves the contents of a single file from the given repository.
     * <p>
     * This method resolves the given repository-relative filename via the underlying
     * {@code gitService} and reads the file contents into memory.
     *
     * @param repository the repository in which the requested file is located
     * @param filename   repository-relative path of the file to retrieve
     * @return the complete contents of the file as a byte array
     *
     * @throws FileNotFoundException if no file with the given name exists in the repository
     * @throws IOException           if the file cannot be read due to I/O errors (e.g. permission issues, filesystem errors, or concurrent modification)
     */
    public byte[] getFile(Repository repository, String filename) throws IOException {

        Optional<File> fileOpt = gitService.getFileByName(repository, filename);
        if (fileOpt.isEmpty()) {
            throw new FileNotFoundException("File not found in repository: " + filename);
        }

        File file = fileOpt.get();
        try (InputStream inputStream = Files.newInputStream(file.toPath())) {
            return inputStream.readAllBytes();
        }
    }

    /**
     * Gets the files of the repository and checks whether they were changed during a student participation.
     * Compares the files from the students' repository with the files of the template repository.
     *
     * @param repository         the students' repository with possibly new files and changed files
     * @param templateRepository the template repository with default files on which the student started working on
     * @return a map of files with the information if they were changed/are new.
     */
    public Map<String, Boolean> getFilesWithInformationAboutChange(Repository repository, Repository templateRepository) {
        Map<String, Boolean> filesWithInformationAboutChange = new HashMap<>();

        var repoFiles = gitService.listFilesAndFolders(repository).entrySet().stream().filter(entry -> entry.getValue() == FileType.FILE).map(Map.Entry::getKey).toList();

        Map<String, File> templateRepoFiles = gitService.listFilesAndFolders(templateRepository).entrySet().stream().filter(entry -> entry.getValue() == FileType.FILE)
                .collect(Collectors.toMap(entry -> entry.getKey().toString(), Map.Entry::getKey));

        repoFiles.forEach(file -> {
            String fileName = file.toString();

            if (templateRepoFiles.get(fileName) == null) {
                filesWithInformationAboutChange.put(fileName, true);
            }
            else {
                File templateFile = templateRepoFiles.get(fileName);
                try {
                    if (Files.mismatch(file.toPath(), templateFile.toPath()) == -1) {
                        filesWithInformationAboutChange.put(fileName, false);
                    }
                    else {
                        filesWithInformationAboutChange.put(fileName, true);
                    }
                }
                catch (IOException e) {
                    log.error("Comparing files '{}' with '{}' failed: {}", fileName, templateFile, e.getMessage());
                }
            }
        });
        return filesWithInformationAboutChange;
    }

    /**
     * Create a file in a repository.
     *
     * @param repository  in which the file should be created.
     * @param filePath    of the file to be created.
     * @param inputStream byte representation of the file to be created.
     * @throws IOException if the inputStream is corrupt, the file can't be stored, the repository is unavailable, etc.
     */
    public void createFile(Repository repository, String filePath, InputStream inputStream) throws IOException {
        Path safePath = checkIfPathIsValidAndExistenceAndReturnSafePath(repository, filePath, false);
        File file = checkIfPathAndFileAreValidAndReturnSafeFile(repository, safePath);
        checkNoSymbolicLinkOnPathElseThrow(repository, safePath);
        writeEditorUpload(repository, inputStream, input -> writeWithinSizeLimit(input, file));
    }

    private void writeEditorUpload(Repository repository, InputStream input, IOConsumer<InputStream> write) throws IOException {
        try (var live = gitService.tryAdmitLiveEditorWrite(repository)) {
            if (live != null) {
                write.accept(input);
                return;
            }
        }
        InputStream validated = validateArchivedUpload(input);
        try (var ignored = gitService.admitEditorWrite(repository)) {
            write.accept(validated);
        }
    }

    // A rejected upload must not restore an archived destination.
    private InputStream validateArchivedUpload(InputStream input) throws IOException {
        int limit = Math.toIntExact(LocalVCReceivePackLimits.MAX_BLOB_SIZE_BYTES);
        byte[] bytes = input.readNBytes(limit + 1);
        if (bytes.length > limit) {
            throw new IllegalArgumentException("The file exceeds the size limit of " + limit + " bytes");
        }
        return new ByteArrayInputStream(bytes);
    }

    /**
     * Writes the stream to the file, and refuses a stream that is larger than the files that a repository accepts in a push.
     *
     * @param inputStream the content to write
     * @param file        the file to write
     * @throws IOException              if the file cannot be written
     * @throws IllegalArgumentException if the content exceeds the size limit, in which case the file is not left behind
     */
    private static void writeWithinSizeLimit(InputStream inputStream, File file) throws IOException {
        long written;
        try (OutputStream outputStream = FileUtils.openOutputStream(file)) {
            // one byte more than the limit is read, to tell a file of exactly the limit from a larger one
            written = IOUtils.copyLarge(inputStream, outputStream, 0, LocalVCReceivePackLimits.MAX_BLOB_SIZE_BYTES + 1);
        }
        if (written > LocalVCReceivePackLimits.MAX_BLOB_SIZE_BYTES) {
            FileUtils.deleteQuietly(file);
            throw new IllegalArgumentException("The file exceeds the size limit of " + LocalVCReceivePackLimits.MAX_BLOB_SIZE_BYTES + " bytes");
        }
    }

    /**
     * Refuses a path in which the file or one of its folders is a symbolic link, as writing to it would leave the repository.
     *
     * @param repository   the repository the path belongs to
     * @param relativePath the repository-relative path of the file or folder to write
     * @throws IllegalArgumentException if a symbolic link is part of the path
     */
    public void checkNoSymbolicLinkOnPathElseThrow(Repository repository, Path relativePath) {
        Path root = repository.getLocalPath();
        Path current = root;
        // An absolute path inside the repository is checked element by element below the repository root, as an iteration would otherwise skip the root component
        Path elements = relativePath.isAbsolute() && relativePath.startsWith(root) ? root.relativize(relativePath) : relativePath;
        if (elements.isAbsolute()) {
            throw new IllegalArgumentException("The path is not inside the repository");
        }
        for (Path element : elements) {
            current = current.resolve(element);
            if (Files.isSymbolicLink(current)) {
                throw new IllegalArgumentException("The path contains a symbolic link: " + element);
            }
        }
    }

    /**
     * Create a folder in a repository.
     *
     * @param repository  in which the folder should be created.
     * @param folderPath  of the folder to be created.
     * @param inputStream byte representation of the folder to be created.
     * @throws IOException if the inputStream is corrupt, the folder can't be stored, the repository is unavailable, etc.
     */
    public void createFolder(Repository repository, String folderPath, InputStream inputStream) throws IOException {
        Path safePath = checkIfPathIsValidAndExistenceAndReturnSafePath(repository, folderPath, false);
        checkIfPathAndFileAreValidAndReturnSafeFile(repository, safePath);
        checkNoSymbolicLinkOnPathElseThrow(repository, safePath);
        Path directory = repository.getLocalPath().resolve(safePath);
        writeEditorUpload(repository, inputStream, upload -> {
            Files.createDirectory(directory);
            // We need to add an empty keep file so that the folder can be added to the git repository
            File keep = new File(directory.resolve(".keep"), repository);
            try {
                writeWithinSizeLimit(upload, keep);
            }
            catch (IOException | RuntimeException e) {
                // Remove what this call created, so that a retry with valid content does not fail on the existing folder. Only the marker file and a folder that is empty
                // afterwards are removed: a concurrent request may already have added files to the folder.
                FileUtils.deleteQuietly(keep);
                try (var remaining = Files.newDirectoryStream(directory)) {
                    if (!remaining.iterator().hasNext()) {
                        Files.deleteIfExists(directory);
                    }
                }
                catch (IOException cleanupFailure) {
                    e.addSuppressed(cleanupFailure);
                }
                throw e;
            }
        });
    }

    /**
     * Validates a repository-relative path and ensures that it cannot escape the
     * repository's local root directory.
     * <p>
     * This method performs the following steps:
     * <ul>
     * <li>Unescapes the given path to handle encoded input.</li>
     * <li>Normalizes the path to eliminate redundant elements such as {@code "."}.</li>
     * <li>Resolves the path against the repository's local root directory.</li>
     * <li>Verifies that the resulting absolute path is still located within the repository
     * root (prevents path traversal attacks).</li>
     * </ul>
     *
     * @param repository the repository against which the path is validated
     * @param path       a repository-relative path (potentially escaped)
     * @return a normalized, repository-safe relative {@link Path}
     *
     * @throws IllegalArgumentException if the resolved path escapes the repository root or is otherwise unsafe
     */
    private Path checkIfPathIsValidAndReturnSafePath(@NonNull Repository repository, String path) {

        String unescapedPath = StringEscapeUtils.unescapeJava(path);
        Path normalizedInputPath = Path.of(unescapedPath).normalize();

        Path localPath = repository.getLocalPath();
        if (localPath == null) {
            throw new IllegalStateException("The repository has no local path");
        }
        Path repositoryRoot = localPath.normalize().toAbsolutePath();
        Path resolvedAbsolutePath = repositoryRoot.resolve(normalizedInputPath).normalize();

        if (!resolvedAbsolutePath.startsWith(repositoryRoot)) {
            throw new IllegalArgumentException("Illegal path traversal attempt detected. Resolved path escapes repository root. Input: " + path);
        }

        return normalizedInputPath;
    }

    /**
     * Validates a repository-relative path and verifies its existence according
     * to the given expectation.
     * <p>
     * This method performs the following checks:
     * <ul>
     * <li>Ensures that the given path is syntactically valid and safe within the repository
     * (e.g. no path traversal).</li>
     * <li>Resolves the path against the repository's local root directory.</li>
     * <li>Verifies whether the resolved path exists or does not exist, depending on
     * {@code shouldExist}.</li>
     * </ul>
     *
     * @param repository  the repository against which the path is validated
     * @param path        a repository-relative path
     * @param shouldExist {@code true} if the file or directory is expected to exist;
     *                        {@code false} if it must not exist
     * @return the validated, repository-safe relative path
     *
     * @throws IllegalArgumentException if the path is invalid, unsafe, or if the existence check does not match the expectation (e.g. a missing file when {@code shouldExist} is
     *                                      {@code true},
     *                                      or an already existing file when {@code shouldExist} is {@code false})
     */
    private Path checkIfPathIsValidAndExistenceAndReturnSafePath(Repository repository, String path, boolean shouldExist) {
        Path safePath = checkIfPathIsValidAndReturnSafePath(repository, path);
        Path fullPath = repository.getLocalPath().resolve(safePath);

        boolean exists = fullPath.toFile().exists();

        if (shouldExist && !exists) {
            throw new IllegalArgumentException("Expected file to exist, but it does not: " + fullPath);
        }

        if (!shouldExist && exists) {
            throw new IllegalArgumentException("Expected file to not exist, but it already exists: " + fullPath);
        }

        return safePath;
    }

    /**
     * Validates a repository-relative path and ensures that it refers to a valid,
     * non-conflicting file within the given repository.
     * <p>
     * This method performs the following checks:
     * <ul>
     * <li>Ensures that no file with the same path already exists in the repository
     * (e.g. to avoid name collisions).</li>
     * <li>Resolves the path against the repository's local root directory.</li>
     * <li>Verifies that the resolved file is considered valid according to the
     * repository's constraints (e.g. location, permissions, or repository rules).</li>
     * </ul>
     *
     * @param repository the repository against which the path is validated
     * @param path       a repository-relative path
     * @return a validated {@link File} instance representing the resolved path in the repository
     *
     * @throws IllegalArgumentException if a file with the given path already exists in the repository or if the resolved file violates repository validity constraints
     */
    private File checkIfPathAndFileAreValidAndReturnSafeFile(Repository repository, Path path) {
        if (gitService.getFileByName(repository, path.toString()).isPresent()) {
            throw new IllegalArgumentException("A file with the given path already exists in the repository: " + path);
        }

        File file = new File(repository.getLocalPath().resolve(path).toFile(), repository);

        if (!repository.isValidFile(file)) {
            throw new IllegalArgumentException("The resolved file is not valid within the repository constraints: " + file.getPath());
        }

        return file;
    }

    /**
     * Renames an existing file in the given repository to a new filename within the same directory.
     * <p>
     * This method performs the following checks:
     * <ul>
     * <li>Validates that {@code fileMove.currentFilePath()} is a safe repository-relative path and that the file exists.</li>
     * <li>Resolves the current file via {@code gitService} and verifies that it is valid according to repository constraints.</li>
     * <li>Sanitizes {@code fileMove.newFilename()} and constructs the target path in the same parent directory.</li>
     * <li>Validates that the target file path is allowed and does not already exist.</li>
     * </ul>
     *
     * @param repository the repository in which the file is located
     * @param fileMove   DTO describing the current repository-relative path and the new filename
     *
     * @throws FileNotFoundException      if the file referenced by {@code fileMove.currentFilePath()} does not exist in the repository
     * @throws FileAlreadyExistsException if a file with the resulting target path already exists
     * @throws IllegalArgumentException   if the current path or the resulting target path is unsafe/invalid for the repository, or if the rename operation fails on the filesystem
     */
    public void renameFile(Repository repository, FileMove fileMove) throws IOException, IllegalArgumentException {

        Path currentSafePath = checkIfPathIsValidAndExistenceAndReturnSafePath(repository, fileMove.currentFilePath(), true);
        String newFilename = FileUtil.sanitizeFilename(fileMove.newFilename());

        Optional<File> existingFileOpt = gitService.getFileByName(repository, currentSafePath.toString());
        if (existingFileOpt.isEmpty()) {
            throw new FileNotFoundException("File to rename not found in repository: " + currentSafePath);
        }

        File existingFile = existingFileOpt.get();
        if (!repository.isValidFile(existingFile)) {
            throw new IllegalArgumentException("Resolved existing file is not valid within repository constraints: " + existingFile.getPath());
        }

        File newFile = new File(existingFile.toPath().getParent().resolve(newFilename), repository);
        if (!repository.isValidFile(newFile)) {
            throw new IllegalArgumentException(
                    "Target file path is not valid within repository constraints. " + "Existing: " + existingFile.getPath() + ", target: " + newFile.getPath());
        }

        // Important: use repository-relative path for lookup (avoid relying on File#toString format).
        String newRepositoryRelativePath = repository.getLocalPath().relativize(newFile.toPath()).toString();
        if (gitService.getFileByName(repository, newRepositoryRelativePath).isPresent()) {
            throw new FileAlreadyExistsException("Cannot rename because target already exists in repository: " + newRepositoryRelativePath);
        }

        try (var ignored = gitService.admitEditorWrite(repository)) {
            if (!existingFile.renameTo(newFile)) {
                throw new IllegalArgumentException("Rename failed on filesystem. Existing: " + existingFile.getPath() + ", target: " + newFile.getPath());
            }
        }
    }

    /**
     * Deletes an existing file or directory from the given repository.
     * <p>
     * This method performs the following checks:
     * <ul>
     * <li>Validates that {@code filename} is a safe repository-relative path and that it exists.</li>
     * <li>Resolves the file via {@code gitService} and verifies that it is valid according to repository constraints.</li>
     * </ul>
     * If the resolved path points to a regular file it is deleted via {@link Files#delete(java.nio.file.Path)}.
     * If it points to a directory it is deleted recursively.
     *
     * @param repository the repository in which the file/directory to delete is located
     * @param filename   repository-relative path of the file/directory to delete
     *
     * @throws FileNotFoundException    if the file/directory does not exist in the repository
     * @throws IllegalArgumentException if {@code filename} is unsafe/invalid or if the resolved file violates repository constraints
     * @throws IOException              if deletion fails at the filesystem level
     */
    public void deleteFile(Repository repository, String filename) throws IllegalArgumentException, IOException {

        Path safePath = checkIfPathIsValidAndExistenceAndReturnSafePath(repository, filename, true);
        Optional<File> fileOpt = gitService.getFileByName(repository, safePath.toString());

        if (fileOpt.isEmpty()) {
            throw new FileNotFoundException("File to delete not found in repository: " + safePath);
        }

        File file = fileOpt.get();
        if (!repository.isValidFile(file)) {
            throw new IllegalArgumentException("Resolved file is not valid within repository constraints: " + file.getPath());
        }

        try (var ignored = gitService.admitEditorWrite(repository)) {
            if (file.isFile()) {
                Files.delete(file.toPath());
            }
            else {
                FileUtils.deleteDirectory(file);
            }
        }
    }

    /**
     * Pull from a git repository.
     *
     * @param repository for which to pull the current state of the remote.
     */
    public void pullChanges(Repository repository) {
        gitService.pullIgnoreConflicts(repository);
    }

    /**
     * Commit all staged and un-staged changes in the given repository.
     *
     * @param repository           for which to execute the commit.
     * @param user                 the user who has committed the changes in the online editor
     * @param authorizePublication the authorization check run before publishing the commit
     * @return the id of the commit that was created
     * @throws GitAPIException if the staging/committing process fails.
     */
    public String commitChanges(Repository repository, User user, WorkingCopyCommit.Publication authorizePublication) throws GitAPIException {
        return WorkingCopyCommit.commitChanges(gitService, bareGitRepositoryService, repository, "Changes by Online Editor", user, authorizePublication);
    }

    /**
     * Saves a preliminary access log for a push from the code editor, and returns it
     *
     * @param repository for which to execute the commit.
     * @param user       the user who has committed the changes in the online editor
     * @param domainId   the id that serves as an abstract identifier for retrieving the repository.
     * @return an Optional of a preliminary VcsAccessLog
     * @throws GitAPIException if accessing the repository fails
     */
    public Optional<VcsAccessLog> savePreliminaryCodeEditorAccessLog(Repository repository, User user, Long domainId) throws GitAPIException {
        return vcsAccessLogService.isPresent() ? vcsAccessLogService.get().createPreliminaryCodeEditorAccessLog(repository, user, domainId) : Optional.empty();
    }

    /**
     * Retrieve the status of the repository. Also pulls the repository.
     *
     * @param repositoryUri of the repository to check the status for.
     * @param defaultBranch the already used default branch in the remote repository
     * @return a dto to determine the status of the repository.
     * @throws GitAPIException if the repository status can't be retrieved.
     */
    public boolean isWorkingCopyClean(LocalVCRepositoryUri repositoryUri, String defaultBranch) throws GitAPIException {
        if (gitService.archiveAccessEnabled(repositoryUri)) {
            try (var view = gitService.openEditorRead(repositoryUri, () -> gitService.getOrCheckoutRepository(repositoryUri, true, defaultBranch, false))) {
                return !view.retainedLocalChanges() && (!(view.repository() instanceof Repository workingCopy) || gitService.isWorkingCopyClean(workingCopy));
            }
            catch (IOException e) {
                throw new GitException("Could not inspect editor repository", e);
            }
        }
        try (var repository = gitService.getOrCheckoutRepository(repositoryUri, true, defaultBranch, false)) {
            return gitService.isWorkingCopyClean(repository);
        }
    }

    /**
     * Get the content of a file from the given repository.
     *
     * @param filename   of the file to retrieve.
     * @param repository the repository to retrieve the file from.
     * @return the file if available.
     * @throws IOException if the file can't be retrieved.
     */
    public ResponseEntity<byte[]> getFileFromRepository(String filename, Repository repository) throws IOException {
        return fileAttachment(filename, getFile(repository, filename));
    }

    private ResponseEntity<byte[]> fileAttachment(String filename, byte[] out) {
        HttpHeaders responseHeaders = new HttpHeaders();
        // Prevent the file from being interpreted as HTML by the browser when opened directly:
        responseHeaders.setContentDisposition(ContentDisposition.builder("attachment").filename(filename).build());
        return new ResponseEntity<>(out, responseHeaders, HttpStatus.OK);
    }
}
