package de.tum.cit.aet.artemis.localvc.service;

import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;

/** Pins live paths across processes on the shared repository volume. One lock file covers the entire volume. */
final class RepositoryStorageLocks implements AutoCloseable {

    static final class BusyException extends IOException {

        BusyException(String reason) {
            super(reason);
        }
    }

    interface Lease extends AutoCloseable {

        @Override
        void close();

        default boolean needsRecovery(Path repo) throws IOException {
            return RepositoryArchive.needsRecovery(repo);
        }

        default boolean isLiveDirectory(Path repo) {
            return Files.isDirectory(repo, LinkOption.NOFOLLOW_LINKS);
        }

        default void downgrade() throws IOException {
            // An unguarded or already shared pin needs no conversion.
        }
    }

    static final Lease UNGUARDED = () -> {
    };

    // A JGit handle may close on another thread. Count its acquisition against the original caller until that close.
    private static final ConcurrentHashMap<Thread, Integer> HELD_REPOSITORY_LOCKS = new ConcurrentHashMap<>();

    private final Path lockFile;

    private final long maxWaitNanos;

    // Fixed striping bounds bookkeeping independently of the number of stored repositories.
    private final ConcurrentHashMap<Long, Slot> slots = new ConcurrentHashMap<>();

    private static final long SHARED_INTERVAL = TimeUnit.MILLISECONDS.toNanos(250);

    // The first 4096 bytes cover projects; the next 65536 cover physical repositories. A second bank carries exclusive writer intent.
    private static final long INTENT_OFFSET = 4096L + 65536;

    private final ScheduledExecutorService expiry = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("localvc-storage-lease-expiry").daemon().factory());

    private volatile boolean closing;

    private FileChannel channel;

    RepositoryStorageLocks(Path root) {
        this(root, Duration.ofSeconds(30));
    }

    RepositoryStorageLocks(Path root, Duration maxWait) {
        maxWaitNanos = maxWait.toNanos();
        lockFile = root.resolve(".artemis-repository-locks");
    }

    private synchronized FileChannel channel() throws IOException {
        if (channel == null) {
            Files.createDirectories(lockFile.getParent());
            channel = FileChannel.open(lockFile, CREATE, READ, WRITE, LinkOption.NOFOLLOW_LINKS);
        }
        return channel;
    }

    // Hash relative names so nodes may mount the volume at different absolute paths. Parent and child ranges are disjoint.
    private Slot projectSlot(Path project) {
        return slot(Math.floorMod(project.getFileName().toString().hashCode(), 4096));
    }

    private Slot repoSlot(Path repo) {
        int names = repo.getNameCount();
        return slot(4096L + Math.floorMod(repo.subpath(names - 2, names).toString().hashCode(), 65536));
    }

    private Slot slot(long offset) {
        return slots.computeIfAbsent(offset, Slot::new);
    }

    /** Sampled by cancellable staging. A crashed foreground process automatically drops its interest range. */
    boolean hasWaitingAccess(Path repo) {
        try {
            return projectSlot(repo.getParent()).hasWaiter() || repoSlot(repo).hasWaiter();
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Lease admit(Path repo) throws IOException {
        return acquire(repo, true, true);
    }

    @Nullable
    Lease tryAdmit(Path repo) throws IOException {
        return acquire(repo, true, false);
    }

    @Nullable
    Lease tryTransition(Path repo) throws IOException {
        return acquire(repo, false, false);
    }

    Lease transition(Path repo) throws IOException {
        return acquire(repo, false, true);
    }

    Lease deleteProject(Path project) throws IOException {
        return requireAcquired(projectSlot(project).acquire(false, !HELD_REPOSITORY_LOCKS.containsKey(Thread.currentThread()), System.nanoTime() + maxWaitNanos), true);
    }

    private static Lease requireAcquired(Lease lease, boolean required) throws IOException {
        if (lease == null && required) {
            throw new BusyException("Cannot wait for another repository storage lock while the current thread holds a lease");
        }
        return lease;
    }

    private Lease acquire(Path repo, boolean shared, boolean required) throws IOException {
        // Nested Git operations may borrow shared pins or acquire a free range. They may never join a wait cycle.
        boolean wait = required && !HELD_REPOSITORY_LOCKS.containsKey(Thread.currentThread());
        long deadline = System.nanoTime() + maxWaitNanos;
        Slot project = projectSlot(repo.getParent());
        Lease parent = project.acquire(true, wait, deadline);
        if (parent == null) {
            return requireAcquired(null, required);
        }
        try {
            Slot slot = repoSlot(repo);
            Lease child = slot.acquire(shared, wait, deadline);
            if (child != null) {
                return new Lease() {

                    @Override
                    public void close() {
                        try {
                            child.close();
                        }
                        finally {
                            parent.close();
                        }
                    }

                    @Override
                    public boolean needsRecovery(Path path) throws IOException {
                        if (!shared || !repo.equals(path)) {
                            return Lease.super.needsRecovery(path);
                        }
                        var cached = slot.verifiedRepository.get();
                        if (cached != null && cached.matches(path, project.data)) {
                            return false;
                        }
                        if (Lease.super.needsRecovery(path)) {
                            return true;
                        }
                        slot.verifiedRepository.set(new PinnedPath(path, project.data));
                        return false;
                    }

                    @Override
                    public boolean isLiveDirectory(Path path) {
                        if (!shared || !repo.equals(path)) {
                            return Lease.super.isLiveDirectory(path);
                        }
                        // The directory cannot be retired while a shared pin is held. Cache positive results only:
                        // repository creation can publish a previously absent target during a shared lease.
                        var cached = slot.liveDirectory.get();
                        if (cached != null && cached.matches(path, project.data)) {
                            return true;
                        }
                        if (!Lease.super.isLiveDirectory(path)) {
                            return false;
                        }
                        slot.liveDirectory.set(new PinnedPath(path, project.data));
                        return true;
                    }

                    @Override
                    public void downgrade() throws IOException {
                        child.downgrade();
                    }
                };
            }
        }
        catch (IOException | RuntimeException e) {
            parent.close();
            throw e;
        }
        parent.close();
        return requireAcquired(null, required);
    }

    // The repository pin protects the path; a project deletion can also invalidate it when the project pin expires.
    private record PinnedPath(Path repo, FileLock projectLock) {

        boolean matches(Path path, FileLock currentProjectLock) {
            return projectLock == currentProjectLock && repo.equals(path);
        }
    }

    private final class Slot {

        private final long offset;

        private int users;

        // A scoped synchronous Git call may take a nested read pin. It must be able to finish while a writer is draining this stripe.
        private final Map<Thread, Integer> readers = new HashMap<>();

        private int waitingWriters;

        private int sleepers;

        private boolean claimingWriter;

        private FileLock data;

        private final AtomicReference<PinnedPath> verifiedRepository = new AtomicReference<>();

        private final AtomicReference<PinnedPath> liveDirectory = new AtomicReference<>();

        private Thread exclusiveOwner;

        private FileLock heldWriterIntent;

        private long validUntil;

        private boolean expiryScheduled;

        private int foregroundWaiters;

        private FileLock interest;

        Slot(long offset) {
            this.offset = offset;
        }

        synchronized Lease acquire(boolean shared, boolean blocking, long deadline) throws IOException {
            var reader = Thread.currentThread();
            if (exclusiveOwner == reader || (!shared && readers.containsKey(reader))) {
                if (!blocking) {
                    return null;
                }
                throw new BusyException("Cannot wait for a repository storage lock held by the current thread");
            }
            if (shared) {
                var immediate = tryShared(reader);
                if (immediate != null || !blocking) {
                    return immediate;
                }
            }
            else if (!blocking) {
                return users == 0 ? acquireExclusive(false, deadline) : null;
            }
            signalWaiter(deadline);
            Lease granted = null;
            try (Closeable waiter = this::finishWaiter) {
                if (shared) {
                    do {
                        awaitChange(deadline);
                        granted = tryShared(reader);
                    }
                    while (granted == null);
                }
                else {
                    granted = acquireExclusive(true, deadline);
                }
                return granted;
            }
            catch (IOException | RuntimeException | Error failure) {
                // A last-waiter release can fail after admission. Roll back the grant before the caller loses its handle.
                try (var rollback = granted) {
                    throw failure;
                }
            }
        }

        private @Nullable Lease tryShared(Thread reader) throws IOException {
            checkAdmission();
            if (!readers.containsKey(reader) && (waitingWriters > 0 || claimingWriter || !admitShared())) {
                return null;
            }
            readers.merge(reader, 1, Integer::sum);
            users++;
            return new Pin(reader);
        }

        private void finishWaiter() throws IOException {
            if (--foregroundWaiters == 0) {
                releaseInterest();
            }
        }

        private void releaseInterest() throws IOException {
            if (interest != null) {
                if (interest.isValid()) {
                    interest.release();
                }
                interest = null;
            }
        }

        private void signalWaiter(long deadline) throws IOException {
            // The archiver probes this separate bank only at staging checkpoints. Ordinary admitted reads never touch it.
            if (interest != null && !interest.isValid()) {
                interest = null;
            }
            while (interest == null) {
                checkAdmission();
                interest = channel().tryLock(2 * INTENT_OFFSET + offset, 1, true);
                if (interest == null) {
                    awaitChange(deadline);
                }
            }
            foregroundWaiters++;
        }

        synchronized boolean hasWaiter() throws IOException {
            if (foregroundWaiters > 0) {
                return true;
            }
            releaseInterest(); // Retry a failed last-waiter release before probing our own range.
            try (var probe = channel().tryLock(2 * INTENT_OFFSET + offset, 1, false)) {
                return probe == null;
            }
        }

        private boolean admitShared() throws IOException {
            if (data != null && !data.isShared()) {
                return false;
            }
            if (data != null && System.nanoTime() - validUntil < 0) {
                return true;
            }
            // A writer on another node keeps this gate closed while it drains active readers. Continuously arriving readers
            // can bypass this check only until the current interval ends, independent of how often the key is touched.
            try (var gate = channel().tryLock(INTENT_OFFSET + offset, 1, true)) {
                if (gate == null) {
                    releaseIfIdle();
                    return false;
                }
                if (data == null) {
                    data = channel().tryLock(offset, 1, true);
                    if (data == null) {
                        return false;
                    }
                    if (!data.isShared()) {
                        releaseIfIdle();
                        throw new IOException("Repository storage requires shared POSIX file locks");
                    }
                }
                validUntil = System.nanoTime() + SHARED_INTERVAL;
                scheduleExpiry(SHARED_INTERVAL);
                return true;
            }
        }

        private Lease acquireExclusive(boolean blocking, long deadline) throws IOException {
            waitingWriters++;
            try {
                while (claimingWriter || exclusiveOwner != null) {
                    checkAdmission();
                    if (!blocking) {
                        return null;
                    }
                    awaitChange(deadline);
                }
                claimingWriter = true;
                try {
                    return claimWriter(blocking, deadline);
                }
                finally {
                    claimingWriter = false;
                    wakeWaiters();
                }
            }
            finally {
                waitingWriters--;
            }
        }

        private Lease claimWriter(boolean blocking, long deadline) throws IOException {
            FileLock intent = null;
            try {
                do {
                    checkAdmission();
                    if (intent == null) {
                        intent = channel().tryLock(INTENT_OFFSET + offset, 1, false);
                    }
                    if (intent != null && users == 0) {
                        releaseIfIdle();
                        data = channel().tryLock(offset, 1, false);
                        if (data != null) {
                            users = 1;
                            exclusiveOwner = Thread.currentThread();
                            heldWriterIntent = intent;
                            intent = null;
                            return new Pin(null);
                        }
                    }
                    if (blocking) {
                        awaitChange(deadline);
                    }
                }
                while (blocking);
                return null;
            }
            finally {
                if (intent != null) {
                    intent.release();
                }
            }
        }

        private void checkAdmission() throws IOException {
            if (closing) {
                throw new IOException("Repository storage is closing");
            }
            // A closed writer may still own physical ranges after an unlock failed. Retry before taking either range.
            if (heldWriterIntent != null && users == 0) {
                releaseIfIdle();
            }
        }

        private void awaitChange(long deadline) throws IOException {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new BusyException("Timed out waiting for repository storage lock range " + offset);
            }
            awaitChangeFor(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(10)));
        }

        private synchronized void wakeWaiters() {
            notifyAll();
        }

        private void awaitChangeFor(long nanos) throws IOException {
            sleepers++;
            try {
                // Polling the short intent/data ranges avoids FileChannel.lock closing the volume channel on interrupt.
                TimeUnit.NANOSECONDS.timedWait(this, nanos);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for repository storage", e);
            }
            finally {
                sleepers--;
            }
        }

        private void scheduleExpiry(long delay) {
            if (!expiryScheduled && !closing) {
                expiryScheduled = true;
                expiry.schedule(this::expire, delay, TimeUnit.NANOSECONDS);
            }
        }

        private synchronized void expire() {
            expiryScheduled = false;
            if (data == null || !data.isShared()) {
                return;
            }
            long left = validUntil - System.nanoTime();
            if (left > 0 && !closing) {
                scheduleExpiry(left);
            }
            else {
                releaseIfIdle();
            }
        }

        private final class Pin implements Lease {

            private final @Nullable Thread countedOwner;

            private Thread reader;

            private boolean released;

            Pin(@Nullable Thread reader) {
                this.reader = reader;
                // The project range of a repository lease is acquired first. Count only the completed repository
                // pin (or a standalone project deletion) so the outer acquisition can still wait for its child.
                countedOwner = reader == null || offset >= 4096 ? Thread.currentThread() : null;
                if (countedOwner != null) {
                    HELD_REPOSITORY_LOCKS.merge(countedOwner, 1, Integer::sum);
                }
            }

            @Override
            public void downgrade() throws IOException {
                synchronized (Slot.this) {
                    if (released || reader != null) {
                        return;
                    }
                    // Keeping the exclusive writer intent prevents another node entering while the data lock changes mode.
                    // This pins the accepted generation for post-receive hooks while admitting their own reads and builds.
                    data.release();
                    data = channel().tryLock(offset, 1, true);
                    if (data == null || !data.isShared()) {
                        throw new IOException("Could not pin committed repository generation");
                    }
                    heldWriterIntent.release();
                    heldWriterIntent = null;
                    exclusiveOwner = null;
                    reader = Thread.currentThread();
                    readers.put(reader, 1);
                    validUntil = System.nanoTime() + SHARED_INTERVAL;
                    scheduleExpiry(SHARED_INTERVAL);
                    wakeWaiters();
                }
            }

            @Override
            public void close() {
                synchronized (Slot.this) {
                    if (released) {
                        return;
                    }
                    released = true;
                    if (countedOwner != null) {
                        HELD_REPOSITORY_LOCKS.computeIfPresent(countedOwner, (_, count) -> count == 1 ? null : count - 1);
                    }
                    if (reader != null) {
                        readers.compute(reader, (key, count) -> count == 1 ? null : count - 1);
                    }
                    users--;
                    if (reader == null) {
                        exclusiveOwner = null;
                    }
                    if (sleepers > 0) {
                        wakeWaiters();
                    }
                    if (reader == null || closing || waitingWriters > 0 || System.nanoTime() - validUntil >= 0) {
                        releaseIfIdle();
                    }
                }
            }
        }

        private void releaseIfIdle() {
            if (users != 0) {
                return;
            }
            try {
                if (data != null) {
                    data.release();
                    data = null;
                    verifiedRepository.set(null);
                    liveDirectory.set(null);
                }
                if (heldWriterIntent != null) {
                    heldWriterIntent.release();
                    heldWriterIntent = null;
                }
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        synchronized void drain(long deadline) throws IOException {
            if (exclusiveOwner == Thread.currentThread() || readers.containsKey(Thread.currentThread())) {
                throw new IOException("Cannot close repository storage while the current thread holds a lease");
            }
            wakeWaiters();
            while (users > 0 || claimingWriter || foregroundWaiters > 0) {
                awaitChange(deadline);
            }
            releaseInterest();
            releaseIfIdle();
        }
    }

    @Override
    public void close() throws IOException {
        closing = true;
        long deadline = System.nanoTime() + maxWaitNanos;
        try {
            for (var slot : slots.values()) {
                slot.drain(deadline);
            }
        }
        catch (IOException e) {
            // Keep the channel and its locks valid for active handles. The owner can retry shutdown after they close.
            closing = false;
            throw e;
        }
        expiry.shutdown();
        synchronized (this) {
            if (channel != null) {
                channel.close();
            }
        }
    }
}
