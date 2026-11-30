package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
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

    // Keys are relative to the volume so two registered aliases use the same stripes.
    private final StampedLock[] projects = stripes(256);

    private final StampedLock[] repositories = stripes(4096);

    private volatile boolean closed;

    private static StampedLock[] stripes(int size) {
        var locks = new StampedLock[size];
        Arrays.setAll(locks, ignored -> new StampedLock());
        return locks;
    }

    private StampedLock projectLock(Path project) {
        return projects[Math.floorMod(project.getFileName().hashCode(), projects.length)];
    }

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

    Lease deleteProject(Path project) throws IOException {
        var lock = projectLock(project);
        long stamp = tryProjectLock(lock, false);
        return require(stamp == 0 ? null : new Pin(lock, stamp, UNGUARDED), project);
    }

    private static Lease require(@Nullable Lease lease, Path path) throws BusyException {
        if (lease == null) {
            throw new BusyException("Repository storage is busy at " + path);
        }
        return lease;
    }

    private @Nullable Lease tryAcquire(Path repo, boolean shared) throws IOException {
        var project = projectLock(repo.getParent());
        long projectStamp = tryProjectLock(project, true);
        if (projectStamp == 0) {
            return null;
        }
        var key = repo.subpath(repo.getNameCount() - 2, repo.getNameCount());
        var lock = repositories[Math.floorMod(key.hashCode(), repositories.length)];
        long stamp = shared ? lock.tryReadLock() : lock.tryWriteLock();
        if (stamp == 0) {
            project.unlockRead(projectStamp);
            return null;
        }
        return new Pin(lock, stamp, () -> project.unlockRead(projectStamp));
    }

    private long tryProjectLock(StampedLock lock, boolean shared) throws IOException {
        long stamp = shared ? lock.tryReadLock() : lock.tryWriteLock();
        // Checking after acquisition ensures shutdown either sees the stamp or prevents this admission.
        if (closed) {
            if (stamp != 0) {
                lock.unlock(stamp);
            }
            throw new IOException("Repository storage is closed");
        }
        return stamp;
    }

    private static final class Pin implements Lease {

        private final StampedLock lock;

        private long stamp;

        private final Lease project;

        private Pin(StampedLock lock, long stamp, Lease project) {
            this.lock = lock;
            this.stamp = stamp;
            this.project = project;
        }

        @Override
        public synchronized void downgrade() {
            if (StampedLock.isWriteLockStamp(stamp)) {
                stamp = lock.tryConvertToReadLock(stamp);
            }
        }

        @Override
        public synchronized void close() {
            if (stamp != 0) {
                lock.unlock(stamp);
                stamp = 0;
                project.close();
            }
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        for (var project : projects) {
            long stamp = project.tryWriteLock();
            if (stamp == 0) {
                closed = false;
                throw new BusyException("Repository storage still has open handles");
            }
            project.unlockWrite(stamp);
        }
    }
}
