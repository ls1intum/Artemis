package de.tum.cit.aet.artemis.aiworker.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.aiworker.api.WorkerMessageCodecApi;
import de.tum.cit.aet.artemis.aiworker.config.AiWorkerProperties;
import de.tum.cit.aet.artemis.aiworker.domain.WorkerEventType;
import de.tum.cit.aet.artemis.aiworker.domain.WorkerState;
import de.tum.cit.aet.artemis.aiworker.dto.ExecutionClaimDTO;
import de.tum.cit.aet.artemis.aiworker.dto.ExecutionIdentityDTO;
import de.tum.cit.aet.artemis.aiworker.dto.WorkerCapacityDTO;
import de.tum.cit.aet.artemis.aiworker.dto.WorkerCommandDTO;
import de.tum.cit.aet.artemis.aiworker.dto.WorkerEventDTO;
import de.tum.cit.aet.artemis.aiworker.dto.WorkloadCapabilityDTO;
import de.tum.cit.aet.artemis.aiworker.service.messaging.WorkerTransport;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;

class WorkerRegistryServiceTest {

    private final LocalDataProviderService data = new LocalDataProviderService();

    private final AiWorkerProperties properties = new AiWorkerProperties(List.of("worker"), Duration.ofSeconds(30), Duration.ofSeconds(45));

    private final WorkerRegistryService registry = new WorkerRegistryService(properties, new WorkerTransport(data, new WorkerMessageCodecApi()), data);

    private final UUID incarnation = UUID.randomUUID();

    @Test
    void routesOnlyToMatchingToolchainAndFencesChangedIdentity() {
        var python = new WorkloadCapabilityDTO("another-workload", 1, "python-pytest");
        var java = CAPABILITY;
        registry.recordPresence("worker", heartbeat(incarnation, 1, true).withCapability(python));
        assertThat(registry.hasAvailableSlot(java)).isFalse();
        assertThat(registry.hasAvailableSlot(python)).isTrue();
        assertThatThrownBy(() -> registry.claim("java", "resource-1", java)).isInstanceOf(ServiceUnavailableAlertException.class);
        var claim = registry.claim("python", "resource-2", python);
        assertThat(claim.capability()).isEqualTo(python);
        assertThat(registry.renew(claim)).isTrue();
        assertThatThrownBy(() -> registry.recordCompletion(claim, completion(claim, 2, true))).isInstanceOf(IllegalArgumentException.class);
        registry.recordPresence("worker", heartbeat(incarnation, 3, true));
        assertThat(registry.renew(claim)).isFalse();
    }

    @Test
    void profilesShareCapacityButKeepTheirOwnImageThroughCompletionAndRenewal() {
        var java = new WorkloadCapabilityDTO("hyperion-generation", 1, "java-gradle");
        var python = new WorkloadCapabilityDTO("hyperion-generation", 1, "python-pytest");
        String image = "sha256:" + "b".repeat(64);
        var capacity = new WorkerCapacityDTO(2, List.of(), Map.of(python.profile(), image));
        var heartbeat = heartbeat(incarnation, 1, true).withCapability(java).withCapacity(capacity);
        var codec = new WorkerMessageCodecApi();
        registry.recordPresence("worker", codec.decodeEvent(codec.encode(heartbeat)));
        assertThat(registry.hasAvailableSlot(new WorkloadCapabilityDTO("other", 1, python.profile()))).isFalse();
        assertThat(registry.hasAvailableSlot(new WorkloadCapabilityDTO(java.workload(), 2, python.profile()))).isFalse();
        var pythonClaim = registry.claim("python", "resource-1", python);
        var javaClaim = registry.claim("java", "resource-2", java);
        assertThat(pythonClaim.imageDigest()).isEqualTo(image);
        assertThat(javaClaim.imageDigest()).isEqualTo(heartbeat.imageDigest());
        assertThat(javaClaim.identity().slot()).isNotEqualTo(pythonClaim.identity().slot());
        assertThat(registry.hasAvailableSlot(java)).isFalse();
        assertThat(registry.hasAvailableSlot(python)).isFalse();
        assertThat(registry.renew(pythonClaim)).isTrue();

        var completed = event(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 2, Instant.now(), WorkerEventType.CANCELLED, pythonClaim.identity(), true, image, null,
                null, null).withCapability(python).withCapacity(new WorkerCapacityDTO(2, List.of(javaClaim.identity())));
        registry.recordCompletion(pythonClaim, completed);
        registry.release(pythonClaim);
        assertThat(registry.renew(javaClaim)).isTrue();
        assertThat(registry.hasAvailableSlot(java)).isTrue();
        var next = registry.claim("next", "resource-3", python);
        assertThat(next.imageDigest()).isEqualTo(image);
        registry.recordPresence("worker", heartbeat(incarnation, 3, true).withCapability(java).withCapacity(new WorkerCapacityDTO(2, List.of(javaClaim.identity()))));
        assertThat(registry.renew(next)).isFalse();
        assertThat(registry.renew(javaClaim)).isTrue();
    }

    @Test
    void rejectsMalformedOrAmbiguousImageEvidence() {
        var heartbeat = heartbeat(incarnation, 1, true);
        String image = heartbeat.imageDigest();
        for (var profiles : List.of(Map.of("python", "latest"), Map.of(CAPABILITY.profile(), image), Map.of("invalid name", image))) {
            assertThatThrownBy(() -> heartbeat.withCapacity(new WorkerCapacityDTO(2, List.of(), profiles))).isInstanceOf(IllegalArgumentException.class);
        }
        registry.recordPresence("worker", heartbeat);
        var claim = registry.claim("job", "resource-1", CAPABILITY);
        assertThatThrownBy(() -> completion(claim, 2, true).withCapacity(new WorkerCapacityDTO(2, List.of(), Map.of("python", image))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new WorkerMessageCodecApi().encode(heartbeat)).doesNotContain("additionalProfiles");
    }

    @Test
    void twoProfilesCanHoldSlotZeroWithoutSharingImageEvidenceOrLeases() {
        var ids = new AiWorkerProperties(List.of("worker", "python"), Duration.ofSeconds(30), Duration.ofSeconds(45));
        var workers = new WorkerRegistryService(ids, new WorkerTransport(data, new WorkerMessageCodecApi()), data);
        var java = new WorkloadCapabilityDTO("hyperion-generation", 1, "java-gradle");
        var python = new WorkloadCapabilityDTO("hyperion-generation", 1, "python-pytest");
        workers.recordPresence("worker", heartbeat(incarnation, 1, true).withCapability(java));
        assertThatThrownBy(() -> workers.claim("other", "resource", python)).isInstanceOf(ServiceUnavailableAlertException.class);
        String image = "sha256:" + "b".repeat(64);
        workers.recordPresence("python",
                event(WorkerCommandDTO.PROTOCOL_VERSION, "python", UUID.randomUUID(), 1, Instant.now(), WorkerEventType.HEARTBEAT, null, true, image, null, null, null)
                        .withCapability(python));
        var pythonClaim = workers.claim("python-job", "resource-1", python);
        var javaClaim = workers.claim("java-job", "resource-2", java);
        assertThat(javaClaim.identity().workerId()).isEqualTo("worker");
        assertThat(pythonClaim.identity().workerId()).isEqualTo("python");
        assertThat(pythonClaim.imageDigest()).isEqualTo(image).isNotEqualTo(javaClaim.imageDigest());
        assertThat(workers.renew(pythonClaim)).isTrue();
        workers.release(pythonClaim);
        assertThat(workers.hasAvailableSlot(python)).isTrue();
        assertThat(workers.hasAvailableSlot(java)).isFalse();
        assertThat(workers.renew(javaClaim)).isTrue();
    }

    @Test
    void requiresReadyWorkerAndExclusiveClaim() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, false));
        assertThat(registry.reachableWorkers()).isEqualTo(1);
        assertThat(registry.capableWorkers()).isZero();
        assertThatThrownBy(() -> registry.claim("job", "resource-1", CAPABILITY)).isInstanceOf(ServiceUnavailableAlertException.class);
        registry.recordPresence("worker", heartbeat(incarnation, 2, true));
        var claim = registry.claim("job", "resource-1", CAPABILITY);
        assertThat(registry.availableWorkers()).isZero();
        assertThat(registry.renew(claim)).isTrue();
        assertThatThrownBy(() -> registry.claim("other", "resource-2", CAPABILITY)).isInstanceOf(ServiceUnavailableAlertException.class);
        registry.release(claim);
        assertThat(registry.availableWorkers()).isEqualTo(1);
    }

    @Test
    void staleOwnerCannotReleaseOrRenewReplacement() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, true));
        var old = registry.claim("old", "resource-1", CAPABILITY);
        registry.release(old);
        var replacement = registry.claim("new", "resource-2", CAPABILITY);
        registry.release(old);
        assertThat(registry.renew(old)).isFalse();
        assertThat(registry.renew(replacement)).isTrue();
        assertThat(registry.availableWorkers()).isZero();
    }

    @Test
    void ignoresOldSequenceAndCompetingIncarnation() {
        registry.recordPresence("worker", heartbeat(incarnation, 2, true));
        registry.recordPresence("worker", heartbeat(incarnation, 1, false));
        registry.recordPresence("worker", heartbeat(UUID.randomUUID(), 3, false));
        assertThat(registry.claim("job", "resource-1", CAPABILITY).identity().workerIncarnation()).isEqualTo(incarnation);
    }

    @Test
    void rejectsWrongDestination() {
        assertThatThrownBy(() -> registry.recordPresence("other", heartbeat(incarnation, 1, true))).isInstanceOf(IllegalArgumentException.class);
        assertThat(registry.reachableWorkers()).isZero();
    }

    @Test
    void completedWorkerCanBeClaimedAgainWithoutWaitingForHeartbeat() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, true));
        var claim = registry.claim("first", "resource-1", CAPABILITY);
        WorkerEventDTO busy = event(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 2, Instant.now(), WorkerEventType.HEARTBEAT, claim.identity(), false,
                claim.imageDigest(), null, null, null);
        registry.recordPresence("worker", busy);

        registry.recordCompletion(claim, completion(claim, 3, true));
        assertThat(registry.availableWorkers()).isZero();
        registry.release(claim);
        registry.recordPresence("worker", busy);

        assertThat(registry.availableWorkers()).isEqualTo(1);
        assertThat(registry.claim("second", "resource-2", CAPABILITY).identity().executionId()).isNotEqualTo(claim.identity().executionId());
    }

    @Test
    void completionCannotRestoreCapacityWhenCleanupFailedOrWorkerIsDraining() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, true));
        var claim = registry.claim("first", "resource-1", CAPABILITY);
        registry.recordCompletion(claim, completion(claim, 2, false));
        registry.release(claim);
        assertThat(registry.availableWorkers()).isZero();
        assertThatThrownBy(() -> registry.claim("second", "resource-2", CAPABILITY)).isInstanceOf(ServiceUnavailableAlertException.class);
    }

    @Test
    void staleCompletionCannotClearReplacementWorkerActivity() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, true));
        var old = registry.claim("old", "resource-1", CAPABILITY);
        registry.release(old);
        var replacement = registry.claim("replacement", "resource-2", CAPABILITY);
        registry.recordPresence("worker", event(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 2, Instant.now(), WorkerEventType.HEARTBEAT, replacement.identity(),
                false, replacement.imageDigest(), null, null, null));

        registry.recordCompletion(old, completion(old, 3, true));

        assertThat(registry.renew(replacement)).isTrue();
        registry.release(replacement);
        assertThat(registry.availableWorkers()).isZero();
    }

    @Test
    void completionRequiresTerminalEvidenceForTheExactClaim() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, true));
        var claim = registry.claim("first", "resource-1", CAPABILITY);
        assertThatThrownBy(() -> registry.recordCompletion(claim, heartbeat(incarnation, 2, true))).isInstanceOf(IllegalArgumentException.class);
        registry.release(claim);
        var replacement = registry.claim("replacement", "resource-2", CAPABILITY);
        assertThatThrownBy(() -> registry.recordCompletion(replacement, completion(claim, 3, true))).isInstanceOf(IllegalArgumentException.class);
        assertThat(registry.renew(replacement)).isTrue();
    }

    @Test
    void collectorUsesActualLeaseValuesAndPreservesAReplacementClaim() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, true));
        var old = registry.claim("old", "resource-1", CAPABILITY);
        var transport = new WorkerTransport(data, new WorkerMessageCodecApi());
        transport.publish(new WorkerEventDTO(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 2, Instant.now(), WorkerEventType.FINISHED, old.identity(), true,
                old.imageDigest(), null, "abandoned output", new WorkerCapacityDTO(1, List.of()), CAPABILITY));
        data.<String, UUID>getExpiringMap("aiworker-leases", properties.leaseTtl()).remove("worker", old.identity().executionId());
        var replacement = registry.claim("replacement", "resource-2", CAPABILITY);
        var live = new WorkerEventDTO(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 3, Instant.now(), WorkerEventType.FINISHED, replacement.identity(), true,
                replacement.imageDigest(), null, "replacement output", new WorkerCapacityDTO(1, List.of()), CAPABILITY);
        transport.publish(live);

        registry.pruneUnclaimedDeliveries();

        assertThat(transport.receive(old.identity(), _ -> {
            throw new AssertionError("abandoned output remained");
        })).isFalse();
        assertThat(registry.renew(replacement)).isTrue();
        assertThat(transport.receive(replacement.identity(), observed -> assertThat(observed).isEqualTo(live))).isTrue();
    }

    @Test
    void collectorChecksFreshLeasesAfterDiscoveryAndPreservesSlotFifteen() {
        var store = org.mockito.Mockito.spy(new LocalDataProviderService());
        var chunks = org.mockito.Mockito.spy(store.<String, String>getMap("aiworker-event-chunks"));
        org.mockito.Mockito.when(store.<String, String>getMap("aiworker-event-chunks")).thenReturn(chunks);
        var transport = new WorkerTransport(store, new WorkerMessageCodecApi());
        var collector = new WorkerRegistryService(properties, transport, store);
        collector.recordPresence("worker", heartbeat(incarnation, 1, true).withCapacity(new WorkerCapacityDTO(16, List.of())));
        for (int slot = 0; slot < 15; slot++) {
            collector.claim("occupied-" + slot, "resource-" + slot, CAPABILITY);
        }
        var old = collector.claim("old", "resource-15", CAPABILITY);
        assertThat(old.identity().slot()).isEqualTo(15);
        transport.publish(new WorkerEventDTO(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 2, Instant.now(), WorkerEventType.FINISHED, old.identity(), true,
                old.imageDigest(), null, "old output", new WorkerCapacityDTO(16, List.of()), CAPABILITY));
        store.<String, UUID>getExpiringMap("aiworker-leases", properties.leaseTtl()).remove("worker:15", old.identity().executionId());
        var replacement = new java.util.concurrent.atomic.AtomicReference<ExecutionClaimDTO>();
        org.mockito.Mockito.doAnswer(invocation -> {
            Object observedEntries = invocation.callRealMethod();
            var claim = collector.claim("replacement", "resource-16", CAPABILITY);
            replacement.set(claim);
            transport.publish(new WorkerEventDTO(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 3, Instant.now(), WorkerEventType.FINISHED, claim.identity(), true,
                    claim.imageDigest(), null, "live output", new WorkerCapacityDTO(16, List.of()), CAPABILITY));
            return observedEntries;
        }).when(chunks).keySet();

        collector.pruneUnclaimedDeliveries();

        assertThat(replacement.get().identity().slot()).isEqualTo(15);
        assertThat(collector.renew(replacement.get())).isTrue();
        assertThat(transport.receive(old.identity(), _ -> {
            throw new AssertionError("old output remained");
        })).isFalse();
        assertThat(transport.receive(replacement.get().identity(), observed -> assertThat(observed.payload()).isEqualTo("live output"))).isTrue();
    }

    private WorkerEventDTO completion(ExecutionClaimDTO claim, long sequence, boolean ready) {
        return event(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, sequence, Instant.now(), WorkerEventType.ERROR, claim.identity(), ready, claim.imageDigest(),
                "Generation failed", null, null);
    }

    @Test
    void coordinatorsShareFourAtomicSlotsAndCancellationReleasesOnlyOne() throws Exception {
        var otherCore = new WorkerRegistryService(properties, new WorkerTransport(data, new WorkerMessageCodecApi()), data);
        registry.recordPresence("worker", heartbeat(incarnation, 1, true).withCapacity(new WorkerCapacityDTO(4, List.of())));
        var barrier = new java.util.concurrent.CyclicBarrier(8);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<ExecutionClaimDTO>>();
            for (int index = 0; index < 8; index++) {
                final int number = index;
                futures.add(executor.submit(() -> {
                    barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    try {
                        return (number % 2 == 0 ? registry : otherCore).claim("job-" + number, "resource-" + number, CAPABILITY);
                    }
                    catch (ServiceUnavailableAlertException full) {
                        return null;
                    }
                }));
            }
            var claims = new java.util.ArrayList<ExecutionClaimDTO>();
            for (var future : futures) {
                var claim = future.get(5, java.util.concurrent.TimeUnit.SECONDS);
                if (claim != null) {
                    claims.add(claim);
                }
            }
            assertThat(claims).hasSize(4);
            assertThat(claims).extracting(claim -> claim.identity().slot()).containsExactlyInAnyOrder(0, 1, 2, 3);
            assertThat(registry.hasAvailableSlot()).isFalse();
            var cancelled = claims.removeFirst();
            otherCore.release(cancelled);
            var replacement = registry.claim("replacement", "resource-20", CAPABILITY);
            assertThat(replacement.identity().slot()).isEqualTo(cancelled.identity().slot());
            registry.release(cancelled);
            assertThat(registry.renew(cancelled)).isFalse();
            assertThat(otherCore.renew(replacement)).isTrue();
            assertThat(claims).allMatch(otherCore::renew);
        }
    }

    @Test
    void completingOneSlotDoesNotForgetOtherExecutionWhenItsCoreLeaseExpires() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, true).withCapacity(new WorkerCapacityDTO(4, List.of())));
        var first = registry.claim("first", "resource-1", CAPABILITY);
        var second = registry.claim("second", "resource-2", CAPABILITY);
        var terminal = event(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 2, Instant.now(), WorkerEventType.CANCELLED, first.identity(), true, first.imageDigest(),
                null, null, null).withCapacity(new WorkerCapacityDTO(4, List.of(second.identity())));
        registry.recordCompletion(first, terminal);
        registry.release(first);
        registry.release(second);
        var replacements = List.of(registry.claim("third", "resource-3", CAPABILITY), registry.claim("fourth", "resource-4", CAPABILITY),
                registry.claim("fifth", "resource-5", CAPABILITY));
        assertThat(replacements).noneMatch(claim -> claim.identity().slot() == second.identity().slot());
        assertThatThrownBy(() -> registry.claim("sixth", "resource-6", CAPABILITY)).isInstanceOf(ServiceUnavailableAlertException.class);
    }

    @Test
    void reportsConfiguredOfflineAndUnreadyWorkersWithoutClaimingCapacity() {
        assertThat(registry.workerStatuses()).singleElement().satisfies(status -> {
            assertThat(status.workerId()).isEqualTo("worker");
            assertThat(status.state()).isEqualTo(WorkerState.OFFLINE);
            assertThat(status.lastHeartbeat()).isNull();
            assertThat(status.capability()).isNull();
            assertThat(status.capacity()).isZero();
            assertThat(status.leaseHeld()).isFalse();
        });
        registry.recordPresence("worker", heartbeat(incarnation, 1, false));
        assertThat(registry.workerStatuses()).singleElement().satisfies(status -> {
            assertThat(status.state()).isEqualTo(WorkerState.NOT_READY);
            assertThat(status.lastHeartbeat()).isNotNull();
            assertThat(status.incarnation()).isEqualTo(incarnation);
            assertThat(status.capability()).isEqualTo(CAPABILITY);
            assertThat(status.imageDigest()).isEqualTo("sha256:" + "a".repeat(64));
        });
        registry.recordPresence("worker", heartbeat(incarnation, 2, true));
        assertThat(registry.workerStatuses()).singleElement().satisfies(status -> assertThat(status.state()).isEqualTo(WorkerState.AVAILABLE));
        assertThat(registry.availableWorkers()).isEqualTo(1);
    }

    @Test
    void distinguishesCoreReservationFromActiveWorkerExecutionAndExpiredPresence() {
        registry.recordPresence("worker", heartbeat(incarnation, 1, true));
        var claim = registry.claim("job", "resource-1", CAPABILITY);
        assertThat(registry.workerStatuses()).singleElement().satisfies(status -> {
            assertThat(status.state()).isEqualTo(WorkerState.RESERVED);
            assertThat(status.activeExecution()).isNull();
            assertThat(status.leaseHeld()).isTrue();
        });
        registry.recordPresence("worker", event(WorkerCommandDTO.PROTOCOL_VERSION, "worker", incarnation, 2, Instant.now(), WorkerEventType.HEARTBEAT, claim.identity(), false,
                claim.imageDigest(), null, null, null));
        assertThat(registry.workerStatuses()).singleElement().satisfies(status -> {
            assertThat(status.state()).isEqualTo(WorkerState.BUSY);
            assertThat(status.activeExecution()).isEqualTo(claim.identity().executionId());
        });
        data.getExpiringMap("aiworker-presence", properties.presenceTtl()).clear();
        assertThat(registry.workerStatuses()).singleElement().satisfies(status -> {
            assertThat(status.state()).isEqualTo(WorkerState.OFFLINE);
            assertThat(status.leaseHeld()).isTrue();
            assertThat(status.activeExecution()).isNull();
        });
        assertThat(registry.availableWorkers()).isZero();
    }

    private WorkerEventDTO heartbeat(UUID workerIncarnation, long sequence, boolean ready) {
        return event(WorkerCommandDTO.PROTOCOL_VERSION, "worker", workerIncarnation, sequence, Instant.now(), WorkerEventType.HEARTBEAT, null, ready, "sha256:" + "a".repeat(64),
                null, null, null);
    }

    private static final WorkloadCapabilityDTO CAPABILITY = new WorkloadCapabilityDTO("text-analysis", 1, "text");

    private static WorkerEventDTO event(int protocol, String worker, UUID incarnation, long sequence, Instant time, WorkerEventType type, ExecutionIdentityDTO identity,
            boolean ready, String image, String message, Object unusedActivity, Object unusedOutput) {
        return new WorkerEventDTO(protocol, worker, incarnation, sequence, time, type, identity, ready, image, message, null,
                new WorkerCapacityDTO(1, type == WorkerEventType.HEARTBEAT && identity != null ? List.of(identity) : List.of()), CAPABILITY);
    }

}
