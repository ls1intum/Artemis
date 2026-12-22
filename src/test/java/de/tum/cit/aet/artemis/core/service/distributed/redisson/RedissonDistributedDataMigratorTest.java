package de.tum.cit.aet.artemis.core.service.distributed.redisson;

import static de.tum.cit.aet.artemis.core.service.distributed.DistributedDataSchema.RELEASE_KEY;
import static de.tum.cit.aet.artemis.core.service.distributed.DistributedDataSchema.UNVERSIONED;
import static de.tum.cit.aet.artemis.core.service.distributed.DistributedDataSchema.VERSION;
import static de.tum.cit.aet.artemis.core.service.distributed.DistributedDataSchema.VERSION_KEY;
import static de.tum.cit.aet.artemis.core.service.distributed.DistributedDataSchema.keyFor;
import static de.tum.cit.aet.artemis.core.service.distributed.DistributedDataSchema.keyPatternFor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.redisson.Redisson;
import org.redisson.api.RMapCache;
import org.redisson.api.RSet;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.ByteArrayCodec;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;
import org.redisson.connection.CRC16;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.DockerClientFactory;

import com.redis.testcontainers.RedisContainer;

import de.tum.cit.aet.artemis.core.service.distributed.DistributedDataSchema.CarriedOverStructure;
import de.tum.cit.aet.artemis.core.service.distributed.DistributedDataSchema.StructureKind;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.shared.ValkeyTestContainerFactory;

/**
 * Covers the namespace migration against a real Redis, which is the only way to exercise the drain: the semantics that
 * matter here (an atomic take, a pattern delete, a version key written last) are Redis behaviour rather than ours.
 */
// requires docker for testContainers to start a test redis instance
@EnabledIf("isDockerAvailable")
class RedissonDistributedDataMigratorTest {

    private static RedisContainer valkey;

    private static RedissonClient redissonClient;

    static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        }
        catch (Exception e) {
            return false;
        }
    }

    @BeforeAll
    static void beforeAll() {
        valkey = ValkeyTestContainerFactory.create();
        valkey.start();
        Config config = new Config();
        // The same codec the provider installs, so values written here round-trip exactly as production ones do.
        config.setCodec(new BackwardCompatibleSerializationCodec());
        config.useSingleServer().setAddress("redis://" + valkey.getHost() + ":" + valkey.getMappedPort(6379));
        redissonClient = Redisson.create(config);
    }

    @AfterAll
    static void afterAll() {
        if (redissonClient != null) {
            redissonClient.shutdown();
        }
        if (valkey != null) {
            valkey.stop();
        }
    }

    @BeforeEach
    void clearStore() {
        redissonClient.getKeys().flushall();
    }

    /** The namespace the unversioned store is migrated into first; the tests of that step target it explicitly, because later steps move on from it. */
    private static final int FIRST_VERSION = 1;

    private static RedissonDistributedDataMigrator migrationService() {
        return new RedissonDistributedDataMigrator(redissonClient, "1.2.3");
    }

    private static RedissonDistributedDataMigrator migrationServiceFor(int targetVersion) {
        return new RedissonDistributedDataMigrator(redissonClient, "1.2.3", targetVersion);
    }

    private static String storedVersion() {
        return redissonClient.<String>getBucket(VERSION_KEY, StringCodec.INSTANCE).get();
    }

    @Test
    void testClaimsAnEmptyStoreThatHasNoVersionYet() {
        migrationService().migrateToCurrentVersion();

        assertThat(storedVersion()).isEqualTo(String.valueOf(VERSION));
        assertThat(redissonClient.<String>getBucket(RELEASE_KEY, StringCodec.INSTANCE).get()).isEqualTo("1.2.3");
    }

    @Test
    void testDoesNothingWhenTheStoreIsAlreadyCurrent() {
        redissonClient.getBucket(VERSION_KEY, StringCodec.INSTANCE).set(String.valueOf(VERSION));
        redissonClient.getMap(keyFor(VERSION, "processingJobs")).put("job", "value");

        migrationService().migrateToCurrentVersion();

        assertThat(redissonClient.getMap(keyFor(VERSION, "processingJobs")).get("job")).isEqualTo("value");
    }

    @Test
    void testRefusesToStartOnAStoreWrittenByANewerRelease() {
        redissonClient.getBucket(VERSION_KEY, StringCodec.INSTANCE).set(String.valueOf(VERSION + 1));

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> migrationService().migrateToCurrentVersion()).withMessageContaining("written by a newer release");
    }

    @Test
    void testRefusesToStartWhenTheVersionKeyIsNotAVersion() {
        redissonClient.getBucket(VERSION_KEY, StringCodec.INSTANCE).set("not-a-version");

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> migrationService().migrateToCurrentVersion()).withMessageContaining("not a schema version");
    }

    /**
     * The migration every existing Redis deployment takes first. Nothing wrote a version key before this change, so a
     * store that predates it has to be recognised by the structures it holds rather than by what it says about itself.
     */
    @Test
    void testCarriesTheUnversionedStoreOverIntoTheFirstNamespace() {
        redissonClient.getQueue("buildResultQueue").add("result-1");
        redissonClient.getPriorityQueue("buildJobQueue").add("job-1");
        redissonClient.getMap("processingJobs").put("running", "agent-1");
        redissonClient.<Feature, Boolean>getMap("features").put(Feature.Science, Boolean.FALSE);

        migrationServiceFor(FIRST_VERSION).migrateToCurrentVersion();

        int current = FIRST_VERSION;
        assertThat(redissonClient.getQueue(keyFor(current, "buildResultQueue")).readAll()).containsExactly("result-1");
        assertThat(redissonClient.getPriorityQueue(keyFor(current, "buildJobQueue")).readAll()).containsExactly("job-1");
        assertThat(redissonClient.getMap(keyFor(current, "processingJobs"))).containsEntry("running", "agent-1");
        assertThat(redissonClient.<Feature, Boolean>getMap(keyFor(current, "features"))).containsOnlyKeys(Feature.Science).containsEntry(Feature.Science, Boolean.FALSE);
        // Drained rather than copied, so the plain keys are gone even though no pattern delete ran over them.
        assertThat(redissonClient.getQueue("buildResultQueue").isEmpty()).isTrue();
        assertThat(storedVersion()).isEqualTo(String.valueOf(FIRST_VERSION));
    }

    /**
     * The unversioned namespace is the whole keyspace, so the pattern delete that empties a numbered one would take
     * the new namespace and the version key with it. What is not carried over is therefore left where it is.
     */
    @Test
    void testLeavesUncarriedKeysOfAnUnversionedStoreAlone() {
        redissonClient.getQueue("buildResultQueue").add("result-1");
        redissonClient.getMap("buildAgentInformation").put("agent-1", "details");

        migrationService().migrateToCurrentVersion();

        assertThat(redissonClient.getMap("buildAgentInformation").get("agent-1")).isEqualTo("details");
        assertThat(redissonClient.getMap(keyFor(VERSION, "buildAgentInformation")).isEmpty()).isTrue();
        assertThat(storedVersion()).isEqualTo(String.valueOf(VERSION));
    }

    @Test
    void testAnExpiringEntryKeepsItsRemainingLifetime() {
        redissonClient.getMapCache("pyris-job-map").put("job-1", "session-1", 1, TimeUnit.HOURS);

        migrationServiceFor(FIRST_VERSION).migrateToCurrentVersion();

        RMapCache<Object, Object> migrated = redissonClient.getMapCache(keyFor(FIRST_VERSION, "pyris-job-map"));
        assertThat(migrated.get("job-1")).isEqualTo("session-1");
        // Carried over rather than reset: an entry that was minutes from expiring must not become permanent.
        assertThat(migrated.remainTimeToLive("job-1")).isPositive().isLessThanOrEqualTo(Duration.ofHours(1).toMillis());
    }

    @Test
    void testARerunAfterAPartialDrainNeitherLosesNorDuplicatesEntries() {
        int current = FIRST_VERSION;
        // Simulates a crash part way through: one entry already moved, one still waiting.
        redissonClient.getQueue(keyFor(current, "buildResultQueue")).add("already-moved");
        redissonClient.getQueue(keyFor(UNVERSIONED, "buildResultQueue")).add("still-waiting");

        migrationServiceFor(FIRST_VERSION).migrateToCurrentVersion();

        assertThat(redissonClient.getQueue(keyFor(current, "buildResultQueue")).readAll()).containsExactlyInAnyOrder("already-moved", "still-waiting");
        assertThat(redissonClient.getQueue(keyFor(UNVERSIONED, "buildResultQueue"))).isEmpty();
    }

    /**
     * A queue entry moves in one server-side step, so a rerun over a partly drained queue can neither lose an entry nor
     * append one twice. It matters for queues specifically: the consumers of a build job and of a build result are not
     * idempotent, so unlike a map or a set they cannot absorb a repeat.
     */
    @Test
    void testARerunOverAPartlyDrainedQueueDoesNotDuplicateEntries() {
        redissonClient.getQueue(keyFor(UNVERSIONED, "buildResultQueue")).addAll(List.of("first", "second", "third"));

        // Drains "first" and "second" the way the migrator does, then stops as if the node had died.
        var partiallyDrained = redissonClient.getQueue(keyFor(UNVERSIONED, "buildResultQueue"), ByteArrayCodec.INSTANCE);
        String targetKey = keyFor(FIRST_VERSION, "buildResultQueue");
        assertThat(partiallyDrained.pollLastAndOfferFirstTo(targetKey)).isNotNull();
        assertThat(partiallyDrained.pollLastAndOfferFirstTo(targetKey)).isNotNull();

        migrationServiceFor(FIRST_VERSION).migrateToCurrentVersion();

        assertThat(redissonClient.getQueue(targetKey).readAll()).as("every entry exactly once, in the order the source held").containsExactly("first", "second", "third");
    }

    /**
     * Both namespaces of a structure have to land in the same Redis Cluster slot, which is what lets the drain move an
     * entry in one step. A plain unversioned key hashes over its whole name, so the versioned key has to carry that
     * same name as its hash tag.
     */
    @Test
    void testEveryVersionOfAStructureSharesOneClusterSlot() {
        assertThat(clusterSlotOf(keyFor(UNVERSIONED, "buildJobQueue"))).isEqualTo(clusterSlotOf(keyFor(VERSION, "buildJobQueue")))
                .isEqualTo(clusterSlotOf(keyFor(VERSION + 1, "buildJobQueue")));
        assertThat(clusterSlotOf(keyFor(VERSION, "buildJobQueue"))).as("different structures still hash apart").isNotEqualTo(clusterSlotOf(keyFor(VERSION, "buildResultQueue")));
        // The notification topic of a queue has to travel with it, or a cluster splits the two across nodes.
        assertThat(clusterSlotOf(keyFor(VERSION, "buildJobQueue") + ":queue_notification")).isEqualTo(clusterSlotOf(keyFor(VERSION, "buildJobQueue")));
    }

    /**
     * The Redis Cluster key-hashing rule: when a key contains a non-empty {@code {...}}, only what is inside decides
     * the slot, otherwise the whole key does. Written out rather than taken from Redisson, so the assertion is against
     * the specification the cluster follows.
     *
     * @param key the Redis key
     * @return the hash slot it lands in
     */
    private static int clusterSlotOf(String key) {
        int start = key.indexOf('{');
        int end = start < 0 ? -1 : key.indexOf('}', start + 1);
        String hashed = end > start + 1 ? key.substring(start + 1, end) : key;
        return CRC16.crc16(hashed.getBytes(StandardCharsets.UTF_8)) % 16384;
    }

    /**
     * A map entry is written to the target before it is removed from the source, so a node that dies between the two
     * leaves a duplicate rather than nothing. The rerun has to overwrite it rather than add a second one.
     */
    @Test
    void testARerunOverAnAlreadyMovedMapEntryDoesNotDuplicateIt() {
        int current = FIRST_VERSION;
        redissonClient.getMap(keyFor(UNVERSIONED, "processingJobs")).put("running", "agent-1");
        redissonClient.getMap(keyFor(current, "processingJobs")).put("running", "agent-1");

        migrationServiceFor(FIRST_VERSION).migrateToCurrentVersion();

        assertThat(redissonClient.getMap(keyFor(current, "processingJobs"))).hasSize(1).containsEntry("running", "agent-1");
    }

    /**
     * Version 2 adds the class of a test to the build result, which is stored in the result queue and cannot be read by the new layout. Everything else keeps its
     * types, so it moves byte-for-byte.
     */
    @Test
    void testVersionTwoCarriesTheCompatibleStructuresAndDiscardsTheResultQueue() {
        redissonClient.getBucket(VERSION_KEY, StringCodec.INSTANCE).set("1");
        redissonClient.getQueue(keyFor(1, "buildResultQueue")).add("result-in-old-layout");
        redissonClient.getPriorityQueue(keyFor(1, "buildJobQueue")).add("job-1");
        redissonClient.getMap(keyFor(1, "processingJobs")).put("running", "agent-1");
        redissonClient.<Feature, Boolean>getMap(keyFor(1, "features")).put(Feature.Science, Boolean.FALSE);
        redissonClient.getMapCache(keyFor(1, "pyris-job-map-v2")).put("job-1", "session-1", 1, TimeUnit.HOURS);
        redissonClient.getMap(keyFor(1, "buildAgentInformation")).put("agent-1", "details");

        migrationServiceFor(2).migrateToCurrentVersion();

        assertThat(redissonClient.getPriorityQueue(keyFor(2, "buildJobQueue")).readAll()).containsExactly("job-1");
        assertThat(redissonClient.getMap(keyFor(2, "processingJobs"))).containsEntry("running", "agent-1");
        assertThat(redissonClient.<Feature, Boolean>getMap(keyFor(2, "features"))).containsOnlyKeys(Feature.Science).containsEntry(Feature.Science, Boolean.FALSE);
        RMapCache<Object, Object> iris = redissonClient.getMapCache(keyFor(2, "pyris-job-map-v2"));
        assertThat(iris.get("job-1")).isEqualTo("session-1");
        assertThat(iris.remainTimeToLive("job-1")).as("the remaining lifetime is carried over, not reset").isPositive().isLessThanOrEqualTo(Duration.ofHours(1).toMillis());
        assertThat(redissonClient.getQueue(keyFor(2, "buildResultQueue"))).as("the result queue is the one structure that is discarded").isEmpty();
        assertThat(redissonClient.getMap(keyFor(2, "buildAgentInformation"))).as("rebuilds itself, not carried over").isEmpty();
        assertThat(redissonClient.getKeys().countExists(keyFor(1, "buildResultQueue"), keyFor(1, "buildJobQueue"), keyFor(1, "processingJobs"), keyFor(1, "features"),
                keyFor(1, "buildAgentInformation"))).as("nothing is left behind in the old namespace").isZero();
        assertThat(storedVersion()).isEqualTo("2");
    }

    @Test
    void testAnUnversionedStoreContinuesThroughVersionOneToVersionTwo() {
        redissonClient.getQueue("buildResultQueue").add("result-1");
        redissonClient.getPriorityQueue("buildJobQueue").add("job-1");

        migrationServiceFor(2).migrateToCurrentVersion();

        assertThat(redissonClient.getPriorityQueue(keyFor(2, "buildJobQueue")).readAll()).containsExactly("job-1");
        assertThat(redissonClient.getQueue(keyFor(2, "buildResultQueue"))).isEmpty();
        assertThat(redissonClient.getQueue(keyFor(1, "buildResultQueue"))).isEmpty();
        assertThat(storedVersion()).isEqualTo("2");
    }

    @Test
    void testVersionTwoRerunAfterAPartialDrainNeitherLosesNorDuplicatesJobs() {
        redissonClient.getBucket(VERSION_KEY, StringCodec.INSTANCE).set("1");
        redissonClient.getPriorityQueue(keyFor(2, "buildJobQueue")).add("already-moved");
        redissonClient.getPriorityQueue(keyFor(1, "buildJobQueue")).add("still-waiting");

        migrationServiceFor(2).migrateToCurrentVersion();

        assertThat(redissonClient.getPriorityQueue(keyFor(2, "buildJobQueue")).readAll()).containsExactlyInAnyOrder("already-moved", "still-waiting");
        assertThat(redissonClient.getPriorityQueue(keyFor(1, "buildJobQueue"))).isEmpty();
    }

    @Test
    void testIsIdempotent() {
        redissonClient.getQueue(keyFor(UNVERSIONED, "buildResultQueue")).add("result-1");

        migrationServiceFor(FIRST_VERSION).migrateToCurrentVersion();
        migrationServiceFor(FIRST_VERSION).migrateToCurrentVersion();

        assertThat(redissonClient.getQueue(keyFor(FIRST_VERSION, "buildResultQueue")).readAll()).containsExactly("result-1");
    }

    @Test
    void testRefusesToSkipAMissingAdjacentMigration() {
        redissonClient.getQueue(keyFor(UNVERSIONED, "buildResultQueue")).add("must-remain-unversioned");

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> migrationServiceFor(VERSION + 1).migrateToCurrentVersion())
                .withMessageContaining("no migration step from " + VERSION).withMessageContaining("explicit adjacent-version migration");
        assertThat(storedVersion()).isNull();
        assertThat(redissonClient.getQueue(keyFor(UNVERSIONED, "buildResultQueue")).readAll()).containsExactly("must-remain-unversioned");
        assertThat(redissonClient.getQueue(keyFor(VERSION, "buildResultQueue"))).isEmpty();
        assertThat(redissonClient.getQueue(keyFor(VERSION + 1, "buildResultQueue"))).isEmpty();
    }

    /**
     * Version 3 changed the shape of a queued build job, so the build structures are flushed rather than moved;
     * DistributedDataSchema.V2_TO_V3_STRUCTURES explains why a dropped entry heals itself. What cannot be rebuilt moves.
     */
    @Test
    void testDropsTheBuildStructuresOfVersionTwoAndKeepsWhatCannotBeRebuilt() {
        redissonClient.getBucket(VERSION_KEY, StringCodec.INSTANCE).set("2");
        redissonClient.getPriorityQueue(keyFor(2, "buildJobQueue")).add("job-1");
        redissonClient.getMap(keyFor(2, "processingJobs")).put("running", "agent-1");
        redissonClient.getQueue(keyFor(2, "buildResultQueue")).add("result-1");
        redissonClient.getQueue(keyFor(2, "deferredBuildResultQueue")).add("result-2");
        redissonClient.getMap(keyFor(2, "features")).put("Science", Boolean.FALSE);
        // Iris callbacks and the retained Hyperion replay data have no durable fallback.
        List<String> expiringMaps = List.of("pyris-job-map-v2", "pyris-chat-job-client-id-map", "pyris-chat-material-version-map", "pyris-global-search-material-version-map",
                "hyperion-exercise-generation-artifacts", "hyperion-exercise-generation-transcripts", "hyperion-exercise-generation-file-changes",
                "hyperion-exercise-generation-usage");
        for (String mapName : expiringMaps) {
            redissonClient.getMapCache(keyFor(2, mapName)).put("run-1", mapName + "-value", 1, TimeUnit.HOURS);
        }

        migrationServiceFor(3).migrateToCurrentVersion();

        assertThat(redissonClient.getMap(keyFor(3, "features")).get("Science")).isEqualTo(Boolean.FALSE);
        for (String mapName : expiringMaps) {
            RMapCache<Object, Object> migrated = redissonClient.getMapCache(keyFor(3, mapName));
            assertThat(migrated.get("run-1")).as(mapName).isEqualTo(mapName + "-value");
            // carried over with the lifetime it had left, so an abandoned run still expires
            assertThat(migrated.remainTimeToLive("run-1")).as(mapName).isPositive().isLessThanOrEqualTo(Duration.ofHours(1).toMillis());
        }
        assertThat(redissonClient.getPriorityQueue(keyFor(3, "buildJobQueue"))).isEmpty();
        assertThat(redissonClient.getMap(keyFor(3, "processingJobs"))).isEmpty();
        assertThat(redissonClient.getQueue(keyFor(3, "buildResultQueue"))).isEmpty();
        assertThat(redissonClient.getQueue(keyFor(3, "deferredBuildResultQueue"))).isEmpty();
        // the namespace migrated away from is emptied, so the incompatible entries are gone rather than stranded
        assertThat(redissonClient.getKeys().getKeysByPattern(keyPatternFor(2))).isEmpty();
        assertThat(storedVersion()).isEqualTo("3");
    }

    @Test
    void testAnUnversionedStoreEndsAtTheCurrentVersionWithoutItsBuildQueue() {
        redissonClient.getPriorityQueue("buildJobQueue").add("job-1");
        redissonClient.getMap("features").put("Science", Boolean.FALSE);

        migrationService().migrateToCurrentVersion();

        assertThat(redissonClient.getMap(keyFor(VERSION, "features")).get("Science")).isEqualTo(Boolean.FALSE);
        assertThat(redissonClient.getPriorityQueue(keyFor(VERSION, "buildJobQueue"))).isEmpty();
        assertThat(storedVersion()).isEqualTo(String.valueOf(VERSION));
    }

    /**
     * No set is carried over by the unversioned-to-first migration, so the set drain is reached through the private
     * drain step. More members than one batch hold, so the iteration has to restart and finish what the first pass left.
     */
    @Test
    void testDrainsASetLargerThanOneBatchWithoutLosingMembers() {
        int memberCount = 2500;
        RSet<byte[]> source = redissonClient.getSet(keyFor(UNVERSIONED, "someSet"), ByteArrayCodec.INSTANCE);
        List<byte[]> members = new ArrayList<>();
        for (int i = 0; i < memberCount; i++) {
            members.add(("member-" + i).getBytes(StandardCharsets.UTF_8));
        }
        source.addAll(members);

        Long moved = ReflectionTestUtils.invokeMethod(migrationService(), "drain", UNVERSIONED, VERSION, new CarriedOverStructure("someSet", StructureKind.SET));

        assertThat(moved).isEqualTo(memberCount);
        assertThat(source.isEmpty()).isTrue();
        RSet<String> target = redissonClient.getSet(keyFor(VERSION, "someSet"), StringCodec.INSTANCE);
        assertThat(target.size()).isEqualTo(memberCount);
        assertThat(target.contains("member-0")).isTrue();
        assertThat(target.contains("member-" + (memberCount - 1))).isTrue();
    }

    @Test
    void testDrainingAnEmptySetMovesNothing() {
        Long moved = ReflectionTestUtils.invokeMethod(migrationService(), "drain", UNVERSIONED, VERSION, new CarriedOverStructure("emptySet", StructureKind.SET));

        assertThat(moved).isZero();
    }
}
