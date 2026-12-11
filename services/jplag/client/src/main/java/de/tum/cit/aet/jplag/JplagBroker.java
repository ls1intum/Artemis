package de.tum.cit.aet.jplag;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;

import org.apache.activemq.artemis.api.core.ActiveMQException;
import org.apache.activemq.artemis.api.core.ActiveMQExceptionType;
import org.apache.activemq.artemis.api.core.ActiveMQInterruptedException;
import org.apache.activemq.artemis.api.core.ActiveMQLargeMessageException;
import org.apache.activemq.artemis.api.core.ActiveMQQueueExistsException;
import org.apache.activemq.artemis.api.core.QueueConfiguration;
import org.apache.activemq.artemis.api.core.RoutingType;
import org.apache.activemq.artemis.api.core.SimpleString;
import org.apache.activemq.artemis.api.core.client.ActiveMQClient;
import org.apache.activemq.artemis.api.core.client.ClientMessage;
import org.apache.activemq.artemis.api.core.client.ClientProducer;
import org.apache.activemq.artemis.api.core.client.ClientSession;
import org.apache.activemq.artemis.api.core.client.ServerLocator;
import org.apache.activemq.artemis.core.remoting.impl.netty.TransportConstants;

/** Durable CORE request/reply transport. Construction is local; each operation owns its broker session. */
public final class JplagBroker implements AutoCloseable {

    private static final String JOBS = "artemis.jplag.jobs.v1";

    private static final String RESULTS = "artemis.jplag.results.v1";

    private static final int VERSION = 1;

    private static final int MAX_DELIVERIES = 3;

    private static final System.Logger LOG = System.getLogger(JplagBroker.class.getName());

    private final String url;

    private final String username;

    private final String password;

    private final long timeoutMillis;

    private final Path workDirectory;

    private final Set<ServerLocator> connections = new HashSet<>();

    private volatile boolean closed;

    @FunctionalInterface
    public interface Handler {

        /** Write a single JSON result or native report ZIP before the deadline. */
        void execute(JobOptions options, Path sources, Path resultFile, Duration remaining) throws Exception;
    }

    public JplagBroker(String url, String username, String password, Duration timeout) {
        this(url, username, password, timeout, Path.of(System.getProperty("java.io.tmpdir")));
    }

    public JplagBroker(String url, String username, String password, Duration timeout, Path workDirectory) {
        this.workDirectory = Objects.requireNonNull(workDirectory);
        this.url = Objects.requireNonNull(url);
        this.username = username;
        this.password = password;
        this.timeoutMillis = timeout.toMillis();
        if (timeoutMillis < 1 || timeoutMillis > Long.MAX_VALUE - System.currentTimeMillis()) {
            throw new IllegalArgumentException("JPlag timeout must be positive and representable as an expiration time");
        }
    }

    /** Publish once, then resume waiting for the same correlation ID if the broker restarts. */
    public void submit(JobOptions options, Path sources, Path resultFile) throws IOException {
        String id = UUID.randomUUID().toString();
        long expiration = System.currentTimeMillis() + timeoutMillis;
        Path parent = sources.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            throw new AnalysisRejectedException("The filesystem root cannot be a submission directory");
        }
        Path archive = Files.createTempFile(parent, ".jplag-request-", ".zip");
        Path staged = null;
        try {
            try {
                SourceArchive.pack(sources, archive, expiration, options.language());
                // Stage on the target filesystem so a timeout, interrupted download or rejection preserves any existing report. The file is created before the job
                // is published: if it cannot be created, no worker runs an analysis whose result nobody receives.
                staged = Files.createTempFile(resultFile.toAbsolutePath().getParent(), ".jplag-result-", ".tmp");
                withSession(expiration, false, session -> {
                    var request = message(session, id, expiration);
                    request.putStringProperty("language", options.language());
                    request.putDoubleProperty("similarityThreshold", options.similarityThreshold());
                    if (options.baseCodeDirectory() != null) {
                        request.putStringProperty("baseCodeDirectory", options.baseCodeDirectory());
                    }
                    request.putBooleanProperty("report", options.report());
                    try (var producer = session.createProducer(JOBS)) {
                        send(producer, request, archive);
                        session.commit();
                    }
                });
            }
            finally {
                deleteTemporaryFile(archive);
            }
            Path result = staged;
            while (true) {
                try {
                    withSession(expiration, true, session -> receiveResult(session, id, expiration, result));
                    remaining(expiration);
                    Files.move(result, resultFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
                catch (ConnectionFailure e) {
                    if (closed) {
                        throw e;
                    }
                    Thread.sleep(Math.min(500, remaining(expiration)));
                }
            }
        }
        catch (InterruptedException e) {
            throw interrupted(e);
        }
        finally {
            if (staged != null) {
                deleteTemporaryFile(staged);
            }
        }
    }

    private static void deleteTemporaryFile(Path file) {
        try {
            Files.deleteIfExists(file);
        }
        catch (IOException e) {
            LOG.log(System.Logger.Level.WARNING, "Could not delete temporary JPlag file " + file, e);
        }
    }

    private static void receiveResult(ClientSession session, String id, long expiration, Path staged) throws ActiveMQException, IOException, InterruptedException {
        // The reply session owns this consumer and closes it after the transfer.
        var consumer = session.createConsumer(RESULTS, "JMSCorrelationID = '" + id + "'");
        session.start();
        // A timed CORE receive can fall back to an unbounded forced delivery while the TCP connection remains open.
        // The reply session is closed by withSession, including when its caller stops waiting.
        var delivery = new FutureTask<ClientMessage>(() -> consumer.receive());
        Thread.startVirtualThread(delivery);
        ClientMessage result;
        try {
            result = delivery.get(remaining(expiration), TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException e) {
            throw new SourceArchive.DeadlineExceededException("Timed out waiting for JPlag");
        }
        catch (ExecutionException e) {
            if (e.getCause() instanceof ActiveMQException failure) {
                throw failure;
            }
            throw new IOException("Could not receive JPlag result", e.getCause());
        }
        finally {
            delivery.cancel(true);
        }
        if (result == null) {
            throw new ConnectionFailure("JPlag result consumer disconnected", null);
        }
        String status = supportsVersion(result) ? result.getStringProperty("status") : null;
        IOException failure = switch (Objects.toString(status, "")) {
            case "ok" -> null;
            case "rejected" -> new AnalysisRejectedException(result.getStringProperty("reason"));
            default -> new IOException("JPlag worker could not complete this job");
        };
        if (failure == null) {
            download(result, staged, expiration);
        }
        // The caller already has the entire response. An ambiguous acknowledgment only leaves an expiring duplicate on the broker.
        try {
            result.acknowledge();
            session.commit(false);
        }
        catch (ActiveMQException e) {
            LOG.log(System.Logger.Level.WARNING, "Could not acknowledge completed JPlag result " + id, e);
        }
        if (failure != null) {
            throw failure;
        }
    }

    /** Process one job at a time until interrupted, closed, or disconnected. Uncommitted jobs remain available for redelivery. */
    public void consume(Handler handler) throws IOException, InterruptedException {
        withSession(System.currentTimeMillis() + timeoutMillis, false, session -> {
            try (var consumer = session.createConsumer(JOBS); var results = session.createProducer(RESULTS)) {
                session.start();
                while (!closed) {
                    checkInterrupted();
                    var request = consumer.receive(1_000);
                    if (request != null) {
                        // The transactional acknowledgment marks this delivery as attempted. On rollback the broker increments its count.
                        request.acknowledge();
                        process(session, results, request, handler);
                        session.commit();
                    }
                    else if (consumer.isClosed()) {
                        throw new ConnectionFailure("JPlag worker disconnected", null);
                    }
                }
            }
        });
    }

    private void process(ClientSession session, ClientProducer results, ClientMessage request, Handler handler) throws IOException, ActiveMQException, InterruptedException {
        String id = Objects.toString(request.getCorrelationID(), "");
        long expiration = request.getExpiration();
        if (id.length() != 36 || expiration <= System.currentTimeMillis()) {
            LOG.log(System.Logger.Level.WARNING, "Discarding expired or unaddressable JPlag job");
            return;
        }

        var reply = message(session, id, expiration);
        Path temp = null;
        Path output = null;
        try {
            try {
                if (!supportsVersion(request)) {
                    throw new AnalysisRejectedException("Unsupported JPlag message version");
                }
                var options = readOptions(request);
                long workerDeadline = Math.min(expiration, System.currentTimeMillis() + timeoutMillis);
                temp = Files.createTempDirectory(workDirectory, "jplag-worker-");
                var archive = temp.resolve("submissions.zip");
                download(request, archive, workerDeadline);
                var sources = temp.resolve("sources");
                SourceArchive.unpack(archive, sources, workerDeadline);
                Files.delete(archive);
                var result = temp.resolve(options.report() ? "report.zip" : "result.json");
                handler.execute(options, sources, result, Duration.ofMillis(remaining(workerDeadline)));
                checkInterrupted();
                SourceArchive.requireSize(Files.size(result), SourceArchive.MAX_BYTES);
                output = result;
                reply.putStringProperty("status", "ok");
            }
            catch (AnalysisRejectedException e) {
                reply.putStringProperty("status", "rejected");
                var reason = Objects.toString(e.getMessage(), "Invalid JPlag input");
                reply.putStringProperty("reason", reason.substring(0, Math.min(reason.length(), 1024)));
            }
            catch (SourceArchive.DeadlineExceededException e) {
                checkInterrupted();
                reply.putStringProperty("status", "failed");
            }
            catch (ActiveMQException | InterruptedException e) {
                throw e;
            }
            catch (Exception e) {
                checkInterrupted();
                if (request.getDeliveryCount() < MAX_DELIVERIES) {
                    throw new IOException("JPlag worker failed processing job " + id, e);
                }
                LOG.log(System.Logger.Level.ERROR, "JPlag worker exhausted retries for job " + id, e);
                reply.putStringProperty("status", "failed");
            }
            if (System.currentTimeMillis() < expiration) {
                send(results, reply, output);
            }
        }
        finally {
            if (temp != null) {
                try {
                    SourceArchive.deleteTree(temp);
                }
                catch (IOException e) {
                    LOG.log(System.Logger.Level.WARNING, "Could not reclaim JPlag job directory " + temp, e);
                }
            }
        }
    }

    private static JobOptions readOptions(ClientMessage request) throws AnalysisRejectedException {
        Object threshold = request.getObjectProperty("similarityThreshold");
        Object report = request.getObjectProperty("report");
        var language = request.getObjectProperty("language");
        var base = request.getObjectProperty("baseCodeDirectory");
        if (!(threshold instanceof Double similarity) || !(report instanceof Boolean nativeReport) || !(language instanceof CharSequence)
                || (base != null && !(base instanceof CharSequence))) {
            throw new AnalysisRejectedException("Missing or invalid JPlag job options");
        }
        return new JobOptions(language.toString(), similarity, Objects.toString(base, null), nativeReport);
    }

    private static ClientMessage message(ClientSession session, String id, long expiration) {
        var message = session.createMessage(true);
        message.setCorrelationID(id);
        message.setRoutingType(RoutingType.ANYCAST);
        message.setExpiration(expiration);
        message.putIntProperty("version", VERSION);
        return message;
    }

    private static boolean supportsVersion(ClientMessage message) {
        return Integer.valueOf(VERSION).equals(message.getObjectProperty("version"));
    }

    private static void send(ClientProducer producer, ClientMessage message, Path file) throws IOException, ActiveMQException, InterruptedException {
        long wait = remaining(message.getExpiration());
        // CORE's producer credit wait is interruptible, but has no timeout. A full address must not hold a caller or a worker indefinitely.
        try (var input = file == null ? null : Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS); var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            if (input != null) {
                message.setBodyInputStream(input);
            }
            var transfer = executor.submit(() -> {
                producer.send(message);
                return null;
            });
            try {
                transfer.get(wait, TimeUnit.MILLISECONDS);
            }
            catch (TimeoutException e) {
                throw new IOException("Timed out waiting for JPlag", e);
            }
            catch (ExecutionException e) {
                if (e.getCause() instanceof ActiveMQException brokerFailure) {
                    throw brokerFailure;
                }
                throw new IOException("Could not send JPlag message", e.getCause());
            }
            finally {
                transfer.cancel(true);
            }
        }
    }

    private static void download(ClientMessage message, Path file, long expiration) throws ActiveMQException, IOException, InterruptedException {
        download(message, file, expiration, System::currentTimeMillis);
    }

    static void download(ClientMessage message, Path file, long expiration, LongSupplier now) throws ActiveMQException, IOException, InterruptedException {
        SourceArchive.requireSize(Integer.toUnsignedLong(message.getBodySize()), SourceArchive.MAX_BYTES);
        try (var output = SourceArchive.boundedFile(file)) {
            // CORE's own timeout restarts on each chunk. Bound the complete transfer from the caller's thread.
            var transfer = new FutureTask<Boolean>(() -> {
                message.setOutputStream(output);
                return message.waitOutputStreamCompletion(remaining(expiration, now.getAsLong()));
            });
            long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(remaining(expiration, now.getAsLong()));
            Thread.startVirtualThread(transfer);
            try {
                if (transfer.get(deadlineNanos - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                    remaining(expiration, now.getAsLong());
                    return;
                }
            }
            catch (TimeoutException e) {
                throw new SourceArchive.DeadlineExceededException("Timed out downloading JPlag message");
            }
            catch (ExecutionException e) {
                if (e.getCause() instanceof IOException io) {
                    throw io;
                }
                if (!(e.getCause() instanceof ActiveMQException failure)) {
                    throw new IOException("Could not download JPlag message", e.getCause());
                }
                if (failure.getType() == ActiveMQExceptionType.LARGE_MESSAGE_ERROR_BODY && failure.getCause() instanceof IOException localFailure) {
                    throw localFailure;
                }
                // CORE 2.57 reports its body timeout as AMQ219028. Disconnects must remain eligible for redelivery.
                if (!(failure instanceof ActiveMQLargeMessageException) || failure.getMessage() == null || !failure.getMessage().startsWith("AMQ219028")
                        || now.getAsLong() < expiration) {
                    throw failure;
                }
            }
            finally {
                transfer.cancel(true);
            }
            throw new SourceArchive.DeadlineExceededException("Timed out downloading JPlag message");
        }
    }

    @FunctionalInterface
    private interface SessionAction {

        void run(ClientSession session) throws ActiveMQException, IOException, InterruptedException;
    }

    private void withSession(long expiration, boolean closeAfterReturn, SessionAction action) throws IOException, InterruptedException {
        checkInterrupted();
        long callTimeout = Math.min(10_000, remaining(expiration));
        ServerLocator locator;
        try {
            locator = ActiveMQClient.createServerLocator(url);
        }
        catch (Exception e) {
            throw new IOException("Invalid JPlag broker configuration", e);
        }
        try {
            synchronized (connections) {
                if (closed) {
                    throw new IOException("JPlag broker client is closed");
                }
                connections.add(locator);
            }
            // Manual reconnection keeps the caller's absolute deadline and never replays a worker transaction.
            locator.setInitialConnectAttempts(1).setReconnectAttempts(0).setCallTimeout(callTimeout).setCallFailoverTimeout(callTimeout).setConsumerWindowSize(0)
                    .setCacheLargeMessagesClient(false).setUseTopologyForLoadBalancing(false).setBlockOnDurableSend(true);
            for (var transport : locator.getStaticTransportConfigurations()) {
                transport.getParams().putIfAbsent(TransportConstants.NETTY_CONNECT_TIMEOUT, (int) callTimeout);
            }
            var factory = locator.createSessionFactory(username, password);
            remaining(expiration);
            var session = factory.createSession(username, password, false, false, false, false, 0);
            ensureQueue(session, JOBS, expiration);
            ensureQueue(session, RESULTS, expiration);
            remaining(expiration);
            action.run(session);
        }
        catch (ActiveMQInterruptedException e) {
            // CORE wraps InterruptedException from a blocking receive after the JVM has cleared the interrupt flag.
            var interrupted = new InterruptedException("Interrupted during JPlag broker operation");
            interrupted.initCause(e);
            throw interrupted;
        }
        catch (InterruptedException | IOException e) {
            throw e;
        }
        catch (Exception e) {
            checkInterrupted();
            throw new ConnectionFailure("JPlag broker connection failed", e);
        }
        finally {
            if (closeAfterReturn) {
                // CORE can wait for a close confirmation. The downloaded reply and its caller no longer need the connection.
                Thread.startVirtualThread(() -> closeConnection(locator));
            }
            else {
                closeConnection(locator);
            }
        }
    }

    private void closeConnection(ServerLocator locator) {
        try {
            // Closing the locator also closes the factory, its sessions and their consumers.
            locator.close();
        }
        finally {
            synchronized (connections) {
                connections.remove(locator);
            }
        }
    }

    private static void ensureQueue(ClientSession session, String name, long expiration) throws ActiveMQException, IOException {
        remaining(expiration);
        var queueName = SimpleString.of(name);
        var queue = session.queueQuery(queueName);
        if (!queue.isExists()) {
            try {
                remaining(expiration);
                session.createQueue(QueueConfiguration.of(queueName).setAddress(queueName).setRoutingType(RoutingType.ANYCAST).setDurable(true).setAutoDelete(false)
                        .setAutoCreateAddress(true));
                return;
            }
            catch (ActiveMQQueueExistsException ignored) {
                // A concurrent core or worker finished creating the same durable queue.
                remaining(expiration);
                queue = session.queueQuery(queueName);
            }
        }
        if (!queue.isDurable() || queue.getRoutingType() != RoutingType.ANYCAST || !queueName.equals(queue.getAddress())) {
            throw new IOException("JPlag requires a durable anycast queue on address " + name);
        }
    }

    private static long remaining(long expiration) throws IOException {
        return remaining(expiration, System.currentTimeMillis());
    }

    private static long remaining(long expiration, long now) throws IOException {
        long millis = expiration - now;
        if (millis <= 0) {
            throw new SourceArchive.DeadlineExceededException("Timed out waiting for JPlag");
        }
        return millis;
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException("Interrupted during JPlag job");
        }
    }

    private static InterruptedIOException interrupted(InterruptedException e) {
        Thread.currentThread().interrupt();
        var exception = new InterruptedIOException("Interrupted during JPlag job");
        exception.initCause(e);
        return exception;
    }

    private static final class ConnectionFailure extends IOException {

        ConnectionFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    @Override
    public void close() {
        List<ServerLocator> active;
        synchronized (connections) {
            closed = true;
            active = List.copyOf(connections);
        }
        active.forEach(ServerLocator::close);
    }
}
