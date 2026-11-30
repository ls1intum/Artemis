package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.util.FileUtil.publishAtomically;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.READ;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.function.BooleanSupplier;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.file.PathUtils;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.ObjectWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.util.FS;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Publishes a complete bare repository between two sibling representations. Callers hold exclusive storage admission during
 * transitions and recovery and pin the selected generation throughout every read. The transaction directory resides on the
 * repository volume, so recovery does not rely on another volume or a database transaction surviving the same crash.
 */
public final class RepositoryArchive {

    private static final Logger log = LoggerFactory.getLogger(RepositoryArchive.class);

    private static final String RETIRED_FINGERPRINT = "retired.sha256";

    private static final String RECEIVE_PENDING = "receive-v2-pending";

    private static final String RECEIVE_ACCEPTED = "receive-v2-accepted";

    private RepositoryArchive() {
    }

    public static Path zipPath(Path live) {
        return live.resolveSibling(live.getFileName() + ".zip");
    }

    private static Path transaction(Path live) {
        return live.resolveSibling(live.getFileName() + ".archive-transition");
    }

    public static boolean needsRecovery(Path live) throws IOException {
        return exists(transaction(live));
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
     * Writes a verified archive of an exclusively held bare repository.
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
        return archive(live, stillEligible, () -> false);
    }

    /**
     * Archives an eligible repository and yields staging to foreground access on the same storage volume.
     *
     * @param live          canonical path of the exclusively held bare directory
     * @param stillEligible checks the current policy during staging and immediately before publication
     * @param readerWaiting checks whether a foreground operation needs this repository
     * @return true when the verified ZIP replaced its bare directory
     * @throws IOException if staging, verification or cutover fails
     */
    public static boolean archive(Path live, BooleanSupplier stillEligible, BooleanSupplier readerWaiting) throws IOException {
        recover(live);
        if (exists(zipPath(live))) {
            if (exists(live)) {
                throw new IOException("Conflicting repository generations at " + live);
            }
            return false;
        }
        if (!exists(live) || !Files.isDirectory(live, NOFOLLOW_LINKS) || readerWaiting.getAsBoolean() || !stillEligible.getAsBoolean()) {
            return false;
        }
        var guard = new StagingGuard(stillEligible, readerWaiting);
        // Only the scheduling node owns this scratch directory. Other nodes may keep opening the live repository
        // while the ZIP is built and checked; a read must never mistake an unfinished candidate for crash recovery.
        var scratch = live.resolveSibling(live.getFileName() + ".archive-staging");
        FS.getFileStoreAttributes(live.getParent());
        if (exists(scratch)) {
            if (!Files.isDirectory(scratch, NOFOLLOW_LINKS)) {
                throw new IOException("Unexpected archive staging path: " + scratch);
            }
            if (Files.isRegularFile(scratch.resolve("archive-candidate"), NOFOLLOW_LINKS)) {
                deleteTree(scratch);
            }
            else {
                // A crash between mkdir and marker creation leaves an empty directory. Preserve any unrecognized content.
                Files.delete(scratch);
            }
        }
        Files.createDirectory(scratch, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        try {
            Files.createFile(scratch.resolve("archive-candidate"));
            stageArchive(live, scratch, guard);
            guard.recheck();
            var tx = begin(live, "archive");
            try {
                move(scratch.resolve(RETIRED_FINGERPRINT), tx.resolve(RETIRED_FINGERPRINT));
                move(scratch.resolve("staging.zip"), zipPath(live));
                move(live, tx.resolve("retired"));
            }
            catch (IOException | RuntimeException e) {
                tryRecover(live, e);
                throw e;
            }
            finish(tx, "archive");
            return true;
        }
        catch (ArchiveContents.UnsupportedRepositoryException ex) {
            log.debug("Deferred archiving of {}: {}", live, ex.getMessage());
            return false;
        }
        finally {
            deleteTree(scratch);
        }
    }

    private static void stageArchive(Path live, Path scratch, StagingGuard guard) throws IOException {
        var staging = scratch.resolve("staging.zip");
        var trial = scratch.resolve("trial");
        try (var source = openFileRepository(live)) {
            ArchiveContents.write(source, live, staging, guard);
            try (var contents = ArchiveContents.open(staging)) {
                contents.extract(trial, guard);
                contents.verifyTree(trial, guard);
                contents.verifyTree(live, guard);
                var fingerprint = scratch.resolve(RETIRED_FINGERPRINT);
                FileUtils.writeByteArrayToFile(fingerprint.toFile(), contents.treeFingerprint());
                force(fingerprint);
            }
            try (var extracted = openFileRepository(trial); var virtual = ArchivedGitRepository.open(staging, () -> {
            })) {
                ArchiveContents.compareRefs(source, extracted, guard);
                ArchiveContents.compareRefs(source, virtual, guard);
            }
        }
        deleteTree(trial);
        force(staging);
    }

    static void prepareReceive(Path live, Repository advertised) throws IOException {
        recover(live);
        if (exists(live) || !(advertised instanceof ArchivedGitRepository archived) || !archived.isGenerationAt(zipPath(live))) {
            throw new IOException("Repository generation changed since advertisement; retry the push");
        }
        var tx = begin(live, RECEIVE_PENDING);
        try {
            stageRestore(live, tx.resolve("trial"));
            move(tx.resolve("trial"), live);
        }
        catch (IOException | RuntimeException e) {
            tryRecover(live, e);
            throw e;
        }
    }

    /**
     * Publishes the verified bare directory for an authorized write. The caller holds exclusive admission until the operation completes.
     *
     * @param live canonical path where the writable directory belongs
     * @throws IOException if the archive cannot be verified or published
     */
    public static void restore(Path live) throws IOException {
        recover(live);
        if (exists(live)) {
            if (exists(zipPath(live))) {
                throw new IOException("Conflicting repository generations at " + live);
            }
            return;
        }
        if (!exists(zipPath(live))) {
            throw new NoSuchFileException(live.toString());
        }
        var tx = begin(live, "restore");
        var trial = tx.resolve("trial");
        try {
            stageRestore(live, trial);
            move(trial, live);
            Files.delete(zipPath(live));
            force(live.getParent());
        }
        catch (IOException | RuntimeException e) {
            tryRecover(live, e);
            throw e;
        }
        finish(tx, "restore");
    }

    private static void stageRestore(Path live, Path trial) throws IOException {
        var guard = new StagingGuard(() -> true, () -> false);
        try (var contents = ArchiveContents.open(zipPath(live))) {
            contents.extract(trial, guard);
            contents.verifyTree(trial, guard);
        }
        try (var virtual = open(live); var extracted = openFileRepository(trial)) {
            ArchiveContents.compareRefs(virtual, extracted, guard);
        }
    }

    /**
     * Finishes an interrupted transition under exclusive admission, retaining its last complete generation.
     *
     * @param live canonical path of the bare repository recorded in the transition
     * @throws IOException if recovery cannot identify a complete generation
     */
    public static void recover(Path live) throws IOException {
        var tx = transaction(live);
        if (!exists(tx)) {
            return;
        }
        if (!Files.isDirectory(tx, NOFOLLOW_LINKS)) {
            throw new IOException("Invalid transition directory " + tx);
        }
        var zip = zipPath(live);
        if (exists(tx.resolve("archive"))) {
            var retired = tx.resolve("retired");
            if (exists(live)) {
                if (exists(retired)) {
                    throw new IOException("Conflicting retired generation at " + live);
                }
                // Live was never retired. Discard only the ZIP published by this transaction.
                Files.deleteIfExists(zip);
            }
            else if (exists(zip)) {
                try (var contents = ArchiveContents.open(zip)) {
                    contents.verify();
                }
                catch (IOException invalidZip) {
                    if (!exists(retired)) {
                        throw invalidZip;
                    }
                    try {
                        verifyRetiredGeneration(retired, tx, zip);
                    }
                    catch (IOException verificationFailure) {
                        invalidZip.addSuppressed(verificationFailure);
                        throw invalidZip;
                    }
                    // Restore the proven source first. A crash before deleting the bad ZIP replays the live branch above.
                    move(retired, live);
                    Files.delete(zip);
                }
            }
            else if (exists(retired)) {
                if (exists(tx.resolve(RETIRED_FINGERPRINT))) {
                    ArchiveContents.verifyRetired(retired, tx.resolve(RETIRED_FINGERPRINT), new StagingGuard(() -> true, () -> false));
                }
                move(retired, live);
            }
            else {
                throw new IOException("Missing archive generations at " + live);
            }
            force(live.getParent());
            finish(tx, "archive");
        }
        else if (exists(tx.resolve(RECEIVE_PENDING)) || exists(tx.resolve(RECEIVE_ACCEPTED))) {
            recoverReceive(live, tx, zip);
        }
        else if (exists(tx.resolve("receive"))) {
            recoverLegacyReceive(live, tx, zip);
        }
        else if (exists(tx.resolve("restore"))) {
            if (!exists(live) && !exists(zip)) {
                throw new IOException("Missing restore generations at " + live);
            }
            if (exists(live) && exists(zip)) {
                try (var contents = ArchiveContents.open(zip)) {
                    contents.verifyTree(live, new StagingGuard(() -> true, () -> false));
                }
                Files.delete(zip);
                force(live.getParent());
            }
            finish(tx, "restore");
        }
        else {
            // Marker creation was interrupted, or cleanup reached its final directory unlink.
            if (exists(live) && exists(zip)) {
                throw new IOException("Missing transition decision for conflicting generations at " + live);
            }
            Files.delete(tx);
            force(live.getParent());
        }
    }

    private static void verifyRetiredGeneration(Path retired, Path tx, Path zip) throws IOException {
        var guard = new StagingGuard(() -> true, () -> false);
        var fingerprint = tx.resolve(RETIRED_FINGERPRINT);
        if (exists(fingerprint)) {
            ArchiveContents.verifyRetired(retired, fingerprint, guard);
        }
        else {
            // Older transactions have no independent fingerprint. Their manifest can still be intact when an archived payload is corrupt.
            try (var contents = ArchiveContents.open(zip)) {
                contents.verifyTree(retired, guard);
            }
        }
    }

    private static void recoverReceive(Path live, Path tx, Path zip) throws IOException {
        boolean pending = receiveMarker(tx, RECEIVE_PENDING);
        boolean accepted = receiveMarker(tx, RECEIVE_ACCEPTED);
        if (pending == accepted) {
            // Both markers can survive an unsuccessful attempt to force or roll back the acceptance record. Ref differences cannot resolve that outcome.
            throw new IOException("Indeterminate receive decision at " + tx);
        }
        force(tx);
        if (accepted) {
            if (!exists(live)) {
                throw new IOException("Missing accepted receive generation at " + live);
            }
            retireReceiveArchive(live, RECEIVE_ACCEPTED);
        }
        else {
            if (!exists(zip)) {
                throw new IOException("Missing unmodified receive archive at " + zip);
            }
            if (exists(live)) {
                move(live, tx.resolve("retired"));
            }
            finish(tx, RECEIVE_PENDING);
        }
    }

    private static boolean receiveMarker(Path tx, String name) throws IOException {
        var marker = tx.resolve(name);
        if (!exists(marker)) {
            return false;
        }
        if (!Files.isRegularFile(marker, NOFOLLOW_LINKS) || Files.size(marker) != 0) {
            throw new IOException("Invalid receive decision record at " + marker);
        }
        return true;
    }

    private static void recoverLegacyReceive(Path live, Path tx, Path zip) throws IOException {
        if (exists(live) && exists(zip)) {
            if (!exists(tx.resolve("unverified"))) {
                try (var before = open(live); var after = openFileRepository(live)) {
                    if (!ArchiveContents.sameRefs(before, after)) {
                        verifyAndForceReceive(live);
                        retireReceiveArchive(live, "receive");
                        return;
                    }
                }
                catch (MissingObjectException incomplete) {
                    try (var contents = ArchiveContents.open(zip)) {
                        contents.verify();
                    }
                }
            }
            move(live, tx.resolve("retired"));
        }
        if (!exists(live) && !exists(zip)) {
            throw new IOException("Missing receive generations at " + live);
        }
        finish(tx, "receive");
    }

    /** Ref updates may start only in the pending generation that prepareReceive made durable. */
    static void beginRefPublication(Path live) throws IOException {
        var tx = transaction(live);
        if (!receiveMarker(tx, RECEIVE_PENDING) || exists(tx.resolve(RECEIVE_ACCEPTED))) {
            throw new IOException("No pending receive at " + live);
        }
    }

    /** Make a changed generation durable before acknowledging the first push or retiring the only cold copy. */
    static void finishAcceptedReceive(Path live) throws IOException {
        beginRefPublication(live);
        verifyAndForceReceive(live);
        var tx = transaction(live);
        var pending = tx.resolve(RECEIVE_PENDING);
        var accepted = tx.resolve(RECEIVE_ACCEPTED);
        try {
            // Rename the already-durable decision inode. Pending and accepted cannot coexist after this transition.
            publishAtomically(pending, accepted);
            force(tx);
        }
        catch (IOException failure) {
            try {
                if (exists(accepted)) {
                    publishAtomically(accepted, pending);
                }
                if (!receiveMarker(tx, RECEIVE_PENDING)) {
                    throw new IOException("Missing pending receive decision at " + tx);
                }
                force(tx);
            }
            catch (IOException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
                // Neither acceptance nor rejection can be promised to the peer until storage can force a decision.
                throw new UncheckedIOException("Indeterminate receive decision at " + tx, failure);
            }
            throw failure;
        }
        try {
            retireReceiveArchive(live, RECEIVE_ACCEPTED);
        }
        catch (IOException cleanupFailure) {
            // The explicit acceptance record and refs are durable. Never report a rejection after this point.
            log.warn("Could not finish cleaning up the accepted receive at {}", live, cleanupFailure);
        }
    }

    private static void verifyAndForceReceive(Path live) throws IOException {
        try (var repository = openFileRepository(live); var walk = new ObjectWalk(repository)) {
            for (var ref : repository.getRefDatabase().getRefsByPrefix(Constants.R_REFS)) {
                if (ref.getObjectId() != null) {
                    walk.markStart(walk.parseAny(ref.getObjectId()));
                }
            }
            var head = repository.resolve(Constants.HEAD);
            if (head != null) {
                walk.markStart(walk.parseAny(head));
            }
            walk.checkConnectivity();
        }
        Files.walkFileTree(live, new SimpleFileVisitor<>() {

            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                // Public receive packs can still hold temporary object files here. Their accepted objects have already migrated.
                return live.equals(dir.getParent()) && dir.getFileName().toString().startsWith(PushQuarantine.DIRECTORY_PREFIX) ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                if (!attrs.isRegularFile()) {
                    throw new IOException("Unexpected file in restored repository: " + path);
                }
                force(path);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                if (error != null) {
                    throw error;
                }
                force(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void retireReceiveArchive(Path live, String operation) throws IOException {
        Files.deleteIfExists(zipPath(live));
        force(live.getParent());
        finish(transaction(live), operation);
    }

    private static Repository openFileRepository(Path dir) throws IOException {
        return new FileRepositoryBuilder().setGitDir(dir.toFile()).setBare().setMustExist(true).build();
    }

    private static void tryRecover(Path live, Throwable failure) {
        try {
            recover(live);
        }
        catch (IOException recoveryFailure) {
            failure.addSuppressed(recoveryFailure);
        }
    }

    static final class StagingGuard {

        private static final long ACCESS_INTERVAL = Duration.ofMillis(200).toNanos();

        private static final long ELIGIBILITY_INTERVAL = Duration.ofSeconds(5).toNanos();

        private final BooleanSupplier eligibility;

        private final BooleanSupplier readerWaiting;

        private long lastEligibility = System.nanoTime();

        private long lastAccess = lastEligibility;

        StagingGuard(BooleanSupplier eligibility, BooleanSupplier readerWaiting) {
            this.eligibility = eligibility;
            this.readerWaiting = readerWaiting;
        }

        void checkpoint() throws IOException {
            long now = System.nanoTime();
            if (Thread.currentThread().isInterrupted() || now - lastAccess >= ACCESS_INTERVAL) {
                checkAccess();
            }
            if (now - lastEligibility >= ELIGIBILITY_INTERVAL) {
                recheck();
            }
        }

        private void checkAccess() throws IOException {
            if (Thread.currentThread().isInterrupted() || readerWaiting.getAsBoolean()) {
                throw new ArchiveContents.UnsupportedRepositoryException("Interactive request cancelled archive staging");
            }
            lastAccess = System.nanoTime();
        }

        void recheck() throws IOException {
            if (!eligibility.getAsBoolean()) {
                throw new ArchiveContents.UnsupportedRepositoryException("Repository is no longer eligible for archival");
            }
            checkAccess();
            lastEligibility = System.nanoTime();
        }
    }

    private static Path begin(Path live, String operation) throws IOException {
        // JGit measures a new filesystem by creating temporary files. Probe the project before opening a bare repository
        // so neither the original tree nor a restored tree acquires a different directory modification time.
        FS.getFileStoreAttributes(live.getParent());
        var tx = Files.createDirectory(transaction(live), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        force(live.getParent());
        var decision = Files.createFile(tx.resolve(operation));
        if (RECEIVE_PENDING.equals(operation)) {
            force(decision);
        }
        force(tx);
        return tx;
    }

    private static void finish(Path tx, String operation) throws IOException {
        deleteTree(tx.resolve("retired"));
        Files.deleteIfExists(tx.resolve(RETIRED_FINGERPRINT));
        deleteTree(tx.resolve("trial"));
        Files.deleteIfExists(tx.resolve("staging.zip"));
        Files.deleteIfExists(tx.resolve("unverified"));
        force(tx);
        force(tx.getParent());
        Files.delete(tx.resolve(operation));
        force(tx);
        Files.delete(tx);
        force(tx.getParent());
    }

    private static void deleteTree(Path path) throws IOException {
        if (exists(path)) {
            PathUtils.delete(path);
        }
    }

    private static void move(Path from, Path to) throws IOException {
        publishAtomically(from, to);
        force(to.getParent());
        force(from.getParent());
    }

    static void force(Path path) throws IOException {
        try (var channel = FileChannel.open(path, READ)) {
            channel.force(true);
        }
    }

    private static boolean exists(Path path) throws IOException {
        try {
            Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
            return true;
        }
        catch (NoSuchFileException ignored) {
            return false;
        }
    }
}
