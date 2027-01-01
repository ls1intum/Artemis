package de.tum.cit.aet.artemis.aiworker.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_AIWORKER;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.aiworker.api.ExecutionObserver;
import de.tum.cit.aet.artemis.aiworker.api.SandboxApi;
import de.tum.cit.aet.artemis.aiworker.api.WorkerMessageCodecApi;
import de.tum.cit.aet.artemis.aiworker.api.WorkloadApi;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSettings;
import de.tum.cit.aet.artemis.aiworker.domain.WorkerCommandType;
import de.tum.cit.aet.artemis.aiworker.domain.WorkerEventType;
import de.tum.cit.aet.artemis.aiworker.dto.ExecutionAssignmentDTO;
import de.tum.cit.aet.artemis.aiworker.dto.ExecutionIdentityDTO;
import de.tum.cit.aet.artemis.aiworker.dto.WorkerCapacityDTO;
import de.tum.cit.aet.artemis.aiworker.dto.WorkerCommandDTO;
import de.tum.cit.aet.artemis.aiworker.dto.WorkerEventDTO;
import de.tum.cit.aet.artemis.aiworker.service.messaging.WorkerEventPublisher;

/** Bounded, independently cancellable executions per worker. The message listener never waits for a model/tool call to complete. */
@Service
@Profile(PROFILE_AIWORKER)
@Lazy(false)
public class WorkerSupervisorService implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(WorkerSupervisorService.class);

    private static final int MAX_RECENT_ASSIGNMENTS = 1_024;

    static final long MAX_PENDING_EVENT_BYTES = 128L * 1024 * 1024;

    private final WorkerMessageCodecApi codec = new WorkerMessageCodecApi();

    private final WorkerSettings settings;

    private final WorkerEventPublisher publisher;

    private final Supplier<@Nullable WorkloadApi> engine;

    private final Consumer<ExecutionIdentityDTO> cancelSandboxes;

    private final Supplier<String> prepareSandbox;

    private final ExecutorService executor;

    private final ExecutorService cancellationExecutor;

    private final ExecutorService deliveryExecutor = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("aiworker-delivery").factory());

    private boolean deliveryScheduled;

    private boolean deliveryRequested;

    private final LongSupplier nanoTime;

    private final UUID incarnation = UUID.randomUUID();

    private final AtomicLong sequence = new AtomicLong();

    private final Map<UUID, Instant> admitted = new HashMap<>();

    private final Map<UUID, ActiveExecution> active = new HashMap<>();

    private final Map<UUID, WorkerEventDTO> pendingTerminals = new LinkedHashMap<>();

    private final Map<UUID, WorkerEventDTO> pendingRejections = new LinkedHashMap<>();

    private final Deque<WorkerEventDTO> pendingEvents = new ArrayDeque<>();

    private long pendingEventBytes;

    private final Set<UUID> publishingPending = new HashSet<>();

    private boolean draining;

    private boolean prepared;

    private Map<String, String> additionalProfiles = Map.of();

    private String imageDigest = "sha256:" + "0".repeat(64);

    private static final class ActiveExecution {

        final ExecutionAssignmentDTO assignment;

        final WorkloadApi engine;

        final AtomicBoolean cancelled = new AtomicBoolean();

        final AtomicBoolean finishRequested = new AtomicBoolean();

        volatile long renewedAt;

        final AtomicReference<CompletableFuture<Void>> cleanup = new AtomicReference<>();

        boolean finishing;

        ActiveExecution(ExecutionAssignmentDTO assignment, WorkloadApi engine, long renewedAt) {
            this.assignment = assignment;
            this.engine = engine;
            this.renewedAt = renewedAt;
        }
    }

    @Autowired
    public WorkerSupervisorService(WorkerSettings settings, WorkerEventPublisher publisher, @Nullable WorkloadApi engine, SandboxApi sandbox) {
        this(settings, publisher, () -> engine, identity -> sandbox.destroyExecution(identity.executionId()), sandbox::prepare, System::nanoTime);
    }

    WorkerSupervisorService(WorkerSettings settings, WorkerEventPublisher publisher, Supplier<@Nullable WorkloadApi> engine, Runnable cancelSandboxes,
            Supplier<String> prepareSandbox, LongSupplier nanoTime) {
        this(settings, publisher, engine, identity -> cancelSandboxes.run(), prepareSandbox, nanoTime);
    }

    WorkerSupervisorService(WorkerSettings settings, WorkerEventPublisher publisher, Supplier<@Nullable WorkloadApi> engine, Consumer<ExecutionIdentityDTO> cancelSandboxes,
            Supplier<String> prepareSandbox, LongSupplier nanoTime) {
        this.cancellationExecutor = Executors.newFixedThreadPool(settings.maxConcurrentExecutions(), Thread.ofPlatform().name("aiworker-cancel-", 0).factory());
        this.executor = Executors.newFixedThreadPool(settings.maxConcurrentExecutions(), Thread.ofPlatform().name("aiworker-execution-", 0).factory());
        this.nanoTime = nanoTime;
        this.settings = settings;
        this.publisher = publisher;
        this.engine = engine;
        this.cancelSandboxes = cancelSandboxes;
        this.prepareSandbox = prepareSandbox;
    }

    /** Reconciles only this worker's old containers before it advertises capacity. */
    @PostConstruct
    public synchronized void prepare() {
        imageDigest = prepareSandbox.get();
        WorkloadApi workload = engine.get();
        additionalProfiles = workload == null ? Map.of() : Map.copyOf(workload.additionalProfiles());
        prepared = true;
    }

    /**
     * Admits commands for this incarnation; redelivery cannot launch the same job twice.
     *
     * @param command the validated job-level command
     */
    public synchronized void accept(WorkerCommandDTO command) {
        acceptCommand(command);
        if (!pendingRejections.isEmpty()) {
            deliveryRequested = true;
            if (!deliveryScheduled) {
                deliveryScheduled = true;
                deliveryExecutor.submit(this::deliverRejections);
            }
        }
    }

    /**
     * A previous worker process must leave a replacement process's commands in the inbox.
     *
     * @param command the pending command
     * @return whether it targets this process
     */
    public boolean isCurrentIncarnation(WorkerCommandDTO command) {
        return incarnation.equals(command.identity().workerIncarnation());
    }

    private void deliverRejections() {
        while (true) {
            synchronized (this) {
                if (!deliveryRequested) {
                    deliveryScheduled = false;
                    return;
                }
                deliveryRequested = false;
            }
            // Publish outside the admission lock. Requests received during this batch require another pass.
            flushPending(pendingRejections);
        }
    }

    private void acceptCommand(WorkerCommandDTO command) {
        ExecutionIdentityDTO identity = command.identity();
        if (!settings.id().equals(identity.workerId()) || !incarnation.equals(identity.workerIncarnation())) {
            throw new IllegalArgumentException("Command targets another worker incarnation");
        }
        if (command.type() != WorkerCommandType.START) {
            ActiveExecution execution = active.get(identity.executionId());
            if (execution != null && execution.assignment.identity().equals(identity)) {
                if (command.type() == WorkerCommandType.CANCEL) {
                    cancel(execution);
                }
                else if (command.type() == WorkerCommandType.FINISH) {
                    execution.finishRequested.set(true);
                }
                else {
                    execution.renewedAt = nanoTime.getAsLong();
                }
            }
            return;
        }
        ExecutionAssignmentDTO assignment = command.assignment();
        admitted.values().removeIf(deadline -> !deadline.isAfter(Instant.now()));
        if (!assignment.deadline().isAfter(Instant.now()) || admitted.containsKey(identity.executionId())) {
            return;
        }
        if (pendingRejections.size() >= MAX_RECENT_ASSIGNMENTS) {
            // Do not acknowledge another START when its rejection cannot be retained. The transacted listener must redeliver it.
            throw new IllegalStateException("Execution rejection delivery backlog is full");
        }
        if (admitted.size() >= MAX_RECENT_ASSIGNMENTS) {
            // Retire this incarnation rather than forget rejection identities and allow a delayed replay.
            draining = true;
        }
        else {
            admitted.put(identity.executionId(), assignment.deadline());
        }
        WorkloadApi policy = engine.get();
        if (!ready() || policy == null || identity.slot() >= settings.maxConcurrentExecutions() || occupiedExecutions().stream().anyMatch(id -> id.slot() == identity.slot())
                || !assignment.imageDigest().equals(settings.capability().imageFor(assignment.capability(), imageDigest, additionalProfiles))) {
            pendingRejections.put(identity.executionId(), event(WorkerEventType.ERROR, assignment, "AI worker is not available for this assignment.", null));
            return;
        }
        ActiveExecution execution = new ActiveExecution(assignment, policy, nanoTime.getAsLong());
        active.put(identity.executionId(), execution);
        executor.submit(() -> execute(execution, policy));
    }

    private record TerminalResult(WorkerEventType type, @Nullable String message, @Nullable String output) {
    }

    private void execute(ActiveExecution execution, WorkloadApi policy) {
        ExecutionIdentityDTO identity = execution.assignment.identity();
        TerminalResult terminal;
        try {
            retainEvent(event(WorkerEventType.STARTED, execution.assignment, "Starting execution on the isolated worker.", null));
            ExecutionObserver progress = (message, payload, reliable) -> {
                WorkerEventDTO update = event(reliable ? WorkerEventType.ACCOUNTING : WorkerEventType.PROGRESS, execution.assignment, bounded(message), payload);
                retainEvent(update);
            };
            String result = policy.execute(execution.assignment, new WorkloadApi.StopSignal(execution.cancelled::get, execution.finishRequested::get), progress,
                    checkpoint -> retainCheckpoint(execution.assignment, checkpoint));
            if (result == null || result.isBlank() || result.length() > WorkerEventDTO.MAX_PAYLOAD_LENGTH) {
                throw new IllegalArgumentException("Workload returned invalid terminal output");
            }
            terminal = new TerminalResult(WorkerEventType.FINISHED, null, result);
        }
        catch (RuntimeException failure) {
            log.warn("Worker execution {} stopped ({})", identity.executionId(), failure.getClass().getSimpleName());
            terminal = new TerminalResult(WorkerEventType.ERROR, "Execution failed on the worker.", null);
        }
        finally {
            try {
                CompletableFuture<Void> cleanup;
                synchronized (this) {
                    execution.finishing = true;
                    cleanup = execution.cleanup.get();
                }
                if (cleanup != null) {
                    cleanup.join();
                }
                cancelSandboxes.accept(identity);
            }
            catch (RuntimeException cleanupFailure) {
                synchronized (this) {
                    prepared = false;
                }
                log.error("Worker {} is not ready after sandbox cleanup failed", settings.id());
            }
        }
        synchronized (this) {
            active.remove(identity.executionId());
            // Retain this slot until cleanup and delivery both finish, without blocking other slots.
            WorkerEventDTO completed = execution.cancelled.get() ? event(WorkerEventType.CANCELLED, execution.assignment, "Execution cancelled.", null)
                    : event(terminal.type(), execution.assignment, terminal.message(), terminal.output());
            try {
                codec.encode(completed);
            }
            catch (RuntimeException invalidEvent) {
                log.warn("Worker execution {} produced an invalid terminal event ({})", identity.executionId(), invalidEvent.getClass().getSimpleName());
                completed = event(WorkerEventType.ERROR, execution.assignment, "Execution failed on the worker.", null);
            }
            pendingTerminals.put(identity.executionId(), completed);
        }
        flushTerminal();
    }

    /** Expires assignments independently of provider I/O so blocked publication cannot delay cancellation. */
    @Scheduled(fixedDelayString = "${artemis.aiworker.heartbeat-interval:PT10S}")
    public synchronized void expireExecutions() {
        for (ActiveExecution execution : active.values()) {
            if (nanoTime.getAsLong() - execution.renewedAt > settings.connectionGrace().toNanos()) {
                cancel(execution);
            }
        }
        admitted.values().removeIf(deadline -> !deadline.isAfter(Instant.now()));
    }

    /** Retries undelivered events before publishing current capacity. */
    @Scheduled(fixedDelayString = "${artemis.aiworker.heartbeat-interval:PT10S}")
    public void heartbeat() {
        flushTerminal();
        publishBestEffort(event(WorkerEventType.HEARTBEAT, null, null, null));
    }

    private void retainEvent(WorkerEventDTO update) {
        long retainedBytes = retainedBytes(update);
        synchronized (this) {
            requireEventCapacity(retainedBytes);
        }
        codec.encode(update);
        synchronized (this) {
            requireEventCapacity(retainedBytes);
            pendingEvents.addLast(update);
            pendingEventBytes += retainedBytes;
        }
        flushTerminal();
    }

    private void requireEventCapacity(long retainedBytes) {
        if (pendingEvents.size() >= 4_096 || retainedBytes > MAX_PENDING_EVENT_BYTES - pendingEventBytes) {
            throw new IllegalStateException("Worker event delivery backlog is full");
        }
    }

    private static long retainedBytes(WorkerEventDTO event) {
        // Reserve two bytes per character even for compact ASCII strings, plus bounded event metadata.
        return 1_024L + 2L * ((event.payload() == null ? 0 : event.payload().length()) + (event.message() == null ? 0 : event.message().length()));
    }

    private void retainCheckpoint(ExecutionAssignmentDTO assignment, String checkpoint) {
        if (checkpoint == null || checkpoint.isBlank() || checkpoint.length() > WorkerEventDTO.MAX_PAYLOAD_LENGTH) {
            throw new IllegalArgumentException("Workload returned invalid checkpoint output");
        }
        WorkerEventDTO update = event(WorkerEventType.CHECKPOINT, assignment, null, checkpoint);
        retainEvent(update);
    }

    private void flushTerminal() {
        flushPending(pendingRejections);
        flushEvents();
        flushPending(pendingTerminals);
    }

    private void flushEvents() {
        List<WorkerEventDTO> snapshot;
        synchronized (this) {
            snapshot = List.copyOf(pendingEvents);
        }
        for (WorkerEventDTO event : snapshot) {
            UUID executionId = event.identity().executionId();
            synchronized (this) {
                if (publishingPending.contains(executionId)
                        || pendingEvents.stream().filter(update -> update.identity().executionId().equals(executionId)).findFirst().orElse(null) != event) {
                    continue;
                }
                publishingPending.add(executionId);
            }
            boolean published = false;
            try {
                published = publishBestEffort(event);
            }
            finally {
                synchronized (this) {
                    if (published) {
                        pendingEvents.remove(event);
                        pendingEventBytes -= retainedBytes(event);
                    }
                    publishingPending.remove(executionId);
                }
            }
        }
    }

    private void flushPending(Map<UUID, WorkerEventDTO> pending) {
        List<WorkerEventDTO> snapshot;
        synchronized (this) {
            snapshot = List.copyOf(pending.values());
        }
        for (WorkerEventDTO event : snapshot) {
            UUID executionId = event.identity().executionId();
            synchronized (this) {
                if (pending.get(executionId) != event || publishingPending.contains(executionId)
                        || pendingEvents.stream().anyMatch(update -> update.identity().executionId().equals(executionId))) {
                    continue;
                }
                publishingPending.add(executionId);
            }
            boolean published = false;
            try {
                published = publishBestEffort(event);
            }
            finally {
                synchronized (this) {
                    if (published) {
                        pending.remove(executionId, event);
                    }
                    publishingPending.remove(executionId);
                }
            }
        }
    }

    private void cancel(ActiveExecution execution) {
        if (execution.cancelled.compareAndSet(false, true) && !execution.finishing) {
            execution.cleanup.set(CompletableFuture.runAsync(() -> {
                if (!execution.engine.requestCancel(execution.assignment.identity())) {
                    cancelSandboxes.accept(execution.assignment.identity());
                }
            }, cancellationExecutor));
        }
    }

    private synchronized boolean ready() {
        return prepared && !draining && (active.size() + pendingTerminals.size()) < settings.maxConcurrentExecutions() && admitted.size() < MAX_RECENT_ASSIGNMENTS
                && engine.get() != null && settings.capability().equals(engine.get().capability());
    }

    @Nullable
    private synchronized ExecutionIdentityDTO currentIdentity() {
        return active.size() == 1 ? active.values().iterator().next().assignment.identity() : null;
    }

    private synchronized WorkerEventDTO event(WorkerEventType type, @Nullable ExecutionAssignmentDTO assignment, @Nullable String message, @Nullable String payload) {
        var capacity = new WorkerCapacityDTO(settings.maxConcurrentExecutions(), occupiedExecutions(), assignment == null ? additionalProfiles : Map.of());
        return new WorkerEventDTO(WorkerCommandDTO.PROTOCOL_VERSION, settings.id(), incarnation, sequence.incrementAndGet(), Instant.now(), type,
                assignment == null ? currentIdentity() : assignment.identity(), ready(), assignment == null ? imageDigest : assignment.imageDigest(), message, payload, capacity,
                assignment == null ? settings.capability() : assignment.capability());
    }

    private synchronized List<ExecutionIdentityDTO> occupiedExecutions() {
        var identities = new ArrayList<ExecutionIdentityDTO>();
        active.values().forEach(value -> identities.add(value.assignment.identity()));
        pendingTerminals.values().forEach(value -> identities.add(value.identity()));
        return identities;
    }

    private boolean publishBestEffort(WorkerEventDTO event) {
        try {
            publisher.publish(event);
            return true;
        }
        catch (RuntimeException failure) {
            log.warn("Worker {} could not publish {} ({})", settings.id(), event.type(), failure.getClass().getSimpleName());
            return false;
        }
    }

    private static String bounded(String message) {
        return message.length() <= 8_192 ? message : message.substring(0, 8_192);
    }

    /** Stops work and attempts final event delivery within the configured shutdown timeout. */
    @Override
    @PreDestroy
    public void close() {
        long deadline = System.nanoTime() + settings.shutdownTimeout().toNanos();
        synchronized (this) {
            if (executor.isShutdown()) {
                return;
            }
            draining = true;
            active.values().forEach(this::cancel);
            executor.shutdown();
            cancellationExecutor.shutdown();
        }
        try {
            if (executor.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS) && deadline - System.nanoTime() > 0) {
                deliveryExecutor.submit(this::flushTerminal);
                deliveryExecutor.shutdown();
                deliveryExecutor.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        finally {
            executor.shutdownNow();
            cancellationExecutor.shutdownNow();
            deliveryExecutor.shutdownNow();
        }
    }
}
