package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.service.TempFileUtilService.publishAtomically;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.READ;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.function.BooleanSupplier;

import org.apache.commons.io.file.PathUtils;
import org.apache.commons.io.function.IOSupplier;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.util.FS;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Converts an inactive bare repository to a readable ZIP and restores it on demand. */
public final class RepositoryArchive {

    private static final Logger log = LoggerFactory.getLogger(RepositoryArchive.class);

    private RepositoryArchive() {
    }

    public static Path zipPath(Path live) {
        return live.resolveSibling(live.getFileName() + ".zip");
    }

    public static boolean isArchived(Repository repository) {
        return repository instanceof ArchivedGitRepository;
    }

    public static Repository open(Path live, Runnable onClose) throws IOException {
        return ArchivedGitRepository.open(zipPath(live), onClose);
    }

    public static Repository open(Path live) throws IOException {
        return open(live, () -> {
        });
    }

    /**
     * Writes a verified archive of an inactive bare repository.
     *
     * @param live canonical path of the bare directory
     * @return true when this call published the archive
     * @throws IOException if staging, verification or cutover fails
     */
    public static boolean archive(Path live) throws IOException {
        return archive(live, () -> true);
    }

    /**
     * Archives a repository while the owning participation or exercise remains eligible.
     *
     * @param live          canonical path of the bare directory
     * @param stillEligible checks the current policy during staging and immediately before publication
     * @return true when this call published the archive
     * @throws IOException if staging, verification or cutover fails
     */
    public static boolean archive(Path live, BooleanSupplier stillEligible) throws IOException {
        return archive(live, stillEligible, () -> RepositoryStorageLocks.UNGUARDED);
    }

    /** Build the ZIP while the repository is available. Skip publication if a local request is using it. */
    static boolean archive(Path live, BooleanSupplier stillEligible, IOSupplier<RepositoryStorageLocks.Lease> cutover) throws IOException {
        var zip = zipPath(live);
        if (!Files.isDirectory(live, NOFOLLOW_LINKS) || !stillEligible.getAsBoolean()) {
            return false;
        }
        if (Files.exists(zip, NOFOLLOW_LINKS)) {
            throw new IOException("Conflicting repository generations at " + live);
        }

        // The scheduler owns this workspace. Keep the source untouched until a complete ZIP can be opened.
        var scratch = createWorkspace(live, ".archive-staging");
        var staged = scratch.resolve("repository.zip");
        var original = scratch.resolve("original");
        var guard = new StagingGuard(stillEligible);
        try {
            FS.getFileStoreAttributes(live.getParent());
            try (var source = openFileRepository(live)) {
                ArchiveContents.write(source, live, staged, guard);
                try (var virtual = ArchivedGitRepository.open(staged, () -> {
                })) {
                    ArchiveContents.compareRefs(source, virtual, guard);
                }
            }
            try (var contents = ArchiveContents.open(staged)) {
                contents.verify();
                force(staged);
                guard.recheck();
                try (var lease = cutover.get()) {
                    if (lease == null) {
                        return false;
                    }
                    publishAtomically(staged, zip);
                    force(live.getParent());
                    publishAtomically(live, original);
                    // Never discard a write completed during staging. The saved directory is the actual tree we are retiring.
                    try {
                        contents.verifyTree(original, guard);
                    }
                    catch (IOException | RuntimeException e) {
                        publishAtomically(original, live);
                        Files.delete(zip);
                        throw e;
                    }
                }
            }
            PathUtils.deleteDirectory(original);
            return true;
        }
        catch (ArchiveContents.UnsupportedRepositoryException e) {
            log.debug("Deferred archiving of {}: {}", live, e.getMessage());
            return false;
        }
        finally {
            Files.deleteIfExists(staged);
            // Retain the source for inspection if reverting a failed publication was impossible.
            if (Files.notExists(original, NOFOLLOW_LINKS)) {
                Files.delete(scratch);
            }
        }
    }

    /**
     * Restore the bare repository for a permitted write. The ZIP remains available until the full directory is published.
     *
     * @param live location of the writable bare repository
     * @throws IOException if the ZIP cannot be read or the restored directory cannot be published
     */
    public static void restore(Path live) throws IOException {
        var zip = zipPath(live);
        if (Files.exists(live, NOFOLLOW_LINKS)) {
            if (Files.exists(zip, NOFOLLOW_LINKS)) {
                throw new IOException("Conflicting repository generations at " + live);
            }
            return;
        }
        if (Files.notExists(zip, NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(live.toString());
        }
        // The caller holds the exclusive storage transition. A previous extraction can therefore only be an interrupted one.
        Path previous = live.resolveSibling(live.getFileName() + ".restore-staging");
        if (Files.isDirectory(previous, NOFOLLOW_LINKS)) {
            PathUtils.deleteDirectory(previous);
        }
        var scratch = createWorkspace(live, ".restore-staging");
        var trial = scratch.resolve("repository");
        var guard = new StagingGuard(() -> true);
        try {
            try (var contents = ArchiveContents.open(zip)) {
                contents.extract(trial, guard);
                contents.verifyTree(trial, guard);
            }
            publishAtomically(trial, live);
            force(live.getParent());
            Files.delete(zip);
        }
        finally {
            PathUtils.deleteDirectory(scratch);
        }
    }

    // Keep the workspace private and on the repository volume for atomic publication.
    private static Path createWorkspace(Path live, String suffix) throws IOException {
        return Files.createDirectory(live.resolveSibling(live.getFileName() + suffix), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    }

    private static Repository openFileRepository(Path dir) throws IOException {
        return new FileRepositoryBuilder().setGitDir(dir.toFile()).setBare().setMustExist(true).build();
    }

    static final class StagingGuard {

        private static final long ELIGIBILITY_INTERVAL = Duration.ofSeconds(5).toNanos();

        private final BooleanSupplier eligibility;

        private long lastEligibility = System.nanoTime();

        StagingGuard(BooleanSupplier eligibility) {
            this.eligibility = eligibility;
        }

        void checkpoint() throws IOException {
            if (Thread.currentThread().isInterrupted() || System.nanoTime() - lastEligibility >= ELIGIBILITY_INTERVAL) {
                recheck();
            }
        }

        void recheck() throws IOException {
            if (Thread.currentThread().isInterrupted() || !eligibility.getAsBoolean()) {
                throw new ArchiveContents.UnsupportedRepositoryException("Repository is no longer eligible for archival");
            }
            lastEligibility = System.nanoTime();
        }
    }

    static void force(Path path) throws IOException {
        try (var channel = FileChannel.open(path, READ)) {
            channel.force(true);
        }
    }

}
