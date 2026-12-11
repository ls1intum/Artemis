package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.activemq.artemis.api.core.ActiveMQException;
import org.apache.activemq.artemis.api.core.ActiveMQExceptionType;
import org.apache.activemq.artemis.api.core.SimpleString;
import org.apache.activemq.artemis.core.client.ActiveMQClientMessageBundle;
import org.apache.activemq.artemis.core.client.impl.ClientConsumerImpl;
import org.apache.activemq.artemis.core.client.impl.ClientMessageImpl;
import org.apache.activemq.artemis.core.config.impl.ConfigurationImpl;
import org.apache.activemq.artemis.core.config.impl.SecurityConfiguration;
import org.apache.activemq.artemis.core.protocol.core.impl.wireformat.SessionReceiveMessage;
import org.apache.activemq.artemis.core.security.Role;
import org.apache.activemq.artemis.core.server.ActiveMQServer;
import org.apache.activemq.artemis.core.server.ActiveMQServers;
import org.apache.activemq.artemis.core.server.JournalType;
import org.apache.activemq.artemis.core.server.MessageReference;
import org.apache.activemq.artemis.core.server.ServerConsumer;
import org.apache.activemq.artemis.core.server.plugin.ActiveMQServerPlugin;
import org.apache.activemq.artemis.core.settings.impl.AddressFullMessagePolicy;
import org.apache.activemq.artemis.core.settings.impl.AddressSettings;
import org.apache.activemq.artemis.spi.core.security.ActiveMQSecurityManagerImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(45)
class JplagBrokerTest {

    private static final JobOptions OPTIONS = new JobOptions("text", 37.5, null, false);

    private static final String SOURCE = "student-A/Submission 2026-11-29T09-21-45+0100 Ä.txt";

    @TempDir
    Path temp;

    private final ExecutorService tasks = Executors.newVirtualThreadPerTaskExecutor();

    private ActiveMQServer server;

    private int port;

    private JplagBroker broker;

    private JplagBroker worker;

    @BeforeEach
    void start() throws Exception {
        startServer();
        broker = new JplagBroker("tcp://127.0.0.1:" + port, "core", "fixture", Duration.ofSeconds(30));
        worker = new JplagBroker("tcp://127.0.0.1:" + port, "worker", "fixture", Duration.ofSeconds(30));
    }

    private void startServer() throws Exception {
        var config = new ConfigurationImpl().setName("jplag-test").setPersistenceEnabled(true).setSecurityEnabled(true).setJMXManagementEnabled(false)
                .setJournalType(JournalType.NIO).setJournalDirectory(temp.resolve("journal").toString()).setBindingsDirectory(temp.resolve("bindings").toString())
                .setPagingDirectory(temp.resolve("paging").toString()).setLargeMessagesDirectory(temp.resolve("large").toString()).setMaxDiskUsage(100)
                .addAcceptorConfiguration("local", "tcp://127.0.0.1:" + port);
        config.putSecurityRoles("artemis.jplag.jobs.v1", Set.of(role("core", true), role("worker", false)));
        config.putSecurityRoles("artemis.jplag.results.v1", Set.of(role("core", false), role("worker", true)));
        var credentials = new SecurityConfiguration();
        for (String user : Set.of("core", "worker")) {
            credentials.addUser(user, "fixture");
            credentials.addRole(user, user);
        }
        server = ActiveMQServers.newActiveMQServer(config, null, new ActiveMQSecurityManagerImpl(credentials));
        server.start();
        port = server.getRemotingService().getAcceptor("local").getActualPort();
    }

    private static Role role(String name, boolean producer) {
        var role = new Role();
        role.setName(name);
        role.setSend(producer);
        role.setConsume(!producer);
        role.setCreateAddress(true);
        role.setCreateDurableQueue(true);
        return role;
    }

    @AfterEach
    void stop() throws Exception {
        tasks.shutdownNow();
        if (broker != null) {
            broker.close();
        }
        if (worker != null) {
            worker.close();
        }
        tasks.awaitTermination(10, TimeUnit.SECONDS);
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void correlatesConcurrentJobsAndPreservesTheirOptionsAndSourceFiles() throws Exception {
        var barrier = new CyclicBarrier(2);
        JplagBroker.Handler handler = (options, sources, result, remaining) -> {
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
            var data = new byte[300_000];
            new Random(index).nextBytes(data);
            data[0] = (byte) index;
            Path sources = sources("job-" + index, data);
            Files.createDirectories(sources.resolve(".git"));
            Files.writeString(sources.resolve(".git/config"), "metadata");
            var output = temp.resolve("result-" + index);
            var options = new JobOptions("text", 37.5, index == 0 ? "base" : null, index == 1);
            futures.add(tasks.submit(() -> {
                broker.submit(options, sources, output);
                assertArrayEquals(data, Files.readAllBytes(output));
                return null;
            }));
        }
        for (var future : futures) {
            future.get(20, TimeUnit.SECONDS);
        }
        assertFalse(firstWorker.isDone());
        assertFalse(secondWorker.isDone());
    }

    @Test
    void redeliversInterruptedAnalysisAfterBrokerRestart() throws Exception {
        var received = new CountDownLatch(1);
        var interruptedWorker = work((options, sources, result, remaining) -> {
            received.countDown();
            new CountDownLatch(1).await();
        });
        var sources = sources("pending", new byte[] { 42 });
        var output = temp.resolve("completed");
        var submission = tasks.submit(() -> {
            broker.submit(OPTIONS, sources, output);
            return null;
        });
        assertTrue(received.await(10, TimeUnit.SECONDS));
        interruptedWorker.cancel(true);
        var queue = server.locateQueue(SimpleString.of("artemis.jplag.jobs.v1"));
        assertTrue(queue.isDurable());
        server.stop();
        startServer();
        work((options, files, result, remaining) -> Files.copy(files.resolve(SOURCE), result));
        submission.get(20, TimeUnit.SECONDS);
        assertArrayEquals(new byte[] { 42 }, Files.readAllBytes(output));
    }

    @Test
    void distinguishesRejectedInputsFromUnavailableWorkerAndPreservesPriorReport() throws Exception {
        work((options, sources, result, remaining) -> {
            throw new AnalysisRejectedException("Unknown language");
        });
        var sources = sources("invalid", new byte[] { 0 });
        var output = Files.writeString(temp.resolve("prior"), "prior report");
        var error = assertThrows(AnalysisRejectedException.class, () -> broker.submit(OPTIONS, sources, output));
        assertEquals("Unknown language", error.getMessage());
        assertEquals("prior report", Files.readString(output));
    }

    @Test
    void reportsUnusableScratchAfterBoundedRedeliveries() throws Exception {
        worker.close();
        var scratch = Files.writeString(temp.resolve("scratch"), "not a directory");
        worker = new JplagBroker("tcp://127.0.0.1:" + port, "worker", "fixture", Duration.ofSeconds(30), scratch);
        JplagBroker.Handler unexpected = (options, sources, result, remaining) -> {
            throw new AssertionError("Analysis cannot start without scratch");
        };
        var deliveries = new AtomicInteger();
        server.registerBrokerPlugin(new ActiveMQServerPlugin() {

            @Override
            public void beforeDeliver(ServerConsumer consumer, MessageReference reference) {
                if ("artemis.jplag.jobs.v1".equals(reference.getQueue().getName().toString())) {
                    deliveries.incrementAndGet();
                }
            }
        });
        work(unexpected);
        work(unexpected);
        work(unexpected);
        var sources = sources("preparation", new byte[] { 0 });
        var failure = assertThrows(IOException.class, () -> broker.submit(OPTIONS, sources, temp.resolve("output")));
        assertEquals("JPlag worker could not complete this job", failure.getMessage());
        assertEquals(3, deliveries.get());
    }

    @Test
    void reportsPersistentWorkerFailureAfterBoundedRedeliveries() throws Exception {
        var attempts = new AtomicInteger();
        JplagBroker.Handler fail = (options, sources, result, remaining) -> {
            attempts.incrementAndGet();
            throw new IOException("analysis process failed");
        };
        work(fail);
        work(fail);
        work(fail);
        var sources = sources("error", new byte[] { 0 });
        var failure = assertThrows(IOException.class, () -> broker.submit(OPTIONS, sources, temp.resolve("output")));
        assertFalse(failure instanceof AnalysisRejectedException);
        assertEquals("JPlag worker could not complete this job", failure.getMessage());
        assertEquals(3, attempts.get());
        assertFalse(Files.exists(temp.resolve("output")));
    }

    @Test
    void preservesInterruptWhenCallerCancelsAReplyWait() throws Exception {
        var sources = sources("cancelled", new byte[] { 3 });
        var completed = new CompletableFuture<Boolean>();
        var caller = Thread.startVirtualThread(() -> {
            try {
                broker.submit(OPTIONS, sources, temp.resolve("cancelled-result"));
                completed.complete(false);
            }
            catch (IOException e) {
                completed.complete(e instanceof InterruptedIOException && Thread.currentThread().isInterrupted());
            }
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        // Interrupt the caller after publication, while it is waiting for its correlated response.
        boolean receiving = false;
        while (System.nanoTime() < deadline) {
            var stack = caller.getStackTrace();
            receiving = Arrays.stream(stack).anyMatch(frame -> frame.getClassName().equals(FutureTask.class.getName()) && frame.getMethodName().equals("get"))
                    && Arrays.stream(stack).anyMatch(frame -> frame.getClassName().equals(JplagBroker.class.getName()) && frame.getMethodName().equals("receiveResult"));
            if (receiving) {
                break;
            }
            Thread.sleep(10);
        }
        try {
            assertTrue(receiving, "caller reached the correlated delivery wait");
        }
        finally {
            caller.interrupt();
        }
        assertTrue(completed.get(3, TimeUnit.SECONDS));
    }

    @Test
    void stopsPublishingAtTheDeadlineWhenTheBrokerBlocksProducers() throws Exception {
        String address = "artemis.jplag.jobs.v1";
        server.getAddressSettingsRepository().addMatch(address, new AddressSettings().setAddressFullMessagePolicy(AddressFullMessagePolicy.BLOCK).setMaxSizeMessages(1));
        var sources = sources("blocked", new byte[] { 1, 2, 3 });
        tasks.submit(() -> {
            broker.submit(OPTIONS, sources, temp.resolve("first"));
            return null;
        });
        var store = server.getPagingManager().getPageStore(SimpleString.of(address));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        var queue = server.locateQueue(SimpleString.of(address));
        while ((!store.isFull() || queue == null || queue.getMessagesAdded() == 0) && System.nanoTime() < deadline) {
            queue = server.locateQueue(SimpleString.of(address));
            Thread.sleep(10);
        }
        assertTrue(store.isFull());
        assertNotNull(queue);
        assertEquals(1, queue.getMessagesAdded());
        try (var shortWait = new JplagBroker("tcp://127.0.0.1:" + port, "core", "fixture", Duration.ofSeconds(1))) {
            var finished = tasks.submit(() -> assertThrows(IOException.class, () -> shortWait.submit(OPTIONS, sources, temp.resolve("output"))));
            var returned = finished.get(4, TimeUnit.SECONDS);
            assertEquals("Timed out waiting for JPlag", returned.getMessage(), () -> Objects.toString(returned.getCause()));
            assertTrue(returned.getCause() instanceof java.util.concurrent.TimeoutException);
            assertEquals(1, queue.getMessagesAdded());
        }
    }

    @Test
    void publishesNoJobWhenTheResultCannotBeStaged() throws Exception {
        var sources = sources("unwritable-output", new byte[] { 0 });
        var output = temp.resolve("missing-directory").resolve("report");
        assertThrows(IOException.class, () -> broker.submit(OPTIONS, sources, output));
        var queue = server.locateQueue(SimpleString.of("artemis.jplag.jobs.v1"));
        assertTrue(queue == null || queue.getMessagesAdded() == 0);
    }

    @Test
    void expiresUnclaimedJobsWithinTheConfiguredWait() throws Exception {
        // A connected broker can omit the forced-delivery response that CORE requests after a timed receive.
        server.getRemotingService().addOutgoingInterceptor(
                (packet, connection) -> !(packet instanceof SessionReceiveMessage response) || !response.getMessage().containsProperty(ClientConsumerImpl.FORCED_DELIVERY_MESSAGE));
        try (var shortWait = new JplagBroker("tcp://127.0.0.1:" + port, "core", "fixture", Duration.ofSeconds(2))) {
            var sources = sources("timeout", new byte[] { 0 });
            var output = temp.resolve("missing");
            var error = tasks.submit(() -> assertThrows(IOException.class, () -> shortWait.submit(OPTIONS, sources, output))).get(5, TimeUnit.SECONDS);
            assertEquals("Timed out waiting for JPlag", error.getMessage());
            assertFalse(Files.exists(output));
            var queue = server.locateQueue(SimpleString.of("artemis.jplag.jobs.v1"));
            assertNotNull(queue);
            var expired = new CountDownLatch(1);
            queue.expireReferences(expired::countDown);
            assertTrue(expired.await(3, TimeUnit.SECONDS));
            // The scan callback precedes the persistent journal commit and its metric update.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (queue.getMessagesExpired() == 0 && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(1, queue.getMessagesAdded());
            assertEquals(1, queue.getMessagesExpired());
            assertEquals(0, queue.getMessageCount());
        }
    }

    @Test
    void preservesLocalOutputFailureAndDistinguishesAStreamTimeoutFromBrokerFailure() throws Exception {
        var local = new IOException("local disk full");
        var wrapped = new ActiveMQException(ActiveMQExceptionType.LARGE_MESSAGE_ERROR_BODY, "body write failed", local);
        var timeout = ActiveMQClientMessageBundle.BUNDLE.timeoutOnLargeMessage();
        var disconnected = ActiveMQClientMessageBundle.BUNDLE.largeMessageLostSession();
        assertSame(local, downloadFailure(wrapped, false));
        assertInstanceOf(SourceArchive.DeadlineExceededException.class, downloadFailure(timeout, true));
        assertSame(disconnected, downloadFailure(disconnected, true));
    }

    @Test
    void cancelsAnIncompleteBodyTransferAtTheCallerDeadline() throws Exception {
        var started = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var message = new ClientMessageImpl() {

            @Override
            public int getBodySize() {
                return 0;
            }

            @Override
            public ClientMessageImpl setOutputStream(OutputStream output) {
                return this;
            }

            @Override
            public boolean waitOutputStreamCompletion(long timeout) {
                started.countDown();
                try {
                    finish.await();
                    return true;
                }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
                finally {
                    stopped.countDown();
                }
            }
        };
        try {
            var file = temp.resolve("download");
            var result = tasks.submit(() -> assertThrows(SourceArchive.DeadlineExceededException.class, () -> JplagBroker.download(message, file, 1000, () -> 0)));
            assertTrue(started.await(5, TimeUnit.SECONDS));
            result.get(5, TimeUnit.SECONDS);
            assertTrue(stopped.await(5, TimeUnit.SECONDS));
        }
        finally {
            finish.countDown();
        }
    }

    private Exception downloadFailure(ActiveMQException failure, boolean expire) {
        var clock = new AtomicLong();
        long expiration = TimeUnit.MINUTES.toMillis(1);
        var message = new ClientMessageImpl() {

            @Override
            public int getBodySize() {
                return 0;
            }

            @Override
            public ClientMessageImpl setOutputStream(OutputStream output) {
                return this;
            }

            @Override
            public boolean waitOutputStreamCompletion(long timeout) throws ActiveMQException {
                if (expire) {
                    clock.set(expiration);
                }
                throw failure;
            }
        };
        return assertThrows(Exception.class, () -> JplagBroker.download(message, temp.resolve("download"), expiration, clock::get));
    }

    private Path sources(String name, byte[] data) throws IOException {
        var root = temp.resolve(name);
        var input = root.resolve(SOURCE);
        Files.createDirectories(input.getParent());
        Files.write(input, data);
        return root;
    }

    private Future<?> work(JplagBroker.Handler handler) {
        return tasks.submit(() -> {
            worker.consume(handler);
            return null;
        });
    }
}
