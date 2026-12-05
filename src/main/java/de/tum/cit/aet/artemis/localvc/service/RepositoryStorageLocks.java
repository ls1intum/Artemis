package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.StampedLock;

import org.jspecify.annotations.Nullable;

/** Tracks Git handles and directory transitions within this process. Handles can close on a different thread. */
final class RepositoryStorageLocks implements AutoCloseable {

    static final class BusyException extends IOException {

        BusyException(String reason) {
            super(reason);
        }
    }

    interface Lease extends AutoCloseable {

        @Override
        void close();

        default boolean isLiveDirectory(Path repo) {
            return Files.isDirectory(repo, LinkOption.NOFOLLOW_LINKS);
        }

        default void downgrade() throws IOException {
            // An unguarded or already shared pin needs no conversion.
        }
    }

    static final Lease UNGUARDED = () -> {
    };

    // A project key has one component and a repository key has two. Volume aliases share the same keys.
    // Entries exist only while leased. All changes to the map and its lock stamps use this manager's monitor.
    private final Map<Path, StampedLock> active = new HashMap<>();

    private boolean closed;

    Lease admit(Path repo) throws IOException {
        return require(tryAdmit(repo), repo);
    }

    @Nullable
    Lease tryAdmit(Path repo) throws IOException {
        return tryAcquire(repo, true);
    }

    @Nullable
    Lease tryTransition(Path repo) throws IOException {
        return tryAcquire(repo, false);
    }

    Lease transition(Path repo) throws IOException {
        return require(tryTransition(repo), repo);
    }

    synchronized Lease deleteProject(Path project) throws IOException {
        return require(tryPin(project.getFileName(), false, UNGUARDED), project);
    }

    private static Lease require(@Nullable Lease lease, Path path) throws BusyException {
        if (lease == null) {
            throw new BusyException("Repository storage is busy at " + path);
        }
        return lease;
    }

    private synchronized @Nullable Lease tryAcquire(Path repo, boolean shared) throws IOException {
        Path key = repo.subpath(repo.getNameCount() - 2, repo.getNameCount());
        Lease project = tryPin(key.getParent(), true, UNGUARDED);
        if (project == null) {
            return null;
        }
        Lease pin = tryPin(key, shared, project);
        if (pin == null) {
            project.close();
        }
        return pin;
    }

    private @Nullable Lease tryPin(Path key, boolean shared, Lease parent) throws IOException {
        if (closed) {
            throw new IOException("Repository storage is closed");
        }
        var lock = active.computeIfAbsent(key, ignored -> new StampedLock());
        long stamp = shared ? lock.tryReadLock() : lock.tryWriteLock();
        return stamp == 0 ? null : new Pin(key, lock, stamp, parent);
    }

    private final class Pin implements Lease {

        private final Path key;

        private final StampedLock lock;

        private long stamp;

        private final Lease parent;

        private Pin(Path key, StampedLock lock, long stamp, Lease parent) {
            this.key = key;
            this.lock = lock;
            this.stamp = stamp;
            this.parent = parent;
        }

        @Override
        public void downgrade() {
            synchronized (RepositoryStorageLocks.this) {
                if (StampedLock.isWriteLockStamp(stamp)) {
                    stamp = lock.tryConvertToReadLock(stamp);
                }
            }
        }

        @Override
        public void close() {
            synchronized (RepositoryStorageLocks.this) {
                if (stamp != 0) {
                    lock.unlock(stamp);
                    stamp = 0;
                    if (!lock.isReadLocked() && !lock.isWriteLocked()) {
                        active.remove(key);
                    }
                    parent.close();
                }
            }
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (!active.isEmpty()) {
            throw new BusyException("Repository storage still has open handles");
        }
        closed = true;
    }
}
