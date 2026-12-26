package de.tum.cit.aet.artemis.admin.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.ReadOnlyFileSystemException;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Collections;
import java.util.Set;

import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.io.function.IOSupplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.admin.dto.ExerciseStatementStylesheetDTO;
import de.tum.cit.aet.artemis.admin.dto.UpdateExerciseStatementStylesheetDTO;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;

/** Edits the same deployment file that the public static resource handler serves ahead of its packaged fallback. */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ExerciseStatementStylesheetService {

    public static final String FILENAME = "exercise-statement.css";

    private static final String RESOURCE_PATH = "public/" + FILENAME;

    private static final Set<PosixFilePermission> WRITE_PERMISSIONS = Set.of(PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_WRITE, PosixFilePermission.OTHERS_WRITE);

    private final Path stylesheet;

    private final DistributedLock lock;

    public ExerciseStatementStylesheetService(@Value("#{systemProperties['user.dir']}") Path runDirectory, DistributedDataProvider provider) {
        stylesheet = runDirectory.resolve(RESOURCE_PATH);
        lock = provider.getLock("exercise-statement-stylesheet");
    }

    /**
     * Reads the effective stylesheet without creating an override on disk.
     *
     * @return the current content, revision and deployment write capability
     */
    public ExerciseStatementStylesheetDTO getStylesheet() {
        return withLock(() -> snapshot(readContents(), isWritable()));
    }

    /**
     * Captures the bytes for a public response. The lock is released before Spring writes the response to the client.
     * When there is no deployment file, the packaged fallback can be served immediately, even during a concurrent first save.
     *
     * @return the stylesheet bytes as of this read
     * @throws IOException if the packaged stylesheet cannot be read
     */
    public byte[] readPublicStylesheet() throws IOException {
        return Files.notExists(stylesheet) ? packagedStylesheet() : withLock(this::readContents);
    }

    private byte[] readContents() throws IOException {
        try {
            return Files.readAllBytes(stylesheet);
        }
        catch (NoSuchFileException _) {
            return packagedStylesheet();
        }
    }

    /**
     * Saves the CSS only if it was based on the current revision. Cluster nodes sharing a file serialize the comparison and update.
     *
     * @param update the replacement CSS and the revision to compare
     * @return the saved stylesheet
     */
    public ExerciseStatementStylesheetDTO updateStylesheet(UpdateExerciseStatementStylesheetDTO update) {
        return withLock(() -> {
            if (!isWritable()) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The deployment stylesheet is read-only");
            }
            byte[] replacement = update.css().getBytes(UTF_8);
            try {
                if (Files.notExists(stylesheet)) {
                    requireRevision(packagedStylesheet(), update.revision());
                    Files.createDirectories(stylesheet.getParent());
                    createStylesheet(replacement);
                }
                else {
                    updateExistingStylesheet(replacement, update.revision());
                }
            }
            catch (FileAlreadyExistsException | NoSuchFileException ex) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The deployment stylesheet changed while saving", ex);
            }
            return snapshot(replacement, true);
        });
    }

    private void createStylesheet(byte[] content) throws IOException {
        // Open before the cleanup block: a concurrent deployment may already own the path.
        var created = FileChannel.open(stylesheet, CREATE_NEW, WRITE);
        try (created; var output = Channels.newOutputStream(created)) {
            replaceContents(created, output, content);
        }
        catch (IOException ex) {
            try {
                Files.deleteIfExists(stylesheet);
            }
            catch (IOException cleanupFailure) {
                ex.addSuppressed(cleanupFailure);
            }
            throw ex;
        }
    }

    private void updateExistingStylesheet(byte[] replacement, String revision) throws IOException {
        // Replacing the inode would disconnect single-file bind mounts and discard deployment-owned ACLs.
        try (var channel = FileChannel.open(stylesheet, READ, WRITE); var input = Channels.newInputStream(channel); var output = Channels.newOutputStream(channel)) {
            byte[] original = input.readAllBytes();
            requireRevision(original, revision);
            try {
                replaceContents(channel, output, replacement);
            }
            catch (IOException ex) {
                try {
                    replaceContents(channel, output, original);
                }
                catch (IOException restoreFailure) {
                    ex.addSuppressed(restoreFailure);
                }
                throw ex;
            }
        }
    }

    private static void replaceContents(FileChannel channel, OutputStream output, byte[] content) throws IOException {
        channel.position(0);
        output.write(content);
        channel.truncate(content.length);
        channel.force(true);
    }

    private static ExerciseStatementStylesheetDTO snapshot(byte[] content, boolean writable) {
        return new ExerciseStatementStylesheetDTO(new String(content, UTF_8), DigestUtils.sha256Hex(content), writable);
    }

    private static void requireRevision(byte[] content, String revision) {
        if (!DigestUtils.sha256Hex(content).equals(revision)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The deployment stylesheet has changed");
        }
    }

    private static byte[] packagedStylesheet() throws IOException {
        return new ClassPathResource(RESOURCE_PATH).getContentAsByteArray();
    }

    private boolean isWritable() throws IOException {
        Path target = stylesheet;
        if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
            target = Files.notExists(target.getParent(), LinkOption.NOFOLLOW_LINKS) ? target.getParent().getParent() : target.getParent();
            if (!Files.isDirectory(target) || !Files.isExecutable(target)) {
                return false;
            }
        }
        else if (!Files.isRegularFile(target)) {
            return false;
        }
        if (!Files.isWritable(target) || Files.getFileStore(target).isReadOnly()) {
            return false;
        }
        // Even a privileged process must respect an operator explicitly marking the deployment file or directory read-only.
        var posix = Files.getFileAttributeView(target, PosixFileAttributeView.class);
        return posix == null || !Collections.disjoint(posix.readAttributes().permissions(), WRITE_PERMISSIONS);
    }

    private <T> T withLock(IOSupplier<T> operation) {
        lock.lock();
        try {
            return operation.get();
        }
        catch (AccessDeniedException | ReadOnlyFileSystemException ex) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access to the deployment stylesheet is restricted", ex);
        }
        catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to access the deployment stylesheet", ex);
        }
        finally {
            lock.unlock();
        }
    }
}
