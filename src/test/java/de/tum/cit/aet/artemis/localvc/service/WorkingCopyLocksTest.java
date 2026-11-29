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
    void cancelledTwoCheckoutAcquisitionReleasesTheFirstStripe() throws Exception {
        var locks = new WorkingCopyLocks();
        var left = Path.of("editor-a");
        var right = Path.of("editor-b");
        int leftStripe = Math.floorMod(left.toAbsolutePath().hashCode(), 128);
        int rightStripe = Math.floorMod(right.toAbsolutePath().hashCode(), 128);
        assertThat(leftStripe).isNotEqualTo(rightStripe);
        boolean leftFirst = leftStripe < rightStripe;
        var first = leftFirst ? left : right;
        var second = leftFirst ? right : left;
        var failure = new AtomicReference<Throwable>();
        try (var held = locks.acquire(second)) {
            var waiter = Thread.startVirtualThread(() -> {
                try (var both = locks.acquire(first, second)) {
                    failure.set(new AssertionError("The second checkout is still held"));
                }
                catch (CanceledException e) {
                    failure.set(e);
                }
            });
            try {
                org.awaitility.Awaitility.await().atMost(5, TimeUnit.SECONDS).until(() -> waiter.getState() == Thread.State.WAITING);
            }
            finally {
                waiter.interrupt();
                waiter.join(5000);
            }
            assertThat(failure.get()).isInstanceOf(CanceledException.class);
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var probe = pool.submit(() -> {
                    try (var next = locks.acquire(first, first)) {
                        return next != null;
                    }
                });
                try {
                    assertThat(probe.get(5, TimeUnit.SECONDS)).isTrue();
                }
                finally {
                    probe.cancel(true);
                }
            }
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
