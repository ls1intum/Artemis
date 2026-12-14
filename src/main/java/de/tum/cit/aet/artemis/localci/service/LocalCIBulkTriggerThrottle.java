package de.tum.cit.aet.artemis.localci.service;

import java.time.Duration;
import java.util.function.LongSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.localci.service.ci.BulkTriggerThrottle;

/**
 * Holds back a run that queues many builds, such as an instructor's "build all", while the builds that are running or
 * queued already use the share of the build slots that a bulk run may take.
 * <p>
 * A slot is one build a build agent runs at the same time. With a share of 80 %, a run adds builds only while fewer than
 * 80 % of the slots are taken by running or queued builds. The builds of the run then start at once instead of waiting
 * in the queue, and the remaining slots stay free for the builds of students' pushes, which are never held back. Builds
 * of other runs and of students count towards the share, because they take the same slots.
 * <p>
 * The share is approximate. A build that an agent just took from the queue may be missed for a moment, and several runs
 * that look at the same time may all see room for one more build.
 * <p>
 * It is meant for one run on one thread and is not thread safe.
 */
final class LocalCIBulkTriggerThrottle implements BulkTriggerThrottle {

    private static final Logger log = LoggerFactory.getLogger(LocalCIBulkTriggerThrottle.class);

    /**
     * How long to wait before looking at the builds again. Short enough to notice a freed slot within a fraction of a
     * build's time, long enough not to hammer the distributed queue and map while the run waits.
     */
    static final Duration POLL_INTERVAL = Duration.ofSeconds(5);

    /**
     * How long the number of build slots is trusted before it is read again. Reading it means reading the information of
     * every build agent, including the jobs each one runs, which is much heavier than asking for the sizes of the queue
     * and of the running jobs, and the number only changes when an agent joins, leaves or is paused.
     */
    static final Duration BUILD_SLOTS_REFRESH_INTERVAL = Duration.ofSeconds(30);

    /**
     * The limit while no build slot is known to be available, in which case there is nothing to wait for.
     */
    private static final int NO_LIMIT = Integer.MAX_VALUE;

    /**
     * What {@link Thread#sleep(Duration)} does, so that a test does not have to wait.
     */
    @FunctionalInterface
    interface Sleeper {

        void sleep(Duration duration) throws InterruptedException;
    }

    private final DistributedDataAccessService distributedDataAccessService;

    private final int maxBuildSlotSharePercent;

    private final long maxTotalWaitNanos;

    private final LongSupplier nanoClock;

    private final Sleeper sleeper;

    /**
     * The most running and queued builds this run adds to, valid from {@link #limitReadAtNanos} on, and only if {@link #limitKnown}.
     */
    private int limit;

    private boolean limitKnown;

    private long limitReadAtNanos;

    private long totalWaitedNanos;

    /**
     * Set once the run stopped waiting for good, because it waited too long or was interrupted.
     */
    private boolean givenUp;

    private boolean readFailureLogged;

    /**
     * Creates a throttle that waits in real time.
     *
     * @param distributedDataAccessService the access to the build queue, the running jobs and the build agents
     * @param maxBuildSlotSharePercent     the share of the build slots in percent that running and queued builds may take before the run waits, from 1 to 100
     * @param maxTotalWait                 the longest time the run waits in total before it queues the rest without waiting
     */
    LocalCIBulkTriggerThrottle(DistributedDataAccessService distributedDataAccessService, int maxBuildSlotSharePercent, Duration maxTotalWait) {
        this(distributedDataAccessService, maxBuildSlotSharePercent, maxTotalWait, System::nanoTime, Thread::sleep);
    }

    LocalCIBulkTriggerThrottle(DistributedDataAccessService distributedDataAccessService, int maxBuildSlotSharePercent, Duration maxTotalWait, LongSupplier nanoClock,
            Sleeper sleeper) {
        this.distributedDataAccessService = distributedDataAccessService;
        this.maxBuildSlotSharePercent = maxBuildSlotSharePercent;
        this.maxTotalWaitNanos = maxTotalWait.toNanos();
        this.nanoClock = nanoClock;
        this.sleeper = sleeper;
    }

    @Override
    public void awaitCapacity() {
        if (givenUp) {
            return;
        }
        try {
            waitForRoom();
        }
        catch (InterruptedException e) {
            // The bulk trigger defers this flag until every participation has been queued. Stopping the run here
            // would leave the remaining participations unbuilt, because they have no durable retry.
            Thread.currentThread().interrupt();
            givenUp = true;
            log.warn("Interrupted while waiting for free build slots, queueing the rest of this run without waiting");
        }
        catch (RuntimeException e) {
            // A queue that cannot be read must not stop the run: the trigger itself reports what it cannot do per
            // participation, and the next call looks again.
            if (!readFailureLogged) {
                readFailureLogged = true;
                log.warn("Could not read the running and queued builds, queueing without waiting for free build slots", e);
            }
        }
    }

    private void waitForRoom() throws InterruptedException {
        long waitedHereNanos = 0;
        boolean waiting = false;
        while (true) {
            int currentLimit = buildLimit();
            if (currentLimit == NO_LIMIT) {
                return;
            }
            int builds = runningAndQueuedBuilds();
            if (builds < currentLimit) {
                if (waiting) {
                    log.info("The build slots have room again after {} s ({} builds running or queued, limit {}), continuing to queue builds",
                            Duration.ofNanos(waitedHereNanos).toSeconds(), builds, currentLimit);
                }
                return;
            }
            if (totalWaitedNanos >= maxTotalWaitNanos) {
                givenUp = true;
                log.warn("{} builds are still running or queued (limit {}) after this run waited {} min in total, queueing the rest of this run without waiting", builds,
                        currentLimit, Duration.ofNanos(totalWaitedNanos).toMinutes());
                return;
            }
            if (!waiting) {
                waiting = true;
                log.info("{} builds are running or queued, which is the limit of {} ({} % of the available build slots), waiting before queueing more builds", builds, currentLimit,
                        maxBuildSlotSharePercent);
            }
            long sleepStartedNanos = nanoClock.getAsLong();
            sleeper.sleep(POLL_INTERVAL);
            long sleptNanos = Math.max(0, nanoClock.getAsLong() - sleepStartedNanos);
            waitedHereNanos += sleptNanos;
            totalWaitedNanos += sleptNanos;
        }
    }

    /**
     * The builds that run on the build agents or wait in the queue for a free slot.
     */
    private int runningAndQueuedBuilds() {
        // The queue is read first: an agent moves a job from the queue to the running jobs, so a job that moves in between is
        // counted twice instead of not at all, which errs on the side of waiting.
        int queued = distributedDataAccessService.getQueuedJobsSize();
        return queued + distributedDataAccessService.getProcessingJobsSize();
    }

    /**
     * The number of running and queued builds from which the run waits, read again once the last reading is old.
     */
    private int buildLimit() {
        long nowNanos = nanoClock.getAsLong();
        if (!limitKnown || nowNanos - limitReadAtNanos >= BUILD_SLOTS_REFRESH_INTERVAL.toNanos()) {
            limit = limitFor(availableBuildSlots());
            limitKnown = true;
            limitReadAtNanos = nowNanos;
        }
        return limit;
    }

    private int limitFor(int buildSlots) {
        // Without a build agent nothing is taken from the queue, and waiting for it to shrink would only wait for an agent
        // to join. The jobs stay queued either way and are built once an agent is there, as they were before the throttle.
        if (buildSlots <= 0) {
            return NO_LIMIT;
        }
        // At least one build, so that a single slot (80 % of 1 rounds down to 0) does not stop the run for good.
        return (int) Math.max(1, (long) buildSlots * maxBuildSlotSharePercent / 100);
    }

    /**
     * The builds the build agents can run at the same time. A paused agent takes no job, so its slots do not count.
     */
    private int availableBuildSlots() {
        return distributedDataAccessService.getBuildAgentInformation().stream().filter(LocalCIBulkTriggerThrottle::takesJobs)
                .mapToInt(BuildAgentInformation::maxNumberOfConcurrentBuildJobs).sum();
    }

    private static boolean takesJobs(BuildAgentInformation agent) {
        return agent.status() != BuildAgentStatus.PAUSED && agent.status() != BuildAgentStatus.SELF_PAUSED;
    }
}
