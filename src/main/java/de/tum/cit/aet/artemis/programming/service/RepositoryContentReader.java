package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.BinaryFileExtensionConfiguration.isBinaryFile;
import static de.tum.cit.aet.artemis.programming.service.RepositoryService.MAX_FILE_CONTENT_BYTES;
import static de.tum.cit.aet.artemis.programming.service.RepositoryService.MAX_SELECTED_FILES_TOTAL_SIZE_BYTES;
import static de.tum.cit.aet.artemis.programming.service.RepositoryService.MAX_SELECTED_FILE_SIZE_BYTES;
import static de.tum.cit.aet.artemis.programming.service.RepositoryService.MAX_TOTAL_CONTENT_BYTES;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevSort;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.WorkingTreeIterator;
import org.eclipse.jgit.treewalk.filter.PathFilterGroup;
import org.eclipse.jgit.treewalk.filter.TreeFilter;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.localvc.service.WorkingCopyLocks;
import de.tum.cit.aet.artemis.programming.domain.FileType;

/**
 * Reads file content of a commit through one shared JGit traversal for full-repository exports, selected files, single-file lookups and the bounded context of a language
 * model.
 */
final class RepositoryContentReader {

    private static final Logger log = LoggerFactory.getLogger(RepositoryContentReader.class);

    /** The most entries of a tree that are visited when all files of a repository are read. */
    static final int MAX_TREE_ENTRIES = 100_000;

    enum BinaryFileFilter {
        NONE, EXTENSION, CONTENT, EDITOR, EDITOR_OMIT_BINARIES
    }

    private RepositoryContentReader() {
    }

    static Map<String, @Nullable String> readEditorContent(Repository repository, boolean omitBinaries) throws IOException {
        ObjectId head = repository.resolve(Constants.HEAD);
        var filter = omitBinaries ? BinaryFileFilter.EDITOR_OMIT_BINARIES : BinaryFileFilter.EDITOR;
        if (head == null) {
            return Map.of();
        }
        Set<String> deferred = new HashSet<>();
        var contents = read(repository, head, null, filter, MAX_FILE_CONTENT_BYTES, MAX_TOTAL_CONTENT_BYTES, false, false, null, deferred);
        deferred.forEach(path -> contents.put(path, null));
        return contents;
    }

    static Map<String, ObjectId> editorBlobIds(Repository repository) throws IOException {
        if (repository instanceof de.tum.cit.aet.artemis.programming.domain.Repository workingCopy) {
            Map<String, ObjectId> ids = new HashMap<>();
            try (var lease = WorkingCopyLocks.lockEditor(workingCopy.getLocalPath()); var walk = new TreeWalk(repository); var formatter = new ObjectInserter.Formatter()) {
                var files = new FileTreeIterator(repository);
                var index = walk.addTree(new DirCacheIterator(repository.readDirCache()));
                var workTree = walk.addTree(files);
                files.setDirCacheIterator(walk, index);
                files.setWalkIgnoredDirectories(true);
                walk.setRecursive(true);
                while (walk.next()) {
                    var mode = walk.getFileMode(workTree);
                    if (mode == FileMode.REGULAR_FILE || mode == FileMode.EXECUTABLE_FILE) {
                        var file = walk.getTree(workTree, WorkingTreeIterator.class);
                        // JGit applies the same clean filters and EOL conversions used by git add.
                        long length = file.getEntryContentLength();
                        try (var bytes = file.openEntryStream()) {
                            ids.put(walk.getPathString(), formatter.idFor(Constants.OBJ_BLOB, length, bytes));
                        }
                    }
                }
            }
            return ids;
        }
        ObjectId head = repository.resolve(Constants.HEAD);
        return head == null ? Map.of() : getBlobIdsAtCommit(repository, head);
    }

    static Map<String, FileType> filesAndFolders(Map<String, ObjectId> blobs) {
        Map<String, FileType> files = new HashMap<>();
        for (String path : blobs.keySet()) {
            files.put(path, FileType.FILE);
            for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
                files.put(path.substring(0, slash), FileType.FOLDER);
            }
        }
        return files;
    }

    static Map<String, ObjectId> getBlobIdsAtCommit(Repository bareRepository, String commitId) throws IOException {
        return getBlobIdsAtCommit(bareRepository, requireCommit(bareRepository, commitId));
    }

    static ObjectId requireCommit(Repository bareRepository, String commitId) throws IOException {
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
        return commitObjectId;
    }

    static Map<String, ObjectId> getBlobIdsAtCommit(Repository bareRepository, ObjectId commitObjectId) throws IOException {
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

    @Nullable
    static ObjectId resolveCommit(Repository repository, String commitHash) throws IOException {
        ObjectId commitId = repository.resolve(commitHash + "^{commit}");
        if (commitId == null) {
            log.warn("Cannot resolve a commit in the repository {}", repository.getDirectory());
        }
        return commitId;
    }

    static ObjectLoader openCommittedFile(Repository repository, @Nullable ObjectId commit, String filename) throws IOException {
        if (commit != null) {
            try (var walk = new RevWalk(repository); var file = TreeWalk.forPath(repository, filename, walk.parseCommit(commit).getTree())) {
                if (file != null && file.getFileMode(0) != FileMode.SYMLINK && file.getFileMode(0).getObjectType() == Constants.OBJ_BLOB) {
                    return repository.open(file.getObjectId(0));
                }
            }
        }
        throw new FileNotFoundException("File not found in repository: " + filename);
    }

    static Map<String, String> readLatest(Repository repository, @Nullable ZonedDateTime deadline) throws IOException {
        ObjectId headCommitId = repository.resolve("HEAD");
        if (headCommitId == null) {
            log.warn("Cannot resolve HEAD. The repository might be empty.");
            return Map.of();
        }

        if (deadline == null) {
            return read(repository, headCommitId, null, BinaryFileFilter.EXTENSION, MAX_FILE_CONTENT_BYTES, MAX_TOTAL_CONTENT_BYTES, false, false);
        }
        long epochSeconds = deadline.toInstant().getEpochSecond();
        try (RevWalk walk = new RevWalk(repository)) {
            walk.markStart(walk.parseCommit(headCommitId));
            walk.sort(RevSort.COMMIT_TIME_DESC, true);

            for (RevCommit commit : walk) {
                if (((long) commit.getCommitTime()) <= epochSeconds) {
                    return read(repository, commit.getId(), null, BinaryFileFilter.EXTENSION, MAX_FILE_CONTENT_BYTES, MAX_TOTAL_CONTENT_BYTES, false, false);
                }
            }
        }

        // No commit older than or equal to deadline
        return Map.of();
    }

    static Map<String, String> readCommit(Repository repository, @NonNull String commitHash, @Nullable Set<String> selectedPaths) throws IOException {
        ObjectId commitId = resolveCommit(repository, commitHash);
        if (commitId == null) {
            return Map.of();
        }
        if (selectedPaths != null) {
            return read(repository, commitId, selectedPaths, BinaryFileFilter.CONTENT, MAX_SELECTED_FILE_SIZE_BYTES, MAX_SELECTED_FILES_TOTAL_SIZE_BYTES, false, false);
        }
        // Consumers compare complete snapshots and interpret missing paths as deletions.
        return read(repository, commitId, null, BinaryFileFilter.EXTENSION, MAX_FILE_CONTENT_BYTES, MAX_TOTAL_CONTENT_BYTES, true, true);
    }

    /**
     * Reads file content of a commit.
     *
     * @param repository          The repository from which file contents are retrieved.
     * @param commitId            The commit from which file contents are retrieved.
     * @param selectedFilePaths   The paths to retrieve, or null to traverse all files.
     * @param binaryFileFilter    The strategy used to exclude binary files.
     * @param maxFileSizeBytes    The maximum size of an individual returned file.
     * @param maxTotalSizeBytes   The maximum aggregate size of all returned files.
     * @param failOnLimit         Whether a total size above its maximum is an error. Otherwise the files that no longer fit are left out.
     * @param failOnOversizedFile Whether a file above its maximum is an error. Otherwise the file is left out.
     * @return A map of repository-relative file paths to UTF-8 content.
     * @throws IOException If the commit or file content cannot be read, if the tree has more entries than {@link #MAX_TREE_ENTRIES}, or if a size limit is exceeded and
     *                         {@code failOnLimit} or {@code failOnOversizedFile} is set.
     */
    static Map<String, String> read(Repository repository, @NonNull ObjectId commitId, @Nullable Set<String> selectedFilePaths, BinaryFileFilter binaryFileFilter,
            long maxFileSizeBytes, long maxTotalSizeBytes, boolean failOnLimit, boolean failOnOversizedFile) throws IOException {
        return read(repository, commitId, selectedFilePaths, binaryFileFilter, maxFileSizeBytes, maxTotalSizeBytes, failOnLimit, failOnOversizedFile, null, null);
    }

    /**
     * Like the method above, with a path filter (applied before sizes are counted) and an optional collector for paths skipped because of their size.
     *
     * @param pathFilter   accepts the paths to read, or null to read all
     * @param omittedPaths receives the paths that are left out because of their size, or null
     * @return A map of repository-relative file paths to UTF-8 content.
     * @throws IOException see above
     */
    static Map<String, String> read(Repository repository, @NonNull ObjectId commitId, @Nullable Set<String> selectedFilePaths, BinaryFileFilter binaryFileFilter,
            long maxFileSizeBytes, long maxTotalSizeBytes, boolean failOnLimit, boolean failOnOversizedFile, @Nullable Predicate<String> pathFilter,
            @Nullable Set<String> omittedPaths) throws IOException {
        Map<String, String> filesWithContent = new HashMap<>();
        long totalSize = 0;

        try (RevWalk revWalk = new RevWalk(repository); TreeWalk treeWalk = new TreeWalk(repository)) {
            RevCommit commit = revWalk.parseCommit(commitId);
            treeWalk.addTree(commit.getTree());
            treeWalk.setRecursive(true);
            if (selectedFilePaths != null && selectedFilePaths.isEmpty()) {
                return Map.of();
            }
            // Every entry the walk looks at is counted, also the ones that a path filter rejects. A tree that is bigger than the limit is an error, not a smaller result.
            treeWalk.setFilter(new EntryLimitTreeFilter(selectedFilePaths != null ? PathFilterGroup.createFromStrings(selectedFilePaths) : TreeFilter.ALL, MAX_TREE_ENTRIES));

            while (treeWalk.next()) {
                String path = treeWalk.getPathString();
                if (selectedFilePaths != null && !selectedFilePaths.contains(path)) {
                    continue;
                }
                if (treeWalk.getFileMode(0) == FileMode.SYMLINK || treeWalk.getFileMode(0).getObjectType() != Constants.OBJ_BLOB
                        || (binaryFileFilter == BinaryFileFilter.EXTENSION || binaryFileFilter == BinaryFileFilter.EDITOR_OMIT_BINARIES) && isBinaryFile(path)
                        || pathFilter != null && !pathFilter.test(path)) {
                    continue;
                }

                ObjectId objectId = treeWalk.getObjectId(0);
                try {
                    var blobLoader = repository.open(objectId);
                    long blobSize = blobLoader.getSize();
                    if (blobSize > maxFileSizeBytes) {
                        if (failOnOversizedFile) {
                            throw new IOException("The file " + path + " is larger than " + maxFileSizeBytes + " bytes.");
                        }
                        // The selected files of a read with limits of its own are left out, like a binary file
                        if (omittedPaths != null) {
                            omittedPaths.add(path);
                        }
                        log.debug("Leaving out the file {} of the commit {}: it is larger than {} bytes", path, commitId.name(), maxFileSizeBytes);
                        continue;
                    }
                    if (blobSize > maxTotalSizeBytes - totalSize) {
                        if (failOnLimit) {
                            throw new IOException("The files of the commit add up to more than " + maxTotalSizeBytes + " bytes.");
                        }
                        if (omittedPaths != null) {
                            omittedPaths.add(path);
                        }
                        // Files that fit stay available. Failing would hide all files of a repository that only has a few large ones, e.g. in a dependency folder.
                        log.debug("Leaving out the file {} of the commit {}: the files read so far use up the budget of {} bytes", path, commitId.name(), maxTotalSizeBytes);
                        continue;
                    }
                    byte[] bytes;
                    try (InputStream inputStream = blobLoader.openStream()) {
                        bytes = inputStream.readAllBytes();
                    }
                    if (binaryFileFilter == BinaryFileFilter.CONTENT && RawText.isBinary(bytes)) {
                        continue;
                    }
                    if (binaryFileFilter == BinaryFileFilter.EDITOR || binaryFileFilter == BinaryFileFilter.EDITOR_OMIT_BINARIES) {
                        // Match Files.readString in the working-copy editor, which skips files that cannot be represented as UTF-8.
                        try {
                            filesWithContent.put(path, StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
                        }
                        catch (CharacterCodingException ignored) {
                            continue;
                        }
                    }
                    else {
                        filesWithContent.put(path, new String(bytes, StandardCharsets.UTF_8));
                    }
                    totalSize += blobSize;
                }
                catch (MissingObjectException e) {
                    // Log diagnostic info to help debug intermittent CI failures where objects
                    // appear missing despite being flushed to disk moments before
                    var repoDir = repository.getDirectory();
                    var objectsDir = repoDir != null ? repoDir.toPath().resolve("objects") : null;
                    log.error(
                            "MissingObjectException reading blob {} for file '{}' at commit {} in repo {}. " + "Objects dir exists: {}, pack dir exists: {}, repo isBare: {}. "
                                    + "This may indicate a JGit object visibility race condition on the CI filesystem.",
                            objectId.name(), path, commitId.name(), repoDir, objectsDir != null && Files.exists(objectsDir),
                            objectsDir != null && Files.exists(objectsDir.resolve("pack")), repository.isBare());
                    throw e;
                }
            }
        }
        return filesWithContent;
    }
}
