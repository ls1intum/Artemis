package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration;

import java.io.Serial;
import java.io.Serializable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationAccountingState;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationEventDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationFileChangeDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationInputDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationRetainedArtifactsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationStatusDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationUsageDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GenerationMode;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.agent.GenerationFileUpdate;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration.GenerationTokenUsageService.GenerationUsage;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/** Stores the bounded reconnect replay for an exercise generation job. */
final class GenerationJobReplayStore {

    private static final Logger log = LoggerFactory.getLogger(GenerationJobReplayStore.class);

    private static final String JOB_MAP_NAME = "hyperion-exercise-generation-jobs";

    private static final String TRANSCRIPT_MAP_NAME = "hyperion-exercise-generation-transcripts";

    static final String FILE_CHANGE_MAP_NAME = "hyperion-exercise-generation-file-changes";

    private static final String USAGE_MAP_NAME = "hyperion-exercise-generation-usage";

    static final String ARTIFACT_MAP_NAME = "hyperion-exercise-generation-artifacts";

    static final int MAX_RETAINED_EVENTS = 500;

    static final int MAX_RETAINED_FILE_CHANGES = 300;

    /** Defensive cap so a large {@code SPEC.md} cannot grow the retained distributed transcript without bound. */
    static final int MAX_SPEC_DOCUMENT_LENGTH = 20_000;

    private static final String SPEC_DOCUMENT_TRUNCATION_MARKER = "\n\n[... SPEC.md truncated to " + MAX_SPEC_DOCUMENT_LENGTH + " characters for the status API ...]";

    private static final String EVENT_TRUNCATION_MESSAGE_SUFFIX = " earlier progress events are no longer retained.";

    /** Reuses the existing truncation marker to count further dropped events. */
    private static final Pattern EVENT_TRUNCATION_MESSAGE_PATTERN = Pattern.compile("^(\\d+)" + Pattern.quote(EVENT_TRUNCATION_MESSAGE_SUFFIX) + "$");

    private final long terminalReplayTtlSeconds;

    private DistributedMap<String, GenerationJobService.JobInfo> jobMap;

    private final DistributedMap<String, Boolean> cancellationMap;

    private DistributedMap<String, GenerationJobService.JobTranscript> transcriptMap;

    private DistributedMap<String, GenerationJobService.JobFileChangeIndex> fileChangeMap;

    private DistributedMap<String, JobUsage> usageMap;

    private DistributedMap<String, GenerationJobService.JobArtifacts> artifactMap;

    private final Cache<String, Boolean> usageWriteFailures;

    private final DistributedDataProvider distributedDataProvider;

    GenerationJobReplayStore(DistributedDataProvider distributedDataProvider, Duration terminalReplayTtl) {
        this(distributedDataProvider, terminalReplayTtl, terminalReplayTtl);
    }

    GenerationJobReplayStore(DistributedDataProvider distributedDataProvider, Duration terminalReplayTtl, Duration maxJobDuration) {
        this(distributedDataProvider, terminalReplayTtl, maxJobDuration, distributedDataProvider.getExpiringMap(GenerationJobService.CANCEL_MAP_NAME, maxJobDuration));
    }

    GenerationJobReplayStore(DistributedDataProvider distributedDataProvider, Duration terminalReplayTtl, Duration maxJobDuration,
            DistributedMap<String, Boolean> cancellationMap) {
        if (terminalReplayTtl == null || terminalReplayTtl.isZero() || terminalReplayTtl.isNegative()) {
            throw new IllegalArgumentException("artemis.hyperion.generation.terminal-replay-ttl must be positive");
        }
        if (maxJobDuration == null || maxJobDuration.isZero() || maxJobDuration.isNegative()) {
            throw new IllegalArgumentException("The maximum generation duration must be positive");
        }
        // Resolve maps lazily: the distributed provider need not be ready during bean construction.
        this.distributedDataProvider = distributedDataProvider;
        this.cancellationMap = cancellationMap;
        this.terminalReplayTtlSeconds = terminalReplayTtl.toSeconds();
        // Keep a failed write visible through the longest run and its retained usage lifetime; never evict it while that account can still be sealed as complete.
        usageWriteFailures = Caffeine.newBuilder().expireAfterWrite(maxJobDuration.plus(terminalReplayTtl).plus(terminalReplayTtl)).build();
    }

    private DistributedMap<String, GenerationJobService.JobInfo> jobMap() {
        if (jobMap == null) {
            jobMap = distributedDataProvider.getMap(JOB_MAP_NAME);
        }
        return jobMap;
    }

    private DistributedMap<String, GenerationJobService.JobTranscript> transcriptMap() {
        if (transcriptMap == null) {
            transcriptMap = distributedDataProvider.getExpiringMap(TRANSCRIPT_MAP_NAME, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
        return transcriptMap;
    }

    private DistributedMap<String, GenerationJobService.JobFileChangeIndex> fileChangeMap() {
        if (fileChangeMap == null) {
            fileChangeMap = distributedDataProvider.getExpiringMap(FILE_CHANGE_MAP_NAME, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
        return fileChangeMap;
    }

    private DistributedMap<String, GenerationJobService.JobArtifacts> artifactMap() {
        if (artifactMap == null) {
            artifactMap = distributedDataProvider.getExpiringMap(ARTIFACT_MAP_NAME, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
        return artifactMap;
    }

    private DistributedMap<String, JobUsage> usageMap() {
        if (usageMap == null) {
            usageMap = distributedDataProvider.getExpiringMap(USAGE_MAP_NAME, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
        return usageMap;
    }

    StartedReplay initializeStart(long exerciseId, String jobId, String userLogin, GenerationMode mode, @Nullable String effortProfile) {
        return initializeStart(exerciseId, jobId, userLogin, mode, effortProfile, null);
    }

    StartedReplay initializeStart(long exerciseId, String jobId, String userLogin, GenerationMode mode, @Nullable String effortProfile,
            @Nullable ExerciseGenerationInputDTO input) {
        return initializeStart(exerciseId, jobId, userLogin, mode, effortProfile, input, _ -> {
        });
    }

    StartedReplay initializeStart(long exerciseId, String jobId, String userLogin, GenerationMode mode, @Nullable String effortProfile, @Nullable ExerciseGenerationInputDTO input,
            Consumer<StartedReplay> registerRollback) {
        String key = key(exerciseId);
        jobMap().lock(key);
        try {
            GenerationJobService.JobTranscript previousTranscript = transcriptMap().get(key);
            GenerationJobService.JobFileChangeIndex previousFileChanges = fileChangeMap().get(key);
            GenerationJobService.JobTranscript currentTranscript = new GenerationJobService.JobTranscript(jobId, userLogin, exerciseId, mode, new ArrayList<>(), false, null,
                    effortProfile, input);
            GenerationJobService.JobFileChangeIndex currentFileChanges = new GenerationJobService.JobFileChangeIndex(jobId, userLogin, new ArrayList<>());
            StartedReplay replay = new StartedReplay(currentTranscript, currentFileChanges, previousTranscript, previousFileChanges, currentArtifacts(key));
            registerRollback.accept(replay);
            try {
                transcriptMap().put(key, currentTranscript);
                fileChangeMap().put(key, currentFileChanges);
                // A new run replaces the exercise's previous retained candidate.
                artifactMap().remove(key);
                artifactMap().remove(liveKey(key));
                writeUsage(jobId, JobUsage.empty());
            }
            catch (RuntimeException e) {
                usageMap().remove(jobId);
                restoreReplayIfStillCurrent(key, replay);
                throw e;
            }
            return replay;
        }
        finally {
            jobMap().unlock(key);
        }
    }

    void restoreUnpublishedStart(long exerciseId, StartedReplay replay) {
        String key = key(exerciseId);
        jobMap().lock(key);
        try {
            String jobId = replay.currentTranscript().jobId();
            usageMap().remove(jobId);
            usageWriteFailures.invalidate(jobId);
            restoreReplayIfStillCurrent(key, replay);
        }
        finally {
            jobMap().unlock(key);
        }
    }

    /** Adds durably recorded provider usage to the fail-soft transient aggregate. A missing accumulator is recreated as permanently incomplete. */
    void recordUsage(String jobId, GenerationUsage request) {
        recordIntoUsage(jobId, usage -> usage.add(request));
    }

    void recordToolCalls(String jobId, long count) {
        if (count < 0) {
            throw new IllegalArgumentException("Tool call count cannot be negative");
        }
        recordIntoUsage(jobId, usage -> usage.addToolCalls(count));
    }

    void recordAgentTurn(String jobId) {
        recordIntoUsage(jobId, JobUsage::addAgentTurn);
    }

    void recordAttempt(String jobId) {
        recordIntoUsage(jobId, JobUsage::addAttempt);
    }

    /** Marks this run's accounting permanently incomplete after an admitted provider attempt whose usage could not be proved. Sticky: no later seal can undo it. */
    void markUsageIncomplete(String jobId) {
        usageWriteFailures.put(jobId, true);
        if (transitionUsage(jobId, JobUsage::markIncomplete)) {
            usageWriteFailures.invalidate(jobId);
        }
    }

    /** Seals a pending account only after the caller can prove that no further provider call can add usage. */
    void sealUsage(String jobId) {
        if (usageWriteFailures.getIfPresent(jobId) != null) {
            markUsageIncomplete(jobId);
        }
        else {
            transitionUsage(jobId, JobUsage::seal);
        }
    }

    /** Freezes this run's accounting as permanently incomplete, for a worker that stops without ever proving that its provider spend was fully recorded. */
    void sealUsageIncomplete(String jobId) {
        markUsageIncomplete(jobId);
    }

    /** Reads usage and completeness together. Missing or unreadable evidence is permanently incomplete, never pending. */
    UsageSnapshot usageSnapshot(String jobId) {
        try {
            JobUsage usage = usageMap().get(jobId);
            if (usage == null) {
                return UsageSnapshot.EVIDENCE_GONE;
            }
            ExerciseGenerationAccountingState state = usageWriteFailures.getIfPresent(jobId) != null ? ExerciseGenerationAccountingState.INCOMPLETE : usage.accountingState();
            return new UsageSnapshot(usage.toDTO(), state);
        }
        catch (RuntimeException exception) {
            log.warn("Could not read exercise generation usage for job {}; reporting the account as incomplete", jobId, exception);
            return UsageSnapshot.EVIDENCE_GONE;
        }
    }

    private void recordIntoUsage(String jobId, UnaryOperator<JobUsage> record) {
        DistributedMap<String, JobUsage> map = null;
        boolean locked = false;
        try {
            map = usageMap();
            map.lock(jobId);
            locked = true;
            JobUsage current = map.get(jobId);
            if (current == null) {
                log.warn("Opening an unaccounted usage accumulator for exercise generation job {}: no accumulator was retained for it, so its aggregate cannot become a complete "
                        + "account of the run. The durable per-call token usage records are unaffected.", jobId);
                current = JobUsage.unaccounted();
            }
            map.put(jobId, record.apply(current), Duration.ofSeconds(terminalReplayTtlSeconds));
        }
        catch (RuntimeException exception) {
            usageWriteFailures.put(jobId, true);
            log.warn("Could not update transient exercise generation usage for job {}; the durable per-call usage record is unaffected", jobId, exception);
        }
        finally {
            unlockUsage(map, jobId, locked);
        }
    }

    /** Applies a completeness transition without inventing missing evidence. */
    private boolean transitionUsage(String jobId, UnaryOperator<JobUsage> transition) {
        DistributedMap<String, JobUsage> map = null;
        boolean locked = false;
        try {
            map = usageMap();
            map.lock(jobId);
            locked = true;
            JobUsage current = map.get(jobId);
            if (current == null) {
                log.debug("Skipped a usage completeness transition for exercise generation job {}: no accumulator is retained, so it already reads as incomplete", jobId);
                return false;
            }
            map.put(jobId, transition.apply(current), Duration.ofSeconds(terminalReplayTtlSeconds));
            return true;
        }
        catch (RuntimeException exception) {
            log.warn("Could not transition transient exercise generation usage for job {}", jobId, exception);
            return false;
        }
        finally {
            unlockUsage(map, jobId, locked);
        }
    }

    private static void unlockUsage(@Nullable DistributedMap<String, JobUsage> map, String jobId, boolean locked) {
        if (!locked || map == null) {
            return;
        }
        try {
            map.unlock(jobId);
        }
        catch (RuntimeException exception) {
            log.warn("Could not unlock transient exercise generation usage for job {}", jobId, exception);
        }
    }

    /** Applies the retention bound on every write, including runs whose worker never reaches normal cleanup. */
    private void writeUsage(String jobId, JobUsage usage) {
        usageMap().put(jobId, usage, Duration.ofSeconds(terminalReplayTtlSeconds));
    }

    private void restoreReplayIfStillCurrent(String key, StartedReplay replay) {
        // A rejected start restores its predecessor, but must never repopulate a slot after another run replaced its transcript.
        boolean restoreArtifacts = replay.previousArtifacts() != null
                && (replay.currentTranscript().equals(transcriptMap().get(key)) || isActiveJob(key, replay.currentTranscript().jobId()));
        restoreTranscriptIfStillCurrent(key, replay.currentTranscript(), replay.previousTranscript());
        restoreFileChangesIfStillCurrent(key, replay.currentFileChanges(), replay.previousFileChanges());
        if (restoreArtifacts) {
            artifactMap().putIfAbsent(key, replay.previousArtifacts(), Duration.ofSeconds(terminalReplayTtlSeconds));
        }
    }

    private void restoreTranscriptIfStillCurrent(String key, GenerationJobService.JobTranscript current, GenerationJobService.@Nullable JobTranscript previous) {
        if (!current.equals(transcriptMap().get(key))) {
            return;
        }
        if (previous == null) {
            transcriptMap().remove(key, current);
        }
        else {
            transcriptMap().put(key, previous, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
    }

    private void restoreFileChangesIfStillCurrent(String key, GenerationJobService.JobFileChangeIndex current, GenerationJobService.@Nullable JobFileChangeIndex previous) {
        if (!current.equals(fileChangeMap().get(key))) {
            return;
        }
        if (previous == null) {
            fileChangeMap().remove(key, current);
        }
        else {
            fileChangeMap().put(key, previous, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
    }

    /** Appends a bounded event for the active job. Worker terminal events seal usage under the same lock before publication. */
    boolean recordEvent(long exerciseId, String jobId, ExerciseGenerationEventDTO event, boolean terminal) {
        String key = key(exerciseId);
        jobMap().lock(key);
        try {
            if (!isActiveJob(key, jobId)) {
                return false;
            }
            GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
            if (transcript == null || !transcript.jobId().equals(jobId) || transcript.done()) {
                return false;
            }
            List<ExerciseGenerationEventDTO> events = appendBounded(transcript.events(), event);
            if (terminal) {
                sealUsage(jobId);
            }
            transcriptMap().put(key, transcript.withEvents(events, terminal || transcript.done(), transcript.specDocument()));
            return true;
        }
        finally {
            jobMap().unlock(key);
        }
    }

    /**
     * Appends within the retention bound and keeps one updated marker for dropped events.
     * <p>
     * Eviction is not plain FIFO. The agent loop emits roughly one line per turn plus one before every provider call, so a long run overflows this bound with ordinary progress
     * prose; dropping oldest-first would take the run's phase ladder and repair-round bookkeeping with it and leave a replay that cannot say where the run has been. Structural
     * events — anything carrying a {@link ExerciseGenerationEventDTO#phase()} or a {@link ExerciseGenerationEventDTO#repairRound()}, and every non-{@code PROGRESS} event — are
     * therefore kept while any plain progress line older than them remains. The bound itself is unconditional: when only structural events are left, the oldest of those goes.
     */
    private static List<ExerciseGenerationEventDTO> appendBounded(List<ExerciseGenerationEventDTO> existing, ExerciseGenerationEventDTO event) {
        List<ExerciseGenerationEventDTO> events = new ArrayList<>(existing);
        events.add(event);
        if (events.size() <= MAX_RETAINED_EVENTS) {
            return events;
        }
        // Index 0 is the run's opening event, kept so the replay always starts somewhere meaningful; index 1 is the marker's reserved slot from the first drop onwards.
        long dropped = retainedDropCount(events);
        if (dropped == 0) {
            // First overflow: the marker claims index 1. A plain progress line there is simply dropped into it; a structural event is shifted out of the way instead, and the
            // eviction below then takes an evictable event. The count is corrected once the rest of the overflow has been removed.
            if (isEvictable(events.get(1))) {
                dropped = 1;
                events.set(1, truncationMarker(dropped));
            }
            else {
                events.add(1, truncationMarker(0));
            }
        }
        while (events.size() > MAX_RETAINED_EVENTS) {
            events.remove(firstEvictableIndex(events));
            dropped++;
        }
        events.set(1, truncationMarker(dropped));
        return events;
    }

    /** Whether an event is an ordinary progress line, which the replay can lose without losing the shape of the run. */
    private static boolean isEvictable(ExerciseGenerationEventDTO event) {
        return event.type() == ExerciseGenerationEventDTO.Type.PROGRESS && event.phase() == null && event.repairRound() == null;
    }

    /** The oldest evictable event after the reserved marker slot, or the oldest event at all when every retained event is structural. */
    private static int firstEvictableIndex(List<ExerciseGenerationEventDTO> events) {
        for (int index = 2; index < events.size(); index++) {
            if (isEvictable(events.get(index))) {
                return index;
            }
        }
        return 2;
    }

    private static long retainedDropCount(List<ExerciseGenerationEventDTO> events) {
        if (events.size() < 2) {
            return 0;
        }
        ExerciseGenerationEventDTO candidate = events.get(1);
        if (candidate.type() != ExerciseGenerationEventDTO.Type.PROGRESS || candidate.message() == null) {
            return 0;
        }
        Matcher matcher = EVENT_TRUNCATION_MESSAGE_PATTERN.matcher(candidate.message());
        return matcher.matches() ? Long.parseLong(matcher.group(1)) : 0;
    }

    private static ExerciseGenerationEventDTO truncationMarker(long droppedEvents) {
        return ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.PROGRESS, droppedEvents + EVENT_TRUNCATION_MESSAGE_SUFFIX);
    }

    private static String truncateSpecDocument(String specDocument) {
        return specDocument.length() <= MAX_SPEC_DOCUMENT_LENGTH ? specDocument : specDocument.substring(0, MAX_SPEC_DOCUMENT_LENGTH) + SPEC_DOCUMENT_TRUNCATION_MARKER;
    }

    /**
     * Records the gate-approved SPEC.md snapshot on the running job's transcript — the earliest meaningful intermediate result — capped so a large document cannot grow the
     * retained distributed transcript without bound, and dropped when {@code jobId} does not match the retained transcript.
     */
    boolean recordSpecDocument(long exerciseId, String jobId, String specDocument) {
        String key = key(exerciseId);
        jobMap().lock(key);
        try {
            return recordSpecDocumentWhileLocked(key, jobId, specDocument);
        }
        finally {
            jobMap().unlock(key);
        }
    }

    private boolean recordSpecDocumentWhileLocked(String key, String jobId, String specDocument) {
        if (!isActiveJob(key, jobId)) {
            return false;
        }
        GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
        if (transcript == null || !transcript.jobId().equals(jobId) || transcript.done()) {
            return false;
        }
        transcriptMap().put(key, transcript.withEvents(transcript.events(), transcript.done(), truncateSpecDocument(specDocument)));
        return true;
    }

    /** Records the latest lightweight change per path for reconnect replay; dropped when {@code jobId} does not match the retained store (a stale or older run). */
    boolean recordFileUpdate(long exerciseId, String jobId, GenerationFileUpdate update) {
        ExerciseGenerationFileChangeDTO fileChange = update.change();
        String key = key(exerciseId);
        jobMap().lock(key);
        try {
            GenerationJobService.JobFileChangeIndex index = fileChangeMap().get(key);
            if (index == null || !index.jobId().equals(jobId) || !isActiveJob(key, jobId) || Boolean.TRUE.equals(cancellationMap.get(jobId))) {
                return false;
            }
            List<ExerciseGenerationFileChangeDTO> changes = new ArrayList<>(index.changes());
            int existingIndex = -1;
            for (int i = 0; i < changes.size(); i++) {
                if (changes.get(i).path().equals(fileChange.path())) {
                    existingIndex = i;
                    break;
                }
            }
            if (existingIndex >= 0) {
                changes.set(existingIndex, fileChange);
            }
            else {
                changes.add(fileChange);
                while (changes.size() > MAX_RETAINED_FILE_CHANGES) {
                    changes.removeFirst();
                }
            }
            fileChangeMap().put(key, new GenerationJobService.JobFileChangeIndex(index.jobId(), index.userLogin(), changes));
            // The worker sends only the approved design with content. Publish it on the status transcript while the run is still active.
            if ("SPEC.md".equals(fileChange.path()) && !ExerciseGenerationFileChangeDTO.ACTION_DELETE.equals(fileChange.action()) && update.content() != null
                    && !update.content().isBlank()) {
                recordSpecDocumentWhileLocked(key, jobId, update.content());
            }
            GenerationJobService.JobArtifacts checkpoint = artifactMap().get(key);
            // Continue to report live activity, but never mix the agent's in-progress repair with the last verified draft.
            if (checkpoint != null && checkpoint.jobId().equals(jobId)) {
                return true;
            }
            String liveKey = liveKey(key);
            GenerationJobService.JobArtifacts existing = artifactMap().get(liveKey);
            ExerciseGenerationRetainedArtifactsDTO snapshot = RetainedArtifacts.withFileUpdate(jobId,
                    existing != null && existing.jobId().equals(jobId) ? existing.artifacts() : null, fileChange, update.content());
            if (!snapshot.isEmpty()) {
                artifactMap().put(liveKey, new GenerationJobService.JobArtifacts(jobId, index.userLogin(), snapshot), Duration.ofSeconds(terminalReplayTtlSeconds));
            }
            else if (existing != null && existing.jobId().equals(jobId)) {
                artifactMap().remove(liveKey);
            }
            return true;
        }
        finally {
            jobMap().unlock(key);
        }
    }

    boolean recordFileChange(long exerciseId, String jobId, ExerciseGenerationFileChangeDTO change) {
        return recordFileUpdate(exerciseId, jobId, new GenerationFileUpdate(change, null));
    }

    /** Returns detailed replay to the owner and a sanitized status to other authorized callers. */
    Optional<ExerciseGenerationStatusDTO> getStatus(User user, ProgrammingExercise exercise) {
        return readStatus(user, exercise).map(this::withOwnerUsage);
    }

    /** Non-owners receive no usage; reading owner usage does not seal an unfinished account. */
    private ExerciseGenerationStatusDTO withOwnerUsage(ExerciseGenerationStatusDTO status) {
        if (!status.ownedByCaller()) {
            return status.withUsage(null, ExerciseGenerationAccountingState.INCOMPLETE);
        }
        UsageSnapshot snapshot = usageSnapshot(status.jobId());
        return status.withUsage(snapshot.usage(), snapshot.accountingState());
    }

    private Optional<ExerciseGenerationStatusDTO> readStatus(User user, ProgrammingExercise exercise) {
        String key = key(exercise.getId());
        jobMap().lock(key);
        try {
            GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
            GenerationJobService.JobInfo active = jobMap().get(key);
            if (active != null && !GenerationJobService.isGenerationJob(active)) {
                active = null;
            }
            if (active != null) {
                boolean ownedByCaller = active.userLogin().equals(user.getLogin());
                GenerationMode mode = transcript != null && transcript.jobId().equals(active.jobId()) ? transcript.mode() : null;
                if (!ownedByCaller && transcript != null && transcript.jobId().equals(active.jobId()) && transcript.done()) {
                    ExerciseGenerationEventDTO terminal = terminalOutcome(transcript);
                    return terminal == null ? Optional.empty()
                            : Optional.of(
                                    new ExerciseGenerationStatusDTO(transcript.jobId(), false, transcript.mode(), List.of(terminal), List.of(), false, null, null, false, false));
                }
                if (!ownedByCaller || transcript == null || !transcript.jobId().equals(active.jobId()) || !transcript.userLogin().equals(user.getLogin())) {
                    return Optional.of(new ExerciseGenerationStatusDTO(active.jobId(), true, mode, List.of(), List.of(), false, null, null, ownedByCaller,
                            ownedByCaller && active.cancellable()));
                }
                return Optional.of(new ExerciseGenerationStatusDTO(transcript.jobId(), !transcript.done(), transcript.mode(), transcript.events(),
                        latestFileChangesFor(key, transcript.jobId()), false, null, null, true, !transcript.done() && active.cancellable(), transcript.specDocument())
                        .withInput(transcript.input()).withEffortProfile(transcript.effortProfile()).withArtifactsRetained(hasRetainedArtifacts(key, transcript.jobId(), user)));
            }
            if (transcript == null) {
                return Optional.empty();
            }
            if (!transcript.userLogin().equals(user.getLogin())) {
                ExerciseGenerationEventDTO terminal = terminalOutcome(transcript);
                if (terminal == null) {
                    return Optional.empty();
                }
                return Optional.of(new ExerciseGenerationStatusDTO(transcript.jobId(), false, transcript.mode(), List.of(terminal), List.of(), false, null, null, false, false));
            }
            // Owner-only, like the usage aggregate: which configuration ran is part of the account a caller is asked to review, and a sanitized view carries none of it.
            return Optional.of(new ExerciseGenerationStatusDTO(transcript.jobId(), false, transcript.mode(), transcript.events(), latestFileChangesFor(key, transcript.jobId()),
                    false, null, null, true, false, transcript.specDocument()).withInput(transcript.input()).withEffortProfile(transcript.effortProfile())
                    .withArtifactsRetained(hasRetainedArtifacts(key, transcript.jobId(), user)));
        }
        finally {
            jobMap().unlock(key);
        }
    }

    /**
     * Whether this run actually retained a candidate the caller may read back. Read from the retained snapshot rather than remembered from when the run ended, so the
     * status can never promise work that the retention bounds dropped, that a newer run superseded, or whose TTL has since expired.
     */
    private boolean hasRetainedArtifacts(String key, String jobId, User user) {
        GenerationJobService.JobArtifacts retained = currentArtifacts(key);
        return retained != null && retained.jobId().equals(jobId) && retained.userLogin().equals(user.getLogin()) && !retained.artifacts().isEmpty();
    }

    /** Removes a matching completed run's replay after its live changes were undone. */
    void discardRetainedRun(long exerciseId, String jobId) {
        String key = key(exerciseId);
        jobMap().lock(key);
        try {
            GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
            if (transcript != null && transcript.jobId().equals(jobId)) {
                transcriptMap().remove(key, transcript);
            }
            GenerationJobService.JobFileChangeIndex index = fileChangeMap().get(key);
            if (index != null && index.jobId().equals(jobId)) {
                fileChangeMap().remove(key, index);
            }
            for (String slot : List.of(key, liveKey(key))) {
                GenerationJobService.JobArtifacts retained = artifactMap().get(slot);
                if (retained != null && retained.jobId().equals(jobId)) {
                    // The exercise lock covers every writer. A snapshot from an older build can have a different serialized
                    // shape, so comparing re-encoded bytes here would leave it readable after undo.
                    artifactMap().remove(slot);
                }
            }
            usageMap().remove(jobId);
            usageWriteFailures.invalidate(jobId);
        }
        finally {
            jobMap().unlock(key);
        }
    }

    @Nullable
    CancellationReplayState cancellationReplayState(GenerationJobService.JobInfo job) {
        String key = key(job.exerciseId());
        GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
        if (transcript == null || !transcript.jobId().equals(job.jobId())) {
            return null;
        }
        return new CancellationReplayState(transcript.userLogin(), transcript.done());
    }

    @Nullable
    ExerciseGenerationEventDTO appendCancellation(GenerationJobService.JobInfo job, String message) {
        String key = key(job.exerciseId());
        GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
        if (transcript == null || !transcript.jobId().equals(job.jobId()) || transcript.done()) {
            return null;
        }
        ExerciseGenerationEventDTO cancellationEvent = ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.CANCELLED, message)
                .withTerminationReason(ExerciseGenerationEventDTO.TerminationReason.CANCELLED);
        // Deliberately does not seal the accounting: cancellation is recorded by another thread while the worker is still winding down, so further provider usage can still be
        // recorded against this job. The worker seals when it can prove otherwise, and until then the state stays PENDING rather than claiming a total it does not have.
        List<ExerciseGenerationEventDTO> events = appendBounded(transcript.events(), cancellationEvent);
        transcriptMap().put(key, transcript.withEvents(events, true, transcript.specDocument()));
        return cancellationEvent;
    }

    /** Seals a terminal worker's account; a worker without a terminal transcript is incomplete. */
    void sealUsageOnWorkerExit(long exerciseId, String jobId) {
        String key = key(exerciseId);
        jobMap().lock(key);
        try {
            GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
            if (transcript != null && transcript.jobId().equals(jobId) && transcript.done()) {
                sealUsage(jobId);
            }
            else {
                sealUsageIncomplete(jobId);
            }
        }
        finally {
            jobMap().unlock(key);
        }
    }

    /** Retains the current run's candidate with the terminal replay TTL, without allowing a superseded worker to replace it. */
    boolean retainArtifacts(long exerciseId, String jobId, String userLogin, ExerciseGenerationRetainedArtifactsDTO artifacts) {
        if (artifacts.isEmpty()) {
            return false;
        }
        String key = key(exerciseId);
        jobMap().lock(key);
        try {
            // Require matching evidence: an absent/expired transcript must not let a superseded worker repopulate the slot.
            GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
            GenerationJobService.JobInfo activeJob = jobMap().get(key);
            boolean currentRun = transcript != null && transcript.jobId().equals(jobId) || activeJob != null && activeJob.jobId().equals(jobId);
            if (!currentRun) {
                return false;
            }
            artifactMap().put(key, new GenerationJobService.JobArtifacts(jobId, userLogin, artifacts), Duration.ofSeconds(terminalReplayTtlSeconds));
            artifactMap().remove(liveKey(key));
            return true;
        }
        finally {
            jobMap().unlock(key);
        }
    }

    // Keep in-progress edits separate from the retained draft without changing the distributed JobArtifacts record.
    private static String liveKey(String key) {
        return "live:" + key;
    }

    private GenerationJobService.@Nullable JobArtifacts currentArtifacts(String key) {
        GenerationJobService.JobArtifacts retained = artifactMap().get(key);
        return retained != null ? retained : artifactMap().get(liveKey(key));
    }

    /** Returns the retained candidate only to the run's owner; other callers receive no artifact content. */
    Optional<ExerciseGenerationRetainedArtifactsDTO> getRetainedArtifacts(User user, ProgrammingExercise exercise) {
        GenerationJobService.JobArtifacts retained = currentArtifacts(key(exercise.getId()));
        if (retained == null || !retained.userLogin().equals(user.getLogin())) {
            return Optional.empty();
        }
        return Optional.of(retained.artifacts());
    }

    void retainAfterJobCleared(long exerciseId, String jobId) {
        String key = key(exerciseId);
        GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
        if (transcript != null && transcript.jobId().equals(jobId)) {
            GenerationJobService.JobTranscript retainedTranscript = transcript.done() ? transcript : transcript.withEvents(transcript.events(), true, transcript.specDocument());
            transcriptMap().put(key, retainedTranscript, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
        retainFileChangesForTerminalReplay(key, jobId);
        if (usageMap().containsKey(jobId)) {
            usageMap().refreshTimeToLive(jobId, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
    }

    @Nullable
    ExerciseGenerationEventDTO terminalizeStoppedJob(GenerationJobService.JobInfo job, String message, ExerciseGenerationEventDTO.TerminationReason terminationReason) {
        String key = key(job.exerciseId());
        GenerationJobService.JobTranscript transcript = transcriptMap().get(key);
        if (transcript != null && transcript.jobId().equals(job.jobId()) && !transcript.done()) {
            ExerciseGenerationEventDTO terminalEvent = job.cancellable()
                    ? ExerciseGenerationEventDTO.of(ExerciseGenerationEventDTO.Type.ERROR, message).withTerminationReason(terminationReason)
                    : ExerciseGenerationEventDTO.done(message, ExerciseGenerationEventDTO.CompletionStatus.PARTIAL, null, true).withTerminationReason(terminationReason);
            List<ExerciseGenerationEventDTO> events = appendBounded(transcript.events(), terminalEvent);
            transcriptMap().put(key, transcript.withEvents(events, true, transcript.specDocument()));
            return terminalEvent;
        }
        return null;
    }

    private boolean isActiveJob(String key, String jobId) {
        GenerationJobService.JobInfo job = jobMap().get(key);
        return job != null && job.jobId().equals(jobId);
    }

    @Nullable
    private ExerciseGenerationEventDTO terminalOutcome(GenerationJobService.JobTranscript transcript) {
        for (int index = transcript.events().size() - 1; index >= 0; index--) {
            ExerciseGenerationEventDTO event = transcript.events().get(index);
            if (event.type() == ExerciseGenerationEventDTO.Type.DONE || event.type() == ExerciseGenerationEventDTO.Type.CANCELLED
                    || event.type() == ExerciseGenerationEventDTO.Type.ERROR) {
                return event;
            }
        }
        return null;
    }

    private List<ExerciseGenerationFileChangeDTO> latestFileChangesFor(String key, String jobId) {
        GenerationJobService.JobFileChangeIndex index = fileChangeMap().get(key);
        if (index == null || !index.jobId().equals(jobId)) {
            return List.of();
        }
        return index.changes();
    }

    private void retainFileChangesForTerminalReplay(String key, String jobId) {
        GenerationJobService.JobFileChangeIndex fileChangeIndex = fileChangeMap().get(key);
        if (fileChangeIndex != null && fileChangeIndex.jobId().equals(jobId)) {
            fileChangeMap().refreshTimeToLive(key, Duration.ofSeconds(terminalReplayTtlSeconds));
        }
    }

    private static String key(long exerciseId) {
        return String.valueOf(exerciseId);
    }

    record StartedReplay(GenerationJobService.JobTranscript currentTranscript, GenerationJobService.JobFileChangeIndex currentFileChanges,
            GenerationJobService.@Nullable JobTranscript previousTranscript, GenerationJobService.@Nullable JobFileChangeIndex previousFileChanges,
            GenerationJobService.@Nullable JobArtifacts previousArtifacts) {
    }

    record CancellationReplayState(String userLogin, boolean done) {
    }

    /** The run's aggregate usage together with how complete that aggregate is, always read as one pair. */
    record UsageSnapshot(@Nullable ExerciseGenerationUsageDTO usage, ExerciseGenerationAccountingState accountingState) {

        static final UsageSnapshot EVIDENCE_GONE = new UsageSnapshot(null, ExerciseGenerationAccountingState.INCOMPLETE);
    }

    /**
     * The per-job usage accumulator. {@code accountingState} is a closed tri-state rather than a pair of booleans so that "not sealed yet" and "will never be complete" cannot be
     * conflated: {@link ExerciseGenerationAccountingState#INCOMPLETE} is absorbing, and only a caller that can prove no further provider call is possible may seal.
     */
    private record JobUsage(long modelCalls, long toolCalls, long agentTurns, long attempts, long inputTokens, long outputTokens, long cachedInputTokens,
            boolean cachedInputTokensComplete, double costUsd, boolean costUsdComplete, List<String> models, List<String> providerRequestIds, boolean providerRequestIdsComplete,
            ExerciseGenerationAccountingState accountingState) implements Serializable {

        @Serial
        private static final long serialVersionUID = 2L;

        static JobUsage empty() {
            return new JobUsage(0, 0, 0, 0, 0, 0, 0, true, 0, true, List.of(), List.of(), true, ExerciseGenerationAccountingState.PENDING);
        }

        /** Starts an accumulator after evidence was lost, so no later seal can make it complete. */
        static JobUsage unaccounted() {
            return empty().markIncomplete();
        }

        /** Recorded usage reopens a sealed account: more spend arrived than the seal claimed. An account already known to be incomplete stays incomplete. */
        private ExerciseGenerationAccountingState afterRecordedUsage() {
            return accountingState == ExerciseGenerationAccountingState.INCOMPLETE ? accountingState : ExerciseGenerationAccountingState.PENDING;
        }

        JobUsage add(GenerationUsage request) {
            long cached = request.numCachedInputTokens() == null ? 0 : request.numCachedInputTokens();
            double cost = request.costUsd();
            LinkedHashSet<String> nextModels = new LinkedHashSet<>(models);
            if (request.model() != null && !request.model().isBlank()) {
                nextModels.add(request.model());
            }
            LinkedHashSet<String> nextProviderRequestIds = new LinkedHashSet<>(providerRequestIds);
            boolean hasProviderRequestId = request.providerRequestId() != null && !request.providerRequestId().isBlank();
            if (hasProviderRequestId) {
                nextProviderRequestIds.add(request.providerRequestId());
            }
            return new JobUsage(modelCalls + 1, toolCalls, agentTurns, attempts, inputTokens + request.numInputTokens(), outputTokens + request.numOutputTokens(),
                    cachedInputTokens + cached, cachedInputTokensComplete && request.numCachedInputTokens() != null, costUsd + cost, costUsdComplete && request.costUsdComplete(),
                    List.copyOf(nextModels), List.copyOf(nextProviderRequestIds), providerRequestIdsComplete && hasProviderRequestId, afterRecordedUsage());
        }

        JobUsage addToolCalls(long count) {
            return new JobUsage(modelCalls, toolCalls + count, agentTurns, attempts, inputTokens, outputTokens, cachedInputTokens, cachedInputTokensComplete, costUsd,
                    costUsdComplete, models, providerRequestIds, providerRequestIdsComplete, afterRecordedUsage());
        }

        JobUsage addAgentTurn() {
            return new JobUsage(modelCalls, toolCalls, agentTurns + 1, attempts, inputTokens, outputTokens, cachedInputTokens, cachedInputTokensComplete, costUsd, costUsdComplete,
                    models, providerRequestIds, providerRequestIdsComplete, afterRecordedUsage());
        }

        JobUsage addAttempt() {
            return new JobUsage(modelCalls, toolCalls, agentTurns, attempts + 1, inputTokens, outputTokens, cachedInputTokens, cachedInputTokensComplete, costUsd, costUsdComplete,
                    models, providerRequestIds, providerRequestIdsComplete, afterRecordedUsage());
        }

        JobUsage markIncomplete() {
            return withAccountingState(ExerciseGenerationAccountingState.INCOMPLETE);
        }

        JobUsage seal() {
            return accountingState == ExerciseGenerationAccountingState.PENDING ? withAccountingState(ExerciseGenerationAccountingState.COMPLETE) : this;
        }

        private JobUsage withAccountingState(ExerciseGenerationAccountingState nextState) {
            return new JobUsage(modelCalls, toolCalls, agentTurns, attempts, inputTokens, outputTokens, cachedInputTokens, cachedInputTokensComplete, costUsd, costUsdComplete,
                    models, providerRequestIds, providerRequestIdsComplete, nextState);
        }

        ExerciseGenerationUsageDTO toDTO() {
            return new ExerciseGenerationUsageDTO(modelCalls, toolCalls, agentTurns, attempts, inputTokens, outputTokens, cachedInputTokens, cachedInputTokensComplete, costUsd,
                    costUsdComplete, models, providerRequestIds, providerRequestIdsComplete);
        }
    }
}
