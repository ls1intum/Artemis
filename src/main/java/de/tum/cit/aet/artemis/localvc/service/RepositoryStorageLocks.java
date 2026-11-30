package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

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

    private final long maxWaitNanos;

    // The two sets of stripes keep project deletion independent of repository transitions and bound idle bookkeeping.
    private static final int PROJECT_STRIPES = 4096;

    private final ConcurrentHashMap<Integer, Slot> slots = new ConcurrentHashMap<>();

    private volatile boolean closing;

    RepositoryStorageLocks() {
        this(Duration.ofSeconds(30));
    }

    RepositoryStorageLocks(Duration maxWait) {
        maxWaitNanos = maxWait.toNanos();
    }

    private Slot projectSlot(Path project) {
        int stripe = Math.floorMod(project.getFileName().hashCode(), PROJECT_STRIPES);
        return slots.computeIfAbsent(stripe, key -> new Slot(false));
    }

    private Slot repoSlot(Path repo) {
        int stripe = PROJECT_STRIPES + Math.floorMod(repo.subpath(repo.getNameCount() - 2, repo.getNameCount()).hashCode(), 65536);
        return slots.computeIfAbsent(stripe, key -> new Slot(true));
    }

    boolean hasWaitingAccess(Path repo) {
        return projectSlot(repo.getParent()).waiters > 0 || repoSlot(repo).waiters > 0;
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

    private final class Slot {

        private final boolean repository;

        private final Map<Thread, Integer> readers = new HashMap<>();

        private Thread writer;

        private int waitingWriters;

        private volatile int waiters;

        Slot(boolean repository) {
            this.repository = repository;
        }

        synchronized Lease acquire(boolean shared, boolean blocking, long deadline) throws IOException {
            var caller = Thread.currentThread();
            if (writer == caller || (!shared && readers.containsKey(caller))) {
                return requireAcquired(null, blocking);
            }
            if (!shared) {
                waitingWriters++;
            }
            try {
                while (true) {
                    if (closing) {
                        throw new IOException("Repository storage is closing");
                    }
                    if (writer == null && (shared ? waitingWriters == 0 || readers.containsKey(caller) : readers.isEmpty())) {
                        if (shared) {
                            readers.merge(caller, 1, Integer::sum);
                        }
                        else {
                            writer = caller;
                        }
                        return new Pin(caller, shared);
                    }
                    if (!blocking) {
                        return null;
                    }
                    awaitChange(deadline);
                }
            }
            finally {
                if (!shared && --waitingWriters == 0 && waiters > 0) {
                    notifyAll();
                }
            }
        }

        private void awaitChange(long deadline) throws IOException {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new BusyException("Timed out waiting for repository storage");
            }
            waiters++;
            try {
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for repository storage", e);
            }
            finally {
                waiters--;
            }
        }

        private final class Pin implements Lease {

            private final Thread owner;

            private final boolean counted;

            private boolean shared;

            private boolean released;

            Pin(Thread owner, boolean shared) {
                this.owner = owner;
                this.shared = shared;
                counted = repository || !shared;
                if (counted) {
                    HELD_REPOSITORY_LOCKS.merge(owner, 1, Integer::sum);
                }
            }

            @Override
            public void downgrade() {
                synchronized (Slot.this) {
                    if (!released && !shared) {
                        shared = true;
                        writer = null;
                        readers.put(owner, 1);
                        Slot.this.notifyAll();
                    }
                }
            }

            @Override
            public void close() {
                synchronized (Slot.this) {
                    if (released) {
                        return;
                    }
                    released = true;
                    if (counted) {
                        HELD_REPOSITORY_LOCKS.computeIfPresent(owner, (_, count) -> count == 1 ? null : count - 1);
                    }
                    if (shared) {
                        readers.compute(owner, (_, count) -> count == 1 ? null : count - 1);
                    }
                    else {
                        writer = null;
                    }
                    if (waiters > 0) {
                        Slot.this.notifyAll();
                    }
                }
            }
        }

        synchronized void drain(long deadline) throws IOException {
            if (writer == Thread.currentThread() || readers.containsKey(Thread.currentThread())) {
                throw new IOException("Cannot close repository storage while the current thread holds a lease");
            }
            notifyAll();
            while (writer != null || !readers.isEmpty()) {
                awaitChange(deadline);
            }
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
            closing = false;
            throw e;
        }
    }
}
