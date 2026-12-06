package de.tum.cit.aet.artemis.core.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.util.UUID;

import org.apache.commons.io.FileUtils;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Utility service for creating temporary files and directories.
 * <p>
 * All temporary files and directories should be created using this service to ensure
 * proper isolation within the configured temp path ({@code artemis.temp-path}).
 * <p>
 * <b>Important:</b> Code must NOT directly call {@link Files#createTempDirectory} or
 * {@link Files#createTempFile}. This is enforced by an architecture test.
 *
 * @see de.tum.cit.aet.artemis.core.architecture.TempFileArchitectureTest
 */
@Profile({ PROFILE_CORE, PROFILE_BUILDAGENT })
@Lazy
@Service
public class TempFileUtilService {

    private static final Logger log = LoggerFactory.getLogger(TempFileUtilService.class);

    private Path tempPath;

    /**
     * Default constructor for Spring dependency injection.
     * The tempPath will be injected via {@code @Value}.
     */
    public TempFileUtilService() {
        // tempPath is set by Spring via @Value
    }

    /**
     * Constructor for manual instantiation (e.g., in unit tests without Spring context).
     *
     * @param tempPath the base path for temporary files
     */
    public TempFileUtilService(Path tempPath) {
        this.tempPath = tempPath;
    }

    @Value("${artemis.temp-path}")
    void setTempPath(Path tempPath) {
        this.tempPath = tempPath;
    }

    /**
     * Creates a temporary directory within the configured temp path.
     *
     * @param prefix the prefix string to be used in generating the directory's name
     * @return the path to the newly created directory
     * @throws IOException if an I/O error occurs or the temp directory does not exist
     */
    public Path createTempDirectory(String prefix) throws IOException {
        Files.createDirectories(tempPath);
        return Files.createTempDirectory(tempPath, prefix);
    }

    /**
     * Creates a temporary directory within the specified parent directory.
     * <p>
     * Use this method when you need to create subdirectories within an already-created
     * temp directory, or when using a different base path (e.g., data-export-path).
     *
     * @param parent the parent directory path
     * @param prefix the prefix string to be used in generating the directory's name
     * @return the path to the newly created directory
     * @throws IOException if an I/O error occurs or the parent directory does not exist
     */
    public @NonNull Path createTempDirectory(Path parent, String prefix) throws IOException {
        Files.createDirectories(parent);
        return Files.createTempDirectory(parent, prefix);
    }

    /**
     * Creates a temporary file within the configured temp path.
     *
     * @param prefix the prefix string to be used in generating the file's name
     * @param suffix the suffix string to be used in generating the file's name (e.g., ".txt")
     * @return the path to the newly created file
     * @throws IOException if an I/O error occurs or the temp directory does not exist
     */
    public Path createTempFile(String prefix, String suffix) throws IOException {
        Files.createDirectories(tempPath);
        return Files.createTempFile(tempPath, prefix, suffix);
    }

    /**
     * Creates a temporary file within the specified parent directory.
     * <p>
     * Use this method when you need to create temp files within an already-created
     * temp directory, or when using a different base path.
     *
     * @param parent     the parent directory path
     * @param prefix     the prefix string to be used in generating the file's name
     * @param suffix     the suffix string to be used in generating the file's name (e.g., ".txt")
     * @param attributes attributes to set when creating the file
     * @return the path to the newly created file
     * @throws IOException if an I/O error occurs or the parent directory does not exist
     */
    public Path createTempFile(Path parent, String prefix, String suffix, FileAttribute<?>... attributes) throws IOException {
        Files.createDirectories(parent);
        return Files.createTempFile(parent, prefix, suffix, attributes);
    }

    /**
     * Replaces a file through a temporary file in the target directory. The final move is atomic where the file system supports it, so readers never observe partially written
     * contents.
     *
     * @param trustedRoot the trusted root directory that must contain the target
     * @param targetPath  the file to create or replace
     * @param fileData    the complete replacement contents
     * @return the target path
     * @throws IOException if the replacement cannot be installed
     */
    public Path replaceFileAtomically(Path trustedRoot, Path targetPath, byte[] fileData) throws IOException {
        Path normalizedRoot = trustedRoot.toAbsolutePath().normalize();
        Path normalizedTarget = targetPath.toAbsolutePath().normalize();
        if (normalizedTarget.equals(normalizedRoot) || !normalizedTarget.startsWith(normalizedRoot)) {
            throw new IOException("Atomic replacement target must be contained in the trusted root");
        }

        // Keep the temporary name independent of the target name so valid long target filenames do not exceed the file system's per-component limit.
        Path temporaryPath = createTempFile(normalizedTarget.getParent(), ".replace-", ".tmp");
        try {
            FileUtils.writeByteArrayToFile(temporaryPath.toFile(), fileData);
            moveReplacing(temporaryPath, normalizedTarget);
            return normalizedTarget;
        }
        finally {
            try {
                Files.deleteIfExists(temporaryPath);
            }
            catch (IOException cleanupException) {
                log.warn("Failed to clean up atomic-replacement temporary file {}", temporaryPath, cleanupException);
            }
        }
    }

    /**
     * Publishes a file or directory that was written under a temporary name by renaming it into place in one step.
     *
     * <p>
     * The point is that the target never exists half written: either the rename happened or it did not. Apache's
     * {@code FileUtils.moveFile} and {@code moveDirectory} cannot promise that, because they fall back to copying and
     * deleting when the rename fails, and a copy that fails part way leaves an incomplete target behind that the
     * caller's cleanup does not cover. This is the one place in the code base that is allowed to call
     * {@link Files#move}, which {@code ArchitectureTest.testFileWriteUsage} otherwise rejects.
     *
     * <p>
     * Both paths have to live on the same file store, which callers get by keeping the temporary name a sibling of the
     * final one. They are not on the same store if that is not the case, and the move fails rather than silently
     * copying.
     *
     * @param temporaryPath the path the content was written to
     * @param targetPath    the path it should appear under, in the same directory
     * @throws IOException if the rename fails, including when the two paths do not share a file store
     */
    public static void publishAtomically(Path temporaryPath, Path targetPath) throws IOException {
        Files.move(temporaryPath, targetPath, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Renames a complete staged file on the same file store without requesting replacement. The caller serializes competing publications because a provider may check for
     * an existing destination separately from the rename. ATOMIC_MOVE would allow the provider to replace an existing destination.
     *
     * @param staged the completed file on the destination file store
     * @param target the final path
     * @return whether the file was published
     * @throws IOException if the file could not be published
     */
    public static boolean publishIfAbsent(Path staged, Path target) throws IOException {
        try {
            Files.move(staged, target);
            return true;
        }
        catch (FileAlreadyExistsException _) {
            return false;
        }
    }

    /**
     * Installs a staged file in place of its target, using an atomic rename where supported. On POSIX file systems, a replacement keeps the target's group and permission bits
     * and a new file uses ordinary creation permissions for the target directory. The JDK's Linux POSIX attribute view exposes only mode bits, so extended ACL
     * entries on a replacement come from the parent directory.
     *
     * @param source the temporary file in the target directory
     * @param target the destination to create or replace
     * @throws IOException if the file could not be moved
     */
    public void moveReplacing(Path source, Path target) throws IOException {
        var targetView = Files.getFileAttributeView(target, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (targetView != null) {
            var attributes = publicationAttributes(source.getParent(), targetView);
            var stagedView = Files.getFileAttributeView(source, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (!stagedView.readAttributes().group().equals(attributes.group())) {
                try {
                    stagedView.setGroup(attributes.group());
                }
                catch (IOException cause) {
                    String message = "Cannot replace %s: the staged upload could not be assigned to group %s".formatted(target, attributes.group().getName());
                    log.warn(message, cause);
                    throw new IOException(message, cause);
                }
            }
            stagedView.setPermissions(attributes.permissions());
        }
        try {
            source.getFileSystem().provider().move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (AtomicMoveNotSupportedException | FileAlreadyExistsException ignored) {
            source.getFileSystem().provider().move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private PosixFileAttributes publicationAttributes(Path directory, PosixFileAttributeView targetView) throws IOException {
        try {
            var attributes = targetView.readAttributes();
            if (attributes.isRegularFile()) {
                return attributes;
            }
        }
        catch (NoSuchFileException _) {
            // A new upload uses the directory's normal file creation permissions.
        }
        // Let the filesystem apply the current umask or default ACL to an empty sibling. The staged upload stays private while it is being written.
        Path sibling = Files.createFile(directory.resolve(".permissions-" + UUID.randomUUID() + ".tmp"));
        try {
            return Files.readAttributes(sibling, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }
        finally {
            Files.delete(sibling);
        }
    }

    /**
     * Returns the configured temp path.
     *
     * @return the temp path
     */
    public Path getTempPath() {
        return tempPath;
    }
}
