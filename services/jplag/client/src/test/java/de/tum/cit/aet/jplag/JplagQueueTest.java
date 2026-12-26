package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.OptionalInt;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.redisson.Redisson;
import org.redisson.api.RList;
import org.redisson.api.RedissonClient;
import org.redisson.api.stream.StreamAddArgs;
import org.redisson.api.stream.StreamCreateGroupArgs;
import org.redisson.api.stream.StreamMessageId;
import org.redisson.api.stream.StreamReadGroupArgs;
import org.redisson.client.RedisConnectionException;
import org.redisson.client.codec.ByteArrayCodec;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

@Timeout(60)
class JplagQueueTest {

    private static final JobOptions OPTIONS = new JobOptions("text", 37.5, null, false);

    private static final String SOURCE = "student-A/Submission 2026-11-29T09-21-45+0100 Ä.txt";

    private static final Duration LIVENESS = Duration.ofMillis(600);

    private static GenericContainer<?> valkey;

    private static RedissonClient redis;

    @TempDir
    Path temp;

    private final ExecutorService tasks = Executors.newVirtualThreadPerTaskExecutor();

    private final ArrayList<JplagQueue> workers = new ArrayList<>();

    private JplagQueue core;

    @BeforeAll
    static void startStore() {
        valkey = new GenericContainer<>("valkey/valkey:" + System.getProperty("valkey.version", "9")).withExposedPorts(6379)
                .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1));
        valkey.start();
        var config = new Config();
        config.useSingleServer().setAddress("redis://" + valkey.getHost() + ":" + valkey.getMappedPort(6379));
        redis = Redisson.create(config);
    }

    @AfterAll
    static void stopStore() {
        redis.shutdown();
        valkey.stop();
    }

    @BeforeEach
    void start() {
        redis.getKeys().flushall();
        core = new JplagQueue(redis, Duration.ofSeconds(30), temp, LIVENESS);
    }

    @AfterEach
    void stop() throws Exception {
        core.close();
        workers.forEach(JplagQueue::close);
        tasks.shutdownNow();
        assertTrue(tasks.awaitTermination(10, TimeUnit.SECONDS));
    }

    @Test
    void correlatesConcurrentJobsAndPreservesTheirOptionsAndSourceFiles() throws Exception {
        var barrier = new CyclicBarrier(2);
        JplagQueue.Handler handler = (options, sources, result, remaining) -> {
            var input = Files.readAllBytes(sources.resolve(SOURCE));
            var index = input[0];
            assertFalse(Files.exists(sources.resolve(".git")));
            assertEquals(new JobOptions("text", 37.5, index == 0 ? "base" : null, index == 1), options);
            barrier.await(10, TimeUnit.SECONDS);
            Files.write(result, input);
        };
        var firstWorker = work(handler);
        var secondWorker = work(handler);
        var futures = new ArrayList<Future<?>>();
        for (int index = 0; index < 2; index++) {
            // Random bytes do not compress, so each direction needs several chunks.
            var data = new byte[1_300_000];
            new Random(index).nextBytes(data);
            data[0] = (byte) index;
            Path sources = sources("job-" + index, data);
            Files.createDirectories(sources.resolve(".git"));
            Files.writeString(sources.resolve(".git/config"), "metadata");
            var output = temp.resolve("result-" + index);
            var options = new JobOptions("text", 37.5, index == 0 ? "base" : null, index == 1);
            futures.add(tasks.submit(() -> {
                core.submit(options, sources, output);
                assertArrayEquals(data, Files.readAllBytes(output));
                return null;
            }));
        }
        for (var future : futures) {
            future.get(20, TimeUnit.SECONDS);
        }
        assertFalse(firstWorker.isDone());
        assertFalse(secondWorker.isDone());
        assertOnlyWorkerRegistrationRemains();
    }

    @Test
    void boundsConcurrentUploadsAcrossCoresAndReusesExpiredReservations() throws Exception {
        work((options, files, result, remaining) -> Files.copy(files.resolve(SOURCE), result));
        var slots = redis.getScoredSortedSet("artemis:jplag:v1:in-flight", StringCodec.INSTANCE);
        long now = System.currentTimeMillis();
        slots.add(now + 30_000, "another-core");
        slots.add(now + 30_000, "busy-worker");
        var sources = sources("limited", new byte[] { 42 });
        var result = temp.resolve("limited-result");
        assertThrows(QueueFullException.class, core::requireCapacity);
        assertThrows(QueueFullException.class, () -> core.submit(OPTIONS, sources, result));
        assertEquals(2, slots.size());
        assertFalse(Files.exists(result));
        assertOnlyWorkerRegistrationRemains();

        slots.add(now - 1, "another-core");
        core.requireCapacity();
        assertEquals(2, slots.size(), "the check reserves and removes nothing");
        core.submit(OPTIONS, sources, result);
        assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(result));
        assertEquals(java.util.List.of("busy-worker"), new ArrayList<>(slots.readAll()));
    }

    @Test
    void rejectsAJobImmediatelyWhileNoWorkerIsConnected() throws Exception {
        var sources = sources("unattended", new byte[] { 0 });
        assertThrows(WorkerUnavailableException.class, core::requireCapacity);
        assertThrows(WorkerUnavailableException.class, () -> core.submit(OPTIONS, sources, temp.resolve("output")));
        assertEquals(0, redis.getKeys().count());

        // A worker that stopped without deregistering counts as gone after the liveness period.
        var worker = work((options, files, result, remaining) -> Files.copy(files.resolve(SOURCE), result));
        core.submit(OPTIONS, sources, temp.resolve("output"));
        redis.getScoredSortedSet("artemis:jplag:v1:workers", StringCodec.INSTANCE).add(System.currentTimeMillis(), "worker-gone");
        worker.cancel(true);
        Thread.sleep(LIVENESS.toMillis() + 200);
        assertThrows(WorkerUnavailableException.class, () -> core.submit(OPTIONS, sources, temp.resolve("output")));
    }

    @Test
    void countsOnlyTheWorkersThatAreAlive() throws Exception {
        assertEquals(OptionalInt.of(0), core.liveWorkers());
        var first = work((options, files, result, remaining) -> Files.copy(files.resolve(SOURCE), result));
        work((options, files, result, remaining) -> Files.copy(files.resolve(SOURCE), result));
        assertEquals(OptionalInt.of(2), core.liveWorkers());

        // a worker that is gone stops counting, the other one keeps its heartbeat
        first.cancel(true);
        Thread.sleep(LIVENESS.toMillis() + 200);
        assertEquals(OptionalInt.of(1), core.liveWorkers());
    }

    @Test
    void anotherWorkerTakesOverTheJobOfAStoppedWorker() throws Exception {
        var received = new CountDownLatch(1);
        var stopped = work((options, sources, result, remaining) -> {
            received.countDown();
            new CountDownLatch(1).await();
        });
        var sources = sources("pending", new byte[] { 42 });
        var output = temp.resolve("completed");
        var submission = tasks.submit(() -> {
            core.submit(OPTIONS, sources, output);
            return null;
        });
        assertTrue(received.await(10, TimeUnit.SECONDS));
        stopped.cancel(true);
        work((options, files, result, remaining) -> Files.copy(files.resolve(SOURCE), result));
        submission.get(20, TimeUnit.SECONDS);
        assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(output));
    }

    @Test
    void aReplacedWorkerCannotPublishARejectionOrSettleTheNewOwnersJob() throws Exception {
        var stream = redis.getStream("artemis:jplag:v1:jobs", StringCodec.INSTANCE);
        var received = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var first = work((options, files, result, remaining) -> {
            received.countDown();
            release.await();
            var pending = stream.listPending(JplagQueue.GROUP, StreamMessageId.MIN, StreamMessageId.MAX, 1).getFirst();
            stream.claim(JplagQueue.GROUP, "replacement", 0, TimeUnit.MILLISECONDS, pending.getId());
            throw new AnalysisRejectedException("stale worker");
        });
        var sources = sources("takeover", new byte[] { 42 });
        var output = temp.resolve("recovered");
        var submission = tasks.submit(() -> {
            core.submit(OPTIONS, sources, output);
            return null;
        });
        // The first worker must finish its current call without picking up another job.
        assertTrue(received.await(10, TimeUnit.SECONDS));
        workers.getFirst().close();
        release.countDown();
        first.get(10, TimeUnit.SECONDS);
        assertEquals(1, stream.size());
        assertFalse(submission.isDone());
        work((options, files, result, remaining) -> Files.copy(files.resolve(SOURCE), result));
        submission.get(20, TimeUnit.SECONDS);
        assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(output));
        assertOnlyWorkerRegistrationRemains();
    }

    @Test
    void heartbeatStopsTheOldAnalysisInsteadOfTakingBackTheClaim() throws Exception {
        var stream = redis.getStream("artemis:jplag:v1:jobs", StringCodec.INSTANCE);
        var received = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        work((options, files, result, remaining) -> {
            received.countDown();
            try {
                new CountDownLatch(1).await();
            }
            finally {
                stopped.countDown();
            }
        });
        var sources = sources("claimed", new byte[] { 42 });
        var submission = tasks.submit(() -> {
            core.submit(OPTIONS, sources, temp.resolve("result"));
            return null;
        });
        assertTrue(received.await(10, TimeUnit.SECONDS));
        workers.getFirst().close();
        var entry = stream.listPending(JplagQueue.GROUP, StreamMessageId.MIN, StreamMessageId.MAX, 1).getFirst();
        stream.claim(JplagQueue.GROUP, "replacement", 0, TimeUnit.MILLISECONDS, entry.getId());
        assertTrue(stopped.await(5, TimeUnit.SECONDS));
        assertEquals("replacement", stream.listPending(JplagQueue.GROUP, entry.getId(), entry.getId(), 1).getFirst().getConsumerName());
        submission.cancel(true);
    }

    @Test
    void findsAnAbandonedJobBehindTheJobsOfActiveWorkers() throws Exception {
        var stream = redis.getStream("artemis:jplag:v1:jobs", StringCodec.INSTANCE);
        stream.createGroup(StreamCreateGroupArgs.name(JplagQueue.GROUP).id(StreamMessageId.ALL).makeStream());
        var ids = new ArrayList<StreamMessageId>();
        for (int index = 0; index < 12; index++) {
            ids.add(stream.add(StreamAddArgs.entry("job", "entry-" + index)));
        }
        assertEquals(12, stream.readGroup(JplagQueue.GROUP, "silent", StreamReadGroupArgs.neverDelivered().count(12)).size());
        Thread.sleep(LIVENESS.toMillis() + 200);
        // Eleven jobs belong to workers that renew their claim. One call of the reclaim scan examines at most ten pending entries.
        stream.claim(JplagQueue.GROUP, "active", 0, TimeUnit.MILLISECONDS, ids.subList(0, 11).toArray(StreamMessageId[]::new));
        assertEquals(java.util.Set.of(ids.get(11)), core.claimAbandoned().keySet());
    }

    @Test
    void releasesAdmissionAndPayloadEvenWhenTheStreamCannotBeAcknowledged() throws Exception {
        var started = new CountDownLatch(1);
        work((options, sources, result, remaining) -> {
            started.countDown();
            new CountDownLatch(1).await();
        });
        var submissions = sources("cancelled", new byte[] { 1 });
        var caller = tasks.submit(() -> {
            core.submit(OPTIONS, submissions, temp.resolve("cancelled-result"));
            return null;
        });
        assertTrue(started.await(10, TimeUnit.SECONDS));
        // Simulate a stream-specific failure while the payload and reservations remain accessible.
        redis.getBucket("artemis:jplag:v1:jobs", StringCodec.INSTANCE).set("wrong-type");
        assertTrue(caller.cancel(true));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        var slots = redis.getScoredSortedSet("artemis:jplag:v1:in-flight", StringCodec.INSTANCE);
        while (!slots.isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(0, slots.size());
        assertFalse(redis.getKeys().getKeysStream().anyMatch(key -> key.contains("{")));
    }

    // Keep the real worker, store and codecs. Interrupt only the specified caller operation.
    private JplagQueue failingCore(Predicate<String> unavailable) {
        var client = (RedissonClient) Proxy.newProxyInstance(RedissonClient.class.getClassLoader(), new Class<?>[] { RedissonClient.class }, (proxy, method, args) -> {
            if (unavailable.test(method.getName())) {
                throw new RedisConnectionException(new IOException("Connection interrupted"));
            }
            try {
                return method.invoke(redis, args);
            }
            catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
        return new JplagQueue(client, Duration.ofSeconds(15), temp, LIVENESS);
    }

    @Test
    void retriesAnInterruptedDownloadWithoutRunningTheAnalysisAgain() throws Exception {
        var runs = new AtomicInteger();
        var disconnected = new AtomicBoolean();
        work((options, files, result, remaining) -> {
            runs.incrementAndGet();
            Files.copy(files.resolve(SOURCE), result);
        });
        try (var caller = failingCore(method -> method.equals("getList") && runs.get() > 0 && disconnected.compareAndSet(false, true))) {
            var result = temp.resolve("recovered");
            caller.submit(OPTIONS, sources("interrupted", new byte[] { 42 }), result);
            assertTrue(disconnected.get());
            assertEquals(1, runs.get());
            assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(result));
        }
        assertOnlyWorkerRegistrationRemains();
    }

    @Test
    void keepsCapacityReservedWhenThePayloadCannotBeRemoved() throws Exception {
        var completed = new AtomicBoolean();
        work((options, files, result, remaining) -> {
            Files.copy(files.resolve(SOURCE), result);
            completed.set(true);
        });
        try (var caller = failingCore(method -> method.equals("getKeys") && completed.get())) {
            caller.submit(OPTIONS, sources("retained", new byte[] { 42 }), temp.resolve("delivered"));
            var slots = redis.getScoredSortedSet("artemis:jplag:v1:in-flight", StringCodec.INSTANCE);
            assertEquals(1, slots.size());
            var id = slots.first();
            var payload = redis.getList("artemis:jplag:v1:{" + id + "}:out:1", ByteArrayCodec.INSTANCE);
            assertTrue(payload.remainTimeToLive() > 0);
            assertEquals(payload.getExpireTime(), slots.getScore(id).longValue());
        }
    }

    @Test
    void canReadTheSameCompletionAgainAfterALostResponse() throws Exception {
        var done = redis.getBucket("artemis:jplag:v1:{artemis:jplag:v1:jobs}:completed:done", StringCodec.INSTANCE);
        done.set("ok:2", Duration.ofSeconds(10));
        var expiration = System.currentTimeMillis() + 5_000;
        assertEquals("ok:2", core.awaitStatus("completed", expiration));
        assertEquals("ok:2", core.awaitStatus("completed", expiration));
        assertTrue(done.remainTimeToLive() > 0);
    }

    @Test
    void refusesToRecreateResultsAfterWithdrawal() throws Exception {
        RList<byte[]> list = redis.getList("artemis:jplag:v1:{expiry}:out:1", ByteArrayCodec.INSTANCE);
        var job = redis.getMap("artemis:jplag:v1:{expiry}:job", StringCodec.INSTANCE);
        job.put("version", "1");
        var output = new JplagQueue.ChunkOutput(redis, "expiry", "out:1", System.currentTimeMillis() + 30_000);
        output.write(new byte[JplagQueue.CHUNK_BYTES]);
        redis.getKeys().unlink(job.getName(), list.getName());
        output.write(1);
        assertThrows(IOException.class, output::close);
        assertFalse(list.isExists());
    }

    @Test
    void givesEveryChunkOfAResultTheExpiryWhenTheListIsLostInBetween() throws Exception {
        redis.getMap("artemis:jplag:v1:{expiry}:job", StringCodec.INSTANCE).put("version", "1");
        RList<byte[]> list = redis.getList("artemis:jplag:v1:{expiry}:out:1", ByteArrayCodec.INSTANCE);
        try (var output = new JplagQueue.ChunkOutput(redis, "expiry", "out:1", System.currentTimeMillis() + 30_000)) {
            output.write(new byte[JplagQueue.CHUNK_BYTES]);
            assertTrue(list.remainTimeToLive() > 0);
            list.unlink();
            output.write(new byte[JplagQueue.CHUNK_BYTES]);
            assertEquals(1, list.size());
            assertTrue(list.remainTimeToLive() > 0, "The recreated list must expire with its job");
        }
    }

    @Test
    void keepsALongRunningJobWithItsWorker() throws Exception {
        var executions = new AtomicInteger();
        JplagQueue.Handler slow = (options, sources, result, remaining) -> {
            executions.incrementAndGet();
            Thread.sleep(LIVENESS.toMillis() * 4);
            Files.copy(sources.resolve(SOURCE), result);
        };
        work(slow);
        work(slow);
        core.submit(OPTIONS, sources("slow", new byte[] { 7 }), temp.resolve("output"));
        assertEquals(1, executions.get());
    }

    @Test
    void distinguishesRejectedInputsFromAFailedWorkerAndPreservesPriorReport() throws Exception {
        work((options, sources, result, remaining) -> {
            throw new AnalysisRejectedException("Unknown language");
        });
        var sources = sources("invalid", new byte[] { 0 });
        var output = Files.writeString(temp.resolve("prior"), "prior report");
        var error = assertThrows(AnalysisRejectedException.class, () -> core.submit(OPTIONS, sources, output));
        assertEquals("Unknown language", error.getMessage());
        assertEquals("prior report", Files.readString(output));
    }

    @Test
    void reportsAnExpiredWorkerDeadlineWithoutRetryingOrRejectingTheInput() throws Exception {
        var attempts = new AtomicInteger();
        work((options, sources, result, remaining) -> {
            attempts.incrementAndGet();
            throw new SourceArchive.DeadlineExceededException("JPlag analysis exceeded its time limit");
        });
        var sources = sources("timeout", new byte[] { 0 });
        var output = Files.writeString(temp.resolve("prior"), "prior report");
        var failure = assertThrows(IOException.class, () -> core.submit(OPTIONS, sources, output));
        assertFalse(failure instanceof AnalysisRejectedException);
        assertEquals("JPlag worker could not complete this job", failure.getMessage());
        assertEquals(1, attempts.get());
        assertEquals("prior report", Files.readString(output));
    }

    @Test
    void reportsPersistentWorkerFailureAfterBoundedAttempts() throws Exception {
        var attempts = new AtomicInteger();
        work((options, sources, result, remaining) -> {
            attempts.incrementAndGet();
            throw new IOException("analysis process failed");
        });
        var sources = sources("error", new byte[] { 0 });
        var failure = assertThrows(IOException.class, () -> core.submit(OPTIONS, sources, temp.resolve("output")));
        assertFalse(failure instanceof AnalysisRejectedException);
        assertEquals("JPlag worker could not complete this job", failure.getMessage());
        assertEquals(3, attempts.get());
        assertFalse(Files.exists(temp.resolve("output")));
    }

    @Test
    void stopsTheAnalysisOfACallerThatNoLongerWaitsAndContinuesWithTheNextJob() throws Exception {
        var started = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        work((options, sources, result, remaining) -> {
            if (Files.readAllBytes(sources.resolve(SOURCE))[0] == 1) {
                started.countDown();
                try {
                    new CountDownLatch(1).await();
                }
                finally {
                    stopped.countDown();
                }
            }
            Files.copy(sources.resolve(SOURCE), result);
        });
        var abandoned = sources("abandoned", new byte[] { 1 });
        var completed = new CompletableFuture<Boolean>();
        var caller = Thread.startVirtualThread(() -> {
            try {
                core.submit(OPTIONS, abandoned, temp.resolve("abandoned-result"));
                completed.complete(false);
            }
            catch (IOException e) {
                completed.complete(e instanceof InterruptedIOException && Thread.currentThread().isInterrupted());
            }
        });
        assertTrue(started.await(10, TimeUnit.SECONDS));
        caller.interrupt();
        assertTrue(completed.get(5, TimeUnit.SECONDS));
        assertTrue(stopped.await(10, TimeUnit.SECONDS));
        assertFalse(Files.exists(temp.resolve("abandoned-result")));

        core.submit(OPTIONS, sources("next", new byte[] { 2 }), temp.resolve("next-result"));
        assertArrayEquals(new byte[] { 2 }, Files.readAllBytes(temp.resolve("next-result")));
        assertOnlyWorkerRegistrationRemains();
    }

    @Test
    void returnsAtTheDeadlineAndLeavesNothingInTheStore() throws Exception {
        work((options, sources, result, remaining) -> new CountDownLatch(1).await());
        try (var shortWait = new JplagQueue(redis, Duration.ofSeconds(2), temp, LIVENESS)) {
            var output = temp.resolve("missing");
            var error = assertThrows(IOException.class, () -> shortWait.submit(OPTIONS, sources("timeout", new byte[] { 0 }), output));
            assertEquals("Timed out waiting for JPlag", error.getMessage());
            assertFalse(Files.exists(output));
        }
        assertOnlyWorkerRegistrationRemains();
    }

    @Test
    void publishesNoJobWhenTheResultCannotBeStaged() throws Exception {
        work((options, sources, result, remaining) -> Files.copy(sources.resolve(SOURCE), result));
        var sources = sources("unwritable-output", new byte[] { 0 });
        var output = temp.resolve("missing-directory").resolve("report");
        assertThrows(IOException.class, () -> core.submit(OPTIONS, sources, output));
        assertEquals(0, redis.getStream("artemis:jplag:v1:jobs", StringCodec.INSTANCE).size());
    }

    /** Job keys are removed when the caller returns. The stream and the worker registry are permanent. */
    private void assertOnlyWorkerRegistrationRemains() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline && redis.getKeys().getKeysStream().anyMatch(key -> key.contains("{"))) {
            Thread.sleep(50);
        }
        assertEquals(java.util.List.of(), redis.getKeys().getKeysStream().filter(key -> key.contains("{")).toList());
        assertEquals(0, redis.getStream("artemis:jplag:v1:jobs", StringCodec.INSTANCE).size());
    }

    private Path sources(String name, byte[] data) throws IOException {
        var root = temp.resolve(name);
        var input = root.resolve(SOURCE);
        Files.createDirectories(input.getParent());
        Files.write(input, data);
        return root;
    }

    /** Like the worker process: resume after a failed job until stopped. */
    private Future<?> work(JplagQueue.Handler handler) {
        var worker = new JplagQueue(redis, Duration.ofSeconds(30), temp, LIVENESS);
        workers.add(worker);
        var registry = redis.getScoredSortedSet("artemis:jplag:v1:workers", StringCodec.INSTANCE);
        int registered = registry.size();
        var consuming = tasks.submit(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    worker.consume(handler);
                    return null;
                }
                catch (IOException e) {
                    Thread.sleep(50);
                }
            }
            return null;
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (registry.size() == registered && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        return consuming;
    }
}
