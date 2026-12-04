package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.jgit.api.errors.CanceledException;
import org.junit.jupiter.api.Test;

class WorkingCopyLocksTest {

    @Test
    void resetsWithReversedWorkingCopiesCompleteWithinTheDeadline() throws Exception {
        var locks = new WorkingCopyLocks();
        var editor = Path.of("editor");
        var staging = Path.of("staging");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                var forward = pool.submit(() -> resetBoth(locks, editor, staging, start));
                var reverse = pool.submit(() -> resetBoth(locks, staging, editor, start));
                start.countDown();
                assertThat(forward.get(5, TimeUnit.SECONDS)).isTrue();
                assertThat(reverse.get(5, TimeUnit.SECONDS)).isTrue();
            }
            finally {
                pool.shutdownNow();
            }
        }
    }

    private static boolean resetBoth(WorkingCopyLocks locks, Path editor, Path staging, CountDownLatch start) throws Exception {
        start.await();
        for (int i = 0; i < 50; i++) {
            try (var pair = locks.acquire(editor, staging); var publishing = locks.acquire(staging); var resetting = locks.acquire(editor)) {
                // Publication and reset re-enter the two locks while the pair is held.
            }
        }
        return true;
    }

    @Test
    void interruptedEditorOperationNeverStartsWriting() throws Exception {
        var path = Path.of("editor");
        try (var held = WorkingCopyLocks.lockEditor(path); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var cancelled = pool.submit(() -> {
                Thread.currentThread().interrupt();
                assertThatThrownBy(() -> WorkingCopyLocks.lockEditor(path)).isInstanceOf(IOException.class).hasCauseInstanceOf(CanceledException.class);
                return true;
            });
            assertThat(cancelled.get(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void interruptedWaiterCancelsBeforeTheWorkingCopyBecomesAvailable() throws Exception {
        WorkingCopyLocks locks = new WorkingCopyLocks();
        Path path = Path.of("working-copy");
        CountDownLatch waiting = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<Boolean> interruptedAfterCancellation = new AtomicReference<>();
        Thread waiter = new Thread(() -> {
            waiting.countDown();
            try {
                locks.withLock(path.resolve("..").resolve("working-copy"), () -> {
                    failure.set(new AssertionError("A cancelled waiter must not check out the repository"));
                    return null;
                });
            }
            catch (Throwable exception) {
                failure.set(exception);
                interruptedAfterCancellation.set(Thread.currentThread().isInterrupted());
            }
            finally {
                finished.countDown();
            }
        });
        try {
            locks.withLock(path, () -> {
                waiter.start();
                try {
                    assertThat(waiting.await(5, TimeUnit.SECONDS)).isTrue();
                    waiter.interrupt();
                    assertThat(finished.await(5, TimeUnit.SECONDS)).as("cancellation must not wait for the working-copy owner").isTrue();
                }
                catch (InterruptedException exception) {
                    throw new AssertionError(exception);
                }
                return null;
            });
            assertThat(failure.get()).isInstanceOf(CanceledException.class).hasMessageContaining("interrupted");
            assertThat(interruptedAfterCancellation.get()).isFalse();
        }
        finally {
            waiter.join(5_000);
        }
    }
}
