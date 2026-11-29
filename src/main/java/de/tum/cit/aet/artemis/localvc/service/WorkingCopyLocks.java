package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.locks.ReentrantLock;

import org.eclipse.jgit.api.errors.CanceledException;
import org.eclipse.jgit.api.errors.GitAPIException;

/**
 * Serializes index changes, commits, checkout, pull and clone operations for each normalized working-copy path on this node.
 * Fixed lock striping bounds memory use; unrelated paths sharing a stripe only wait for each other.
 */
public final class WorkingCopyLocks {

    private static final WorkingCopyLocks SHARED = new WorkingCopyLocks();

    private final ReentrantLock[] locks = new ReentrantLock[128];

    /**
     * The locks that all operations on the working copies of this node use, so that an operation that is not part of the checkout code can exclude the others as well.
     *
     * @return the shared locks
     */
    static WorkingCopyLocks shared() {
        return SHARED;
    }

    WorkingCopyLocks() {
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new ReentrantLock();
        }
    }

    /**
     * Runs a checkout operation while owning its working-copy lock, releasing it on success and failure.
     *
     * @param path      the working-copy path
     * @param operation the checkout operation; it must not acquire another working-copy lock
     * @return the result of the checkout
     * @throws GitAPIException if checkout fails
     */
    <T> T withLock(Path path, CheckoutOperation<T> operation) throws GitAPIException {
        try (var ignored = acquire(path)) {
            return operation.run();
        }
    }

    @FunctionalInterface
    public interface Lease extends AutoCloseable {

        @Override
        void close();
    }

    /**
     * Pin the editor checkout from path validation through the filesystem change. Acquire before admitting the bare repository.
     *
     * @param checkout path of the node-local editor checkout
     * @return the lease to release when the operation finishes
     * @throws IOException if interrupted while waiting for the checkout
     */
    public static Lease lockEditor(Path checkout) throws IOException {
        if (checkout == null) {
            throw new IllegalStateException("The repository has no local path");
        }
        try {
            return SHARED.acquire(checkout);
        }
        catch (CanceledException e) {
            throw new IOException("Interrupted while waiting for the editor checkout", e);
        }
    }

    /** Acquires the same interruptible lock for operations that also perform checked I/O. */
    Lease acquire(Path path) throws CanceledException {
        return acquire(stripe(path));
    }

    /** Acquire both stripes in a fixed order. Calls on the temporary checkout can then reenter its lock while the editor remains locked. */
    Lease acquire(Path editor, Path checkout) throws CanceledException {
        int editorStripe = stripe(editor);
        int checkoutStripe = stripe(checkout);
        var first = acquire(Math.min(editorStripe, checkoutStripe));
        if (editorStripe == checkoutStripe) {
            return first;
        }
        try {
            var second = acquire(Math.max(editorStripe, checkoutStripe));
            return () -> {
                second.close();
                first.close();
            };
        }
        catch (CanceledException e) {
            first.close();
            throw e;
        }
    }

    private int stripe(Path path) {
        return Math.floorMod(path.toAbsolutePath().normalize().hashCode(), locks.length);
    }

    private Lease acquire(int stripe) throws CanceledException {
        ReentrantLock lock = locks[stripe];
        try {
            lock.lockInterruptibly();
        }
        catch (InterruptedException exception) { // NOSONAR java:S2142 - reviewed, the interrupt is consumed on purpose, see the comment below
            // Do not leave a ForkJoin worker interrupted: its next JGit checkout could otherwise fail in interruptible NIO and delete the working copy.
            throw new CanceledException("Waiting for a working copy got interrupted.");
        }
        return lock::unlock;
    }

    @FunctionalInterface
    interface CheckoutOperation<T> {

        T run() throws GitAPIException;
    }
}
