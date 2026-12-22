package de.tum.cit.aet.jplag;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.redisson.api.BatchOptions;
import org.redisson.api.RList;
import org.redisson.api.RMap;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RScript;
import org.redisson.api.RStream;
import org.redisson.api.RedissonClient;
import org.redisson.api.stream.StreamMessageId;
import org.redisson.api.stream.StreamAddArgs;
import org.redisson.api.stream.StreamCreateGroupArgs;
import org.redisson.api.stream.StreamReadGroupArgs;
import org.redisson.client.RedisConnectionException;
import org.redisson.client.RedisException;
import org.redisson.client.RedisRetryException;
import org.redisson.client.RedisTimeoutException;
import org.redisson.client.codec.ByteArrayCodec;
import org.redisson.client.codec.StringCodec;

/**
 * Request and reply transport on Redis or Valkey. Core nodes submit, workers consume, and both only open outbound connections to the store.
 * <p>
 * A stream with one consumer group hands each job to one worker. A worker keeps its claim alive while it works, so the job of a worker that died is taken over by
 * another one. Sources and results travel as lists of compressed chunks, which keeps every command small. All keys of a job expire with its deadline.
 */
public final class JplagQueue implements JplagClient, AutoCloseable {

    private static final String PREFIX = "artemis:jplag:v1:";

    private static final String JOBS = PREFIX + "jobs";

    // Check ownership and change the pending entry in the same store operation. A worker can resume after another
    // worker has taken over, even between its last heartbeat and the publication of a terminal failure.
    private static final String CHECK_OWNER = """
            local pending = redis.call('XPENDING', KEYS[1], ARGV[1], ARGV[2], ARGV[2], 1)
            if #pending == 0 or pending[1][2] ~= ARGV[3] then return 0 end
            """;

    // JUSTID leaves the delivery count intact. It counts attempts across takeovers without a separate counter key.
    private static final String RENEW = CHECK_OWNER + """
            redis.call('XCLAIM', KEYS[1], ARGV[1], ARGV[3], 0, ARGV[2], 'JUSTID')
            return pending[1][4]
            """;

    private static final String COMPLETE = CHECK_OWNER + """
            if ARGV[4] ~= '' then
                redis.call('SET', KEYS[2], ARGV[4], 'PXAT', ARGV[5])
            end
            redis.call('XACK', KEYS[1], ARGV[1], ARGV[2])
            redis.call('XDEL', KEYS[1], ARGV[2])
            return 1
            """;

    // The description and all payloads for a job share a cluster slot. A late append cannot recreate a withdrawn payload.
    private static final String APPEND = """
            if redis.call('EXISTS', KEYS[1]) == 0 then return 0 end
            redis.call('RPUSH', KEYS[2], ARGV[1])
            redis.call('PEXPIREAT', KEYS[2], ARGV[2])
            return 1
            """;

    private static final String IN_FLIGHT = PREFIX + "in-flight";

    // Every core must reserve space before uploading any bytes. A crashed caller holds its slot only until its payload expires.
    private static final String RESERVE = """
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', ARGV[1])
            if redis.call('ZCARD', KEYS[1]) >= tonumber(ARGV[2]) then return 0 end
            redis.call('ZADD', KEYS[1], ARGV[3], ARGV[4])
            return 1
            """;

    private static final String WORKERS = PREFIX + "workers";

    static final String GROUP = "workers";

    private static final String VERSION = "1";

    private static final int MAX_ATTEMPTS = 3;

    static final int CHUNK_BYTES = 512 * 1024;

    private static final long POLL_MILLIS = 2_000;

    private static final long EXPIRY_GRACE_MILLIS = 60_000;

    private static final System.Logger LOG = System.getLogger(JplagQueue.class.getName());

    private final RedissonClient redis;

    private final long timeoutMillis;

    private final int maxInFlight;

    private final long livenessMillis;

    private final Path workDirectory;

    private final String consumer = "worker-" + UUID.randomUUID();

    private final Object claim = new Object();

    private StreamMessageId claimedEntry;

    private String claimedJob;

    private boolean withdrawn;

    private volatile boolean closed;

    @FunctionalInterface
    public interface Handler {

        /** Write a single JSON result or native report ZIP before the deadline. */
        void execute(JobOptions options, Path sources, Path resultFile, Duration remaining) throws Exception;
    }

    /** A core node's view of the queue. The caller keeps ownership of the client. */
    public JplagQueue(RedissonClient redis, Duration timeout, int maxInFlight) {
        this(redis, timeout, Path.of(System.getProperty("java.io.tmpdir")), Duration.ofSeconds(30), maxInFlight);
    }

    /**
     * @param workDirectory the scratch directory of a worker
     * @param liveness      how long a worker may stay silent before core nodes ignore it and other workers take over its job
     */
    public JplagQueue(RedissonClient redis, Duration timeout, Path workDirectory, Duration liveness) {
        this(redis, timeout, workDirectory, liveness, 2);
    }

    private JplagQueue(RedissonClient redis, Duration timeout, Path workDirectory, Duration liveness, int maxInFlight) {
        if (maxInFlight < 1) {
            throw new IllegalArgumentException("The number of simultaneous JPlag uploads must be positive");
        }
        this.maxInFlight = maxInFlight;
        this.redis = Objects.requireNonNull(redis);
        this.workDirectory = Objects.requireNonNull(workDirectory);
        this.timeoutMillis = timeout.toMillis();
        this.livenessMillis = liveness.toMillis();
        if (timeoutMillis < 1 || timeoutMillis > Long.MAX_VALUE / 2 - System.currentTimeMillis() || livenessMillis < 6) {
            throw new IllegalArgumentException("JPlag timeout must be positive and representable as an expiration time");
        }
    }

    /** Publish once, then wait for the reply of whichever worker completes the job. */
    @Override
    public void submit(JobOptions options, Path sources, Path resultFile) throws IOException {
        String id = UUID.randomUUID().toString();
        long expiration = System.currentTimeMillis() + timeoutMillis;
        Path parent = sources.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            throw new AnalysisRejectedException("The filesystem root cannot be a submission directory");
        }
        Path archive = Files.createTempFile(parent, ".jplag-request-", ".zip");
        Path staged = null;
        StreamMessageId entry = null;
        try {
            try {
                requireWorker();
                boolean reserved = redis.getScript(StringCodec.INSTANCE).<Boolean>eval(RScript.Mode.READ_WRITE, RESERVE, RScript.ReturnType.BOOLEAN, List.of(IN_FLIGHT),
                        Long.toString(System.currentTimeMillis()), Integer.toString(maxInFlight), Long.toString(expiry(expiration).toEpochMilli()), id);
                if (!reserved) {
                    throw queueFull();
                }
                SourceArchive.pack(sources, archive, expiration, options.language());
                // Stage on the target filesystem so a timeout, interrupted download or rejection preserves any existing report. The file is created before the job
                // is published: if it cannot be created, no worker runs an analysis whose result nobody receives.
                staged = Files.createTempFile(resultFile.toAbsolutePath().getParent(), ".jplag-result-", ".tmp");
                var job = new HashMap<String, String>();
                job.put("version", VERSION);
                job.put("expiration", Long.toString(expiration));
                job.put("language", options.language());
                job.put("similarityThreshold", Double.toString(options.similarityThreshold()));
                job.put("report", Boolean.toString(options.report()));
                if (options.baseCodeDirectory() != null) {
                    job.put("baseCodeDirectory", options.baseCodeDirectory());
                }
                var batch = redis.createBatch(BatchOptions.defaults().executionMode(BatchOptions.ExecutionMode.IN_MEMORY_ATOMIC));
                var description = batch.<String, String>getMap(key(id, "job"), StringCodec.INSTANCE);
                description.putAllAsync(job);
                description.expireAsync(expiry(expiration));
                batch.execute();
                upload(id, "in", archive, expiration);
                entry = jobs().add(StreamAddArgs.entry("id", id));
            }
            finally {
                deleteTemporaryFile(archive);
            }
            String status = awaitStatus(id, expiration);
            if (status.startsWith("rejected:")) {
                throw new AnalysisRejectedException(status.substring("rejected:".length()));
            }
            if (!status.startsWith("ok:")) {
                throw new IOException("JPlag worker could not complete this job");
            }
            downloadResult(key(id, "out:" + status.substring("ok:".length())), staged, expiration);
            remaining(expiration);
            Files.move(staged, resultFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (RedisException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw interrupted(e);
            }
            throw new IOException("The JPlag job store failed", e);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw interrupted(e);
        }
        finally {
            if (staged != null) {
                deleteTemporaryFile(staged);
            }
            withdraw(id, entry);
        }
    }

    @Override
    public OptionalInt liveWorkers() {
        return OptionalInt.of(workers().count(System.currentTimeMillis() - livenessMillis, true, Double.POSITIVE_INFINITY, true));
    }

    @Override
    public void requireCapacity() throws IOException {
        try {
            requireWorker();
            // A reservation whose score has passed is expired. The next submission removes it.
            if (redis.getScoredSortedSet(IN_FLIGHT, StringCodec.INSTANCE).count(System.currentTimeMillis(), false, Double.POSITIVE_INFINITY, true) >= maxInFlight) {
                throw queueFull();
            }
        }
        catch (RedisException e) {
            throw new IOException("The JPlag job store failed", e);
        }
    }

    private static QueueFullException queueFull() {
        return new QueueFullException("The shared JPlag queue is full. Try again after a check finishes");
    }

    private void requireWorker() throws WorkerUnavailableException {
        if (liveWorkers().getAsInt() == 0) {
            throw new WorkerUnavailableException("No JPlag worker is connected to the distributed data store");
        }
    }

    String awaitStatus(String id, long expiration) throws IOException, InterruptedException {
        // Reading must be repeatable if the connection drops after the store has processed the command.
        var done = redis.<String>getBucket(completionKey(id), StringCodec.INSTANCE);
        while (true) {
            remaining(expiration);
            try {
                String status = done.get();
                if (status != null) {
                    return status;
                }
                if (!description(id).isExists()) {
                    throw new IOException("The distributed data store lost the JPlag job");
                }
            }
            catch (RedisException e) {
                // The store can restart while a worker keeps analysing. Resume waiting for the same job.
                if (closed || Thread.currentThread().isInterrupted()) {
                    throw e;
                }
            }
            Thread.sleep(Math.min(200, remaining(expiration)));
        }
    }

    /** Release the store's memory as soon as the caller stops waiting. A worker that still holds the job notices and stops. */
    private void withdraw(String id, StreamMessageId entry) {
        // The caller may have been cancelled. The cleanup must still reach the store.
        boolean interrupted = Thread.interrupted();
        try {
            if (entry != null) {
                try {
                    jobs().ack(GROUP, entry);
                    jobs().remove(entry);
                }
                catch (RedisException e) {
                    LOG.log(System.Logger.Level.WARNING, "Could not remove stream entry for JPlag job " + id, e);
                }
            }
            // The completion marker is small and in the stream slot. Failure to clear it must not block payload cleanup.
            try {
                redis.getBucket(completionKey(id), StringCodec.INSTANCE).unlink();
            }
            catch (RedisException e) {
                LOG.log(System.Logger.Level.WARNING, "Could not remove completion for JPlag job " + id + ". It expires with the job.", e);
            }
            var keys = new ArrayList<>(List.of(key(id, "job"), key(id, "in")));
            for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                keys.add(key(id, "out:" + attempt));
            }
            // Only confirmed removal of the bulk keys frees capacity. A lost reply can safely repeat the same UNLINK.
            try {
                redis.getKeys().unlink(keys.toArray(String[]::new));
            }
            catch (RedisException first) {
                try {
                    redis.getKeys().unlink(keys.toArray(String[]::new));
                }
                catch (RedisException retry) {
                    retry.addSuppressed(first);
                    LOG.log(System.Logger.Level.WARNING, "Keeping the slot for JPlag job " + id + " until its payload expires", retry);
                    return;
                }
            }
            try {
                redis.getScoredSortedSet(IN_FLIGHT, StringCodec.INSTANCE).remove(id);
            }
            catch (RedisException e) {
                LOG.log(System.Logger.Level.WARNING, "Could not release JPlag slot for " + id + ". It expires with the job.", e);
            }
        }
        finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Process one job at a time until interrupted, closed, or disconnected. Unfinished jobs remain claimable by any worker. */
    public void consume(Handler handler) throws IOException, InterruptedException {
        Thread consumerThread = Thread.currentThread();
        Thread heartbeat = null;
        try {
            checkInterrupted();
            try {
                jobs().createGroup(StreamCreateGroupArgs.name(GROUP).id(StreamMessageId.ALL).makeStream());
            }
            catch (RedisException e) {
                if (e.getMessage() == null || !e.getMessage().contains("BUSYGROUP")) {
                    throw e;
                }
            }
            beat(consumerThread);
            heartbeat = Thread.ofVirtual().name("jplag-heartbeat").start(() -> {
                while (true) {
                    try {
                        Thread.sleep(livenessMillis / 6);
                        beat(consumerThread);
                    }
                    catch (InterruptedException e) {
                        return;
                    }
                    catch (RuntimeException e) {
                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }
                        LOG.log(System.Logger.Level.DEBUG, "JPlag worker heartbeat failed", e);
                    }
                }
            });
            while (!closed) {
                checkInterrupted();
                // Unfinished jobs of silent workers come first, then new ones.
                var abandoned = claimAbandoned();
                var delivery = abandoned.isEmpty()
                        ? jobs().readGroup(GROUP, consumer, StreamReadGroupArgs.neverDelivered().count(1).timeout(Duration.ofMillis(Math.min(POLL_MILLIS, livenessMillis))))
                        : abandoned;
                if (delivery != null) {
                    for (var job : delivery.entrySet()) {
                        process(job.getKey(), job.getValue(), handler);
                    }
                }
            }
        }
        catch (RedisException e) {
            checkInterrupted();
            throw new IOException("The JPlag job store failed", e);
        }
        finally {
            if (heartbeat != null) {
                heartbeat.interrupt();
            }
            boolean interrupted = Thread.interrupted();
            try {
                workers().remove(consumer);
            }
            catch (RuntimeException e) {
                LOG.log(System.Logger.Level.DEBUG, "Could not deregister the JPlag worker", e);
            }
            finally {
                if (interrupted) {
                    consumerThread.interrupt();
                }
            }
        }
    }

    /**
     * The first job of a silent worker. One call examines only a few pending entries, so the scan follows the returned cursor through the whole pending list.
     * Jobs of workers that still renew their claim do not hide an abandoned job behind them.
     */
    Map<StreamMessageId, Map<String, String>> claimAbandoned() {
        StreamMessageId cursor = StreamMessageId.MIN;
        do {
            var result = jobs().autoClaim(GROUP, consumer, livenessMillis, TimeUnit.MILLISECONDS, cursor, 1);
            if (result.getMessages() != null && !result.getMessages().isEmpty()) {
                return result.getMessages();
            }
            cursor = result.getNextId();
        }
        while (cursor != null && (cursor.getId0() != 0 || cursor.getId1() != 0));
        return Map.of();
    }

    /** Tell core nodes that this worker is alive, keep the claim on its job, and stop an analysis whose caller has gone. */
    private void beat(Thread consumerThread) {
        long now = System.currentTimeMillis();
        workers().add(now, consumer);
        workers().removeRangeByScore(0, true, now - 10 * livenessMillis, true);
        StreamMessageId entry;
        String job;
        synchronized (claim) {
            entry = claimedEntry;
            job = claimedJob;
        }
        if (entry == null) {
            return;
        }
        if (renew(entry) == 0 || !description(job).isExists()) {
            synchronized (claim) {
                if (entry.equals(claimedEntry) && !withdrawn) {
                    withdrawn = true;
                    consumerThread.interrupt();
                }
            }
        }
    }

    private void process(StreamMessageId entry, Map<String, String> fields, Handler handler) throws IOException, InterruptedException {
        long attempt = renew(entry);
        if (attempt == 0) {
            return;
        }
        String id = fields == null ? null : fields.get("id");
        Map<String, String> job = id == null || id.length() != 36 ? Map.of() : description(id).readAllMap();
        long expiration = parseExpiration(job.get("expiration"));
        if (expiration <= System.currentTimeMillis()) {
            // The caller withdrew the job or its deadline passed.
            settle(entry, id, null, 0);
            return;
        }
        synchronized (claim) {
            claimedEntry = entry;
            claimedJob = id;
            withdrawn = false;
        }
        Path temp = null;
        try {
            String status;
            try {
                if (attempt > MAX_ATTEMPTS) {
                    LOG.log(System.Logger.Level.ERROR, "JPlag job " + id + " ended its workers " + MAX_ATTEMPTS + " times and is abandoned");
                    status = "failed";
                }
                else {
                    if (!VERSION.equals(job.get("version"))) {
                        throw new AnalysisRejectedException("Unsupported JPlag message version");
                    }
                    var options = readOptions(job);
                    long workerDeadline = Math.min(expiration, System.currentTimeMillis() + timeoutMillis);
                    temp = Files.createTempDirectory(workDirectory, "jplag-worker-");
                    var archive = temp.resolve("submissions.zip");
                    download(key(id, "in"), archive, workerDeadline);
                    var sources = temp.resolve("sources");
                    SourceArchive.unpack(archive, sources, workerDeadline);
                    Files.delete(archive);
                    var result = temp.resolve(options.report() ? "report.zip" : "result.json");
                    handler.execute(options, sources, result, Duration.ofMillis(remaining(workerDeadline)));
                    checkInterrupted();
                    SourceArchive.requireSize(Files.size(result), SourceArchive.MAX_BYTES);
                    // Each attempt has its own key. A worker that lost its claim during a store outage cannot overwrite the reply the caller is reading.
                    upload(id, "out:" + attempt, result, expiration);
                    status = "ok:" + attempt;
                }
            }
            catch (AnalysisRejectedException e) {
                var reason = Objects.toString(e.getMessage(), "Invalid JPlag input");
                status = "rejected:" + reason.substring(0, Math.min(reason.length(), 1024));
            }
            catch (Exception e) {
                if (isWithdrawn()) {
                    LOG.log(System.Logger.Level.INFO, "Stopped JPlag job " + id + " because the caller withdrew it or the worker lost its claim");
                    status = null;
                }
                else if (e instanceof InterruptedException interruption) {
                    throw interruption;
                }
                else if (Thread.currentThread().isInterrupted()) {
                    checkInterrupted();
                    throw new IllegalStateException(e);
                }
                else if (e instanceof SourceArchive.DeadlineExceededException) {
                    status = "failed";
                }
                else if (e instanceof RedisException store) {
                    throw store;
                }
                else if (attempt < MAX_ATTEMPTS) {
                    // The job stays claimed without a heartbeat, so any worker takes it over after the liveness period.
                    throw new IOException("JPlag worker failed processing job " + id, e);
                }
                else {
                    LOG.log(System.Logger.Level.ERROR, "JPlag worker exhausted retries for job " + id, e);
                    status = "failed";
                }
            }
            settle(entry, id, System.currentTimeMillis() < expiration ? status : null, expiration);
        }
        finally {
            synchronized (claim) {
                claimedEntry = null;
                claimedJob = null;
                if (withdrawn) {
                    // The interrupt addressed this job only. The worker continues with the next one.
                    Thread.interrupted();
                    withdrawn = false;
                }
            }
            if (temp != null) {
                SourceArchive.deleteTemporaryDirectory(temp);
            }
        }
    }

    private boolean isWithdrawn() {
        synchronized (claim) {
            return withdrawn;
        }
    }

    private long renew(StreamMessageId entry) {
        return redis.getScript(StringCodec.INSTANCE).<Long>eval(RScript.Mode.READ_WRITE, RENEW, RScript.ReturnType.LONG, List.of(JOBS), GROUP, entry.toString(), consumer);
    }

    private void settle(StreamMessageId entry, String id, String status, long expiration) {
        List<Object> keys = status == null ? List.of(JOBS) : List.of(JOBS, completionKey(id));
        redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, COMPLETE, RScript.ReturnType.LONG, keys, GROUP, entry.toString(), consumer,
                status == null ? "" : status, Long.toString(expiry(expiration).toEpochMilli()));
    }

    // Only the completion status shares the stream's cluster slot. Bulk payloads stay partitioned by job.
    private static String completionKey(String id) {
        return PREFIX + "{" + JOBS + "}:" + id + ":done";
    }

    private static long parseExpiration(String value) {
        try {
            return value == null ? 0 : Long.parseLong(value);
        }
        catch (NumberFormatException e) {
            return 0;
        }
    }

    private static JobOptions readOptions(Map<String, String> job) throws AnalysisRejectedException {
        String language = job.get("language");
        String threshold = job.get("similarityThreshold");
        String report = job.get("report");
        if (language == null || threshold == null || report == null) {
            throw new AnalysisRejectedException("Missing or invalid JPlag job options");
        }
        try {
            return new JobOptions(language, Double.parseDouble(threshold), job.get("baseCodeDirectory"), Boolean.parseBoolean(report));
        }
        catch (NumberFormatException e) {
            throw new AnalysisRejectedException("Missing or invalid JPlag job options");
        }
    }

    private void upload(String id, String part, Path file, long expiration) throws IOException {
        redis.getKeys().unlink(key(id, part));
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS); var output = new GZIPOutputStream(new ChunkOutput(redis, id, part, expiration), 64 * 1024)) {
            SourceArchive.copy(input, output, SourceArchive.MAX_BYTES, expiration, new byte[64 * 1024]);
        }
    }

    private void downloadResult(String key, Path staged, long expiration) throws IOException, InterruptedException {
        // A settled result is immutable until withdrawal. Restart the gzip stream into the same truncated staging file.
        while (true) {
            remaining(expiration);
            try {
                download(key, staged, expiration);
                return;
            }
            catch (RedisConnectionException | RedisTimeoutException | RedisRetryException e) {
                if (closed || Thread.currentThread().isInterrupted()) {
                    throw e;
                }
                Thread.sleep(Math.min(500, remaining(expiration)));
            }
        }
    }

    private void download(String key, Path file, long expiration) throws IOException {
        RList<byte[]> chunks = redis.getList(key, ByteArrayCodec.INSTANCE);
        try (var output = Files.newOutputStream(file); var input = new GZIPInputStream(new ChunkInput(chunks, chunks.size(), expiration), 64 * 1024)) {
            SourceArchive.copy(input, output, SourceArchive.MAX_BYTES, expiration, new byte[64 * 1024]);
        }
    }

    /** Appends fixed-size list elements, so that no single command carries a large body. */
    static final class ChunkOutput extends OutputStream {

        private final RedissonClient redis;

        private final List<Object> keys;

        private final long expiration;

        private final byte[] buffer = new byte[CHUNK_BYTES];

        private int filled;

        private long stored;

        ChunkOutput(RedissonClient redis, String id, String part, long expiration) {
            this.redis = redis;
            this.keys = List.of(key(id, "job"), key(id, part));
            this.expiration = expiration;
        }

        @Override
        public void write(int value) throws IOException {
            write(new byte[] { (byte) value }, 0, 1);
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            while (length > 0) {
                int copied = Math.min(length, buffer.length - filled);
                System.arraycopy(data, offset, buffer, filled, copied);
                filled += copied;
                offset += copied;
                length -= copied;
                if (filled == buffer.length) {
                    store();
                }
            }
        }

        private void store() throws IOException {
            remaining(expiration);
            SourceArchive.requireSize(stored + filled, SourceArchive.MAX_BYTES);
            boolean appended = redis.getScript(ByteArrayCodec.INSTANCE).<Boolean>eval(RScript.Mode.READ_WRITE, APPEND, RScript.ReturnType.BOOLEAN, keys,
                    Arrays.copyOf(buffer, filled), Long.toString(expiry(expiration).toEpochMilli()).getBytes(StandardCharsets.US_ASCII));
            if (!appended) {
                throw new IOException("The JPlag job expired or was withdrawn during upload");
            }
            stored += filled;
            filled = 0;
        }

        @Override
        public void close() throws IOException {
            if (filled > 0) {
                store();
            }
        }
    }

    private static final class ChunkInput extends InputStream {

        private final RList<byte[]> chunks;

        private final int count;

        private final long expiration;

        private byte[] current = new byte[0];

        private int position;

        private int next;

        private ChunkInput(RList<byte[]> chunks, int count, long expiration) {
            this.chunks = chunks;
            this.count = count;
            this.expiration = expiration;
        }

        @Override
        public int read() throws IOException {
            byte[] single = new byte[1];
            return read(single, 0, 1) < 0 ? -1 : single[0] & 0xFF;
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            while (position == current.length) {
                if (next == count) {
                    return -1;
                }
                remaining(expiration);
                current = chunks.get(next++);
                position = 0;
                if (current == null) {
                    throw new IOException("The JPlag transfer is incomplete");
                }
            }
            int copied = Math.min(length, current.length - position);
            System.arraycopy(current, position, target, offset, copied);
            position += copied;
            return copied;
        }
    }

    private RStream<String, String> jobs() {
        return redis.getStream(JOBS, StringCodec.INSTANCE);
    }

    private RScoredSortedSet<String> workers() {
        return redis.getScoredSortedSet(WORKERS, StringCodec.INSTANCE);
    }

    private RMap<String, String> description(String id) {
        return redis.getMap(key(id, "job"), StringCodec.INSTANCE);
    }

    /** The braces keep all keys of one job in the same Redis Cluster slot. */
    private static String key(String id, String part) {
        return PREFIX + "{" + id + "}:" + part;
    }

    private static Instant expiry(long expiration) {
        return Instant.ofEpochMilli(expiration + EXPIRY_GRACE_MILLIS);
    }

    private static void deleteTemporaryFile(Path file) {
        try {
            Files.deleteIfExists(file);
        }
        catch (IOException e) {
            LOG.log(System.Logger.Level.WARNING, "Could not delete temporary JPlag file " + file, e);
        }
    }

    private static long remaining(long expiration) throws IOException {
        long millis = expiration - System.currentTimeMillis();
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

    private static InterruptedIOException interrupted(Exception e) {
        var exception = new InterruptedIOException("Interrupted during JPlag job");
        exception.initCause(e);
        return exception;
    }

    /** Stop taking jobs after the current one, and stop resuming a wait after a store failure. */
    @Override
    public void close() {
        closed = true;
    }
}
