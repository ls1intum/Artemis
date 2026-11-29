package de.tum.cit.aet.artemis.core.service.distributed.local;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Exercises expiry and lock lifetime under concurrent access to the single-node provider. */
class LocalMapExpiryRaceTest {

    private static final Duration ALREADY_ELAPSED = Duration.ofNanos(1);

    @Test
    void releasesKeyLocksAfterTheLastUser() {
        var map = new LocalMap<Integer, Integer>();
        var registry = ReflectionTestUtils.getField(map, "locks");
        var locks = (Map<?, ?>) ReflectionTestUtils.getField(registry, "entries");
        for (int key = 0; key < 1000; key++) {
            assertThat(map.get(key)).isNull();
            map.lock(key);
            try {
                map.put(key, key);
                map.remove(key);
                assertThat(locks).hasSize(1);
            }
            finally {
                map.unlock(key);
            }
        }
        assertThat(locks).isEmpty();
    }

    @Test
    void readingAnExpiredKeyWhileHoldingItsLockDoesNotWaitForAnotherKey() throws Exception {
        var map = new LocalMap<String, String>();
        map.put("first", "expired", Duration.ZERO);
        map.put("second", "expired", Duration.ZERO);
        map.lock("first");
        try {
            var read = new FutureTask<>(() -> {
                map.lock("second");
                try {
                    return map.get("second");
                }
                finally {
                    map.unlock("second");
                }
            });
            Thread.ofVirtual().start(read);
            assertThat(read.get(5, TimeUnit.SECONDS)).isNull();
            assertThat(map.get("first")).isNull();
        }
        finally {
            map.unlock("first");
        }
    }

    @Test
    void namedLocksCoordinateSeparateHandlesAndReleaseTimedOutWaiters() throws Exception {
        var provider = new LocalDataProviderService();
        var owner = provider.getLock("session");
        var secondHandle = provider.getLock("session");
        owner.lock();
        try {
            assertThat(secondHandle.tryLock(Duration.ZERO)).isTrue();
            secondHandle.unlock();
            var attempt = new FutureTask<>(() -> secondHandle.tryLock(Duration.ZERO));
            Thread.ofVirtual().start(attempt);
            assertThat(attempt.get(5, TimeUnit.SECONDS)).isFalse();
        }
        finally {
            owner.unlock();
        }
        assertThat(secondHandle.tryLock(Duration.ZERO)).isTrue();
        secondHandle.unlock();
        for (int i = 0; i < 1000; i++) {
            var lock = provider.getLock("session-" + i);
            lock.lock();
            lock.unlock();
        }
        var registry = ReflectionTestUtils.getField(provider, "locks");
        assertThat((Map<?, ?>) ReflectionTestUtils.getField(registry, "entries")).isEmpty();
    }

    @Test
    void interruptedAcquisitionPreservesInterruptStatusAndReleasesTheName() {
        var provider = new LocalDataProviderService();
        var lock = provider.getLock("session");
        Thread.currentThread().interrupt();
        try {
            assertThat(lock.tryLock(Duration.ZERO)).isFalse();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        }
        finally {
            Thread.interrupted();
        }
        assertThatExceptionOfType(IllegalMonitorStateException.class).isThrownBy(lock::unlock);
    }

    @Test
    void providerCleanupEvictsExpiredKeysWithoutSubsequentReads() {
        var provider = new LocalDataProviderService();
        var expiring = provider.<String, String>getExpiringMap("test", Duration.ofMinutes(1));
        expiring.put("expired", "value", Duration.ZERO);
        expiring.put("live", "value");
        provider.purgeExpiredEntries();
        var maps = (Map<?, ?>) ReflectionTestUtils.getField(provider, "expiringMaps");
        var entries = (Map<?, ?>) ReflectionTestUtils.getField(maps.get("test"), "map");
        assertThat(entries.keySet()).isEqualTo(java.util.Set.of("live"));
    }

    @Test
    void bulkReadsSkipLockedExpiredEntriesAndPreserveRenewals() throws Exception {
        var map = new LocalMap<String, String>();
        map.put("expired", "old", Duration.ZERO);
        map.put("live", "value");
        map.lock("expired");
        try {
            var reader = new FutureTask<>(() -> {
                assertThat(map.getMapCopy()).containsExactly(Map.entry("live", "value"));
                assertThat(map.size()).isOne();
                assertThat(map.values()).containsExactly("value");
                assertThat(map.keySet()).containsExactly("live");
                assertThat(map.entrySet()).containsExactly(Map.entry("live", "value"));
                return true;
            });
            Thread.ofVirtual().start(reader);
            assertThat(reader.get(5, TimeUnit.SECONDS)).isTrue();
            map.put("expired", "fresh");
        }
        finally {
            map.unlock("expired");
        }
        map.purgeExpiredEntries();
        assertThat(map.get("expired")).isEqualTo("fresh");
    }

    @Test
    void testAnEntryWhoseLifetimeElapsedIsStillEvicted() {
        var map = new LocalMap<String, String>();
        map.put("victim", "expired", ALREADY_ELAPSED);
        map.put("trigger", "value");

        assertThat(map.get("trigger")).isEqualTo("value");

        assertThat(map.get("victim")).as("an entry nobody rewrote must still expire").isNull();
    }

}
