package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;

/**
 * Unit tests for the wait that keeps a bulk trigger from taking more than its share of the build slots.
 * <p>
 * What matters is when the run waits and, as much, when it does not: a run that waited on an agentless cluster or on an
 * unreadable queue, or that never stopped waiting, would leave an instructor's participations unbuilt, and nothing
 * retries a build that was not triggered. Time is a fake clock that the fake sleep advances, so nothing here waits.
 */
@ExtendWith(MockitoExtension.class)
class LocalCIBulkTriggerThrottleTest {

    private static final int MAX_BUILD_SLOT_SHARE_PERCENT = 80;

    private static final Duration MAX_TOTAL_WAIT = Duration.ofMinutes(1);

    @Mock
    private DistributedDataAccessService distributedDataAccessService;

    private final AtomicLong nowNanos = new AtomicLong();

    private final List<Duration> sleeps = new ArrayList<>();

    private LocalCIBulkTriggerThrottle throttle;

    @BeforeEach
    void setUp() {
        throttle = throttleWith(MAX_BUILD_SLOT_SHARE_PERCENT, MAX_TOTAL_WAIT, this::advanceClock);
    }

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    private void advanceClock(Duration duration) {
        sleeps.add(duration);
        nowNanos.addAndGet(duration.toNanos());
    }

    private LocalCIBulkTriggerThrottle throttleWith(int sharePercent, Duration maxTotalWait, LocalCIBulkTriggerThrottle.Sleeper sleeper) {
        return new LocalCIBulkTriggerThrottle(distributedDataAccessService, sharePercent, maxTotalWait, nowNanos::get, sleeper);
    }

    private static BuildAgentInformation agent(int maxConcurrentBuildJobs, @Nullable BuildAgentStatus status) {
        return new BuildAgentInformation(new BuildAgentDTO("agent", "address", "Agent"), maxConcurrentBuildJobs, 0, List.of(), status, null, null, 0);
    }

    private void givenAgents(BuildAgentInformation... agents) {
        when(distributedDataAccessService.getBuildAgentInformation()).thenReturn(List.of(agents));
    }

    private void givenBuilds(int running, int queued) {
        when(distributedDataAccessService.getProcessingJobsSize()).thenReturn(running);
        when(distributedDataAccessService.getQueuedJobsSize()).thenReturn(queued);
    }

    @Test
    void awaitCapacity_withoutBuildAgents_doesNotWaitOrLookAtTheBuilds() {
        // Nothing is taken from the queue then, so waiting for it to shrink would wait for an agent to turn up.
        givenAgents();

        throttle.awaitCapacity();

        assertThat(sleeps).isEmpty();
        verify(distributedDataAccessService, never()).getQueuedJobsSize();
        verify(distributedDataAccessService, never()).getProcessingJobsSize();
    }

    @Test
    void awaitCapacity_whenAllBuildAgentsArePaused_doesNotWait() {
        givenAgents(agent(4, BuildAgentStatus.PAUSED), agent(4, BuildAgentStatus.SELF_PAUSED));

        throttle.awaitCapacity();

        assertThat(sleeps).isEmpty();
        verify(distributedDataAccessService, never()).getQueuedJobsSize();
        verify(distributedDataAccessService, never()).getProcessingJobsSize();
    }

    @Test
    void awaitCapacity_belowTheShare_doesNotWait() {
        // Ten slots at 80 % allow eight builds, running and queued together.
        givenAgents(agent(10, BuildAgentStatus.ACTIVE));
        givenBuilds(5, 2);

        throttle.awaitCapacity();

        assertThat(sleeps).isEmpty();
    }

    @Test
    void awaitCapacity_whenRunningBuildsTakeTheShareAndTheQueueIsEmpty_waitsUntilABuildFinishes() {
        // The queue is empty, but the share of the slots is taken: the run must not queue builds that would push out students.
        givenAgents(agent(10, BuildAgentStatus.ACTIVE));
        when(distributedDataAccessService.getProcessingJobsSize()).thenReturn(8, 8, 7);
        when(distributedDataAccessService.getQueuedJobsSize()).thenReturn(0);

        throttle.awaitCapacity();

        assertThat(sleeps).containsExactly(LocalCIBulkTriggerThrottle.POLL_INTERVAL, LocalCIBulkTriggerThrottle.POLL_INTERVAL);
        verify(distributedDataAccessService, times(3)).getProcessingJobsSize();
    }

    @Test
    void awaitCapacity_countsRunningAndQueuedBuildsTogether() {
        givenAgents(agent(10, BuildAgentStatus.ACTIVE));
        givenBuilds(6, 1);

        throttle.awaitCapacity();

        assertThat(sleeps).as("7 builds are below the limit of 8").isEmpty();
        verify(distributedDataAccessService).getProcessingJobsSize();
        verify(distributedDataAccessService).getQueuedJobsSize();

        when(distributedDataAccessService.getProcessingJobsSize()).thenReturn(6, 6);
        when(distributedDataAccessService.getQueuedJobsSize()).thenReturn(2, 1);

        throttle.awaitCapacity();

        assertThat(sleeps).as("6 running and 2 queued builds are the limit").hasSize(1);
    }

    @Test
    void awaitCapacity_countsTheSlotsOfAllBuildAgentsThatTakeJobs() {
        // 4 + 2 slots count, the two paused agents do not: 80 % of 6 slots is 4 builds. An agent without a status takes jobs.
        givenAgents(agent(4, BuildAgentStatus.ACTIVE), agent(2, null), agent(10, BuildAgentStatus.PAUSED), agent(10, BuildAgentStatus.SELF_PAUSED));
        givenBuilds(3, 0);

        throttle.awaitCapacity();

        assertThat(sleeps).as("3 builds are below the limit of 4").isEmpty();
        verify(distributedDataAccessService).getProcessingJobsSize();

        when(distributedDataAccessService.getProcessingJobsSize()).thenReturn(4, 3);

        throttle.awaitCapacity();

        assertThat(sleeps).as("4 builds are the limit").hasSize(1);
    }

    @Test
    void awaitCapacity_withASingleSlot_stillLetsOneBuildRun() {
        // 80 % of one slot rounds down to 0, which would stop the run for good.
        givenAgents(agent(1, BuildAgentStatus.ACTIVE));
        givenBuilds(0, 0);

        throttle.awaitCapacity();

        assertThat(sleeps).isEmpty();
        verify(distributedDataAccessService).getProcessingJobsSize();

        when(distributedDataAccessService.getProcessingJobsSize()).thenReturn(1, 0);

        throttle.awaitCapacity();

        assertThat(sleeps).as("one running build is the limit").hasSize(1);
    }

    @Test
    void awaitCapacity_withAFullShare_usesEverySlot() {
        var fullShare = throttleWith(100, MAX_TOTAL_WAIT, this::advanceClock);
        givenAgents(agent(10, BuildAgentStatus.ACTIVE));
        givenBuilds(9, 0);

        fullShare.awaitCapacity();

        assertThat(sleeps).as("9 of 10 slots are below a share of 100 %").isEmpty();
        verify(distributedDataAccessService).getProcessingJobsSize();

        when(distributedDataAccessService.getProcessingJobsSize()).thenReturn(10, 9);

        fullShare.awaitCapacity();

        assertThat(sleeps).as("10 of 10 slots are the limit").hasSize(1);
    }

    @Test
    void awaitCapacity_readsTheBuildAgentsOnlyOnceWithinTheRefreshInterval() {
        givenAgents(agent(10, BuildAgentStatus.ACTIVE));
        givenBuilds(0, 0);

        throttle.awaitCapacity();
        throttle.awaitCapacity();
        throttle.awaitCapacity();

        verify(distributedDataAccessService, times(1)).getBuildAgentInformation();

        nowNanos.addAndGet(LocalCIBulkTriggerThrottle.BUILD_SLOTS_REFRESH_INTERVAL.toNanos());
        throttle.awaitCapacity();

        verify(distributedDataAccessService, times(2)).getBuildAgentInformation();
    }

    @Test
    void awaitCapacity_whileWaiting_noticesBuildAgentsThatJoinedInTheMeantime() {
        // Two slots allow one build and five are running. Once the slots are read again, ten slots allow eight.
        when(distributedDataAccessService.getBuildAgentInformation()).thenReturn(List.of(agent(2, BuildAgentStatus.ACTIVE)), List.of(agent(10, BuildAgentStatus.ACTIVE)));
        givenBuilds(5, 0);

        throttle.awaitCapacity();

        // Six polls of five seconds pass before the thirty second old reading is replaced.
        assertThat(sleeps).hasSize(6);
    }

    @Test
    void awaitCapacity_afterWaitingTooLong_queuesWithoutWaitingForTheRestOfTheRun() {
        givenAgents(agent(1, BuildAgentStatus.ACTIVE));
        givenBuilds(1, 49);
        var shortBudget = throttleWith(MAX_BUILD_SLOT_SHARE_PERCENT, Duration.ofSeconds(12), this::advanceClock);

        shortBudget.awaitCapacity();

        // After 5 s and 10 s the budget of 12 s is not used up, after 15 s it is.
        assertThat(sleeps).hasSize(3);

        shortBudget.awaitCapacity();
        shortBudget.awaitCapacity();

        assertThat(sleeps).as("the run does not wait again").hasSize(3);
        verify(distributedDataAccessService, times(4)).getQueuedJobsSize();
    }

    @Test
    void awaitCapacity_whenInterrupted_returnsAndDoesNotWaitAgain() {
        givenAgents(agent(1, BuildAgentStatus.ACTIVE));
        givenBuilds(1, 49);
        var interrupted = throttleWith(MAX_BUILD_SLOT_SHARE_PERCENT, MAX_TOTAL_WAIT, duration -> {
            sleeps.add(duration);
            throw new InterruptedException("shutting down");
        });

        assertThatCode(interrupted::awaitCapacity).doesNotThrowAnyException();
        interrupted.awaitCapacity();

        assertThat(sleeps).as("the second call does not sleep").hasSize(1);
        assertThat(Thread.currentThread().isInterrupted()).as("the caller must observe cancellation after queueing the remaining builds").isTrue();
    }

    @Test
    void awaitCapacity_whenTheQueueCannotBeRead_returnsAndLooksAgainNextTime() {
        givenAgents(agent(10, BuildAgentStatus.ACTIVE));
        when(distributedDataAccessService.getQueuedJobsSize()).thenThrow(new IllegalStateException("not connected")).thenReturn(0);
        when(distributedDataAccessService.getProcessingJobsSize()).thenReturn(8, 0);

        assertThatCode(throttle::awaitCapacity).doesNotThrowAnyException();

        assertThat(sleeps).isEmpty();

        throttle.awaitCapacity();

        assertThat(sleeps).as("the next call sees the slots taken and waits for them").hasSize(1);
    }

    @Test
    void awaitCapacity_whenTheRunningJobsCannotBeRead_returnsAndLooksAgainNextTime() {
        givenAgents(agent(10, BuildAgentStatus.ACTIVE));
        when(distributedDataAccessService.getQueuedJobsSize()).thenReturn(0);
        when(distributedDataAccessService.getProcessingJobsSize()).thenThrow(new IllegalStateException("not connected")).thenReturn(8, 0);

        assertThatCode(throttle::awaitCapacity).doesNotThrowAnyException();

        assertThat(sleeps).isEmpty();

        throttle.awaitCapacity();

        assertThat(sleeps).as("the next call sees the slots taken and waits for them").hasSize(1);
    }

    @Test
    void awaitCapacity_whenTheBuildAgentsCannotBeRead_returnsAndReadsThemAgainNextTime() {
        when(distributedDataAccessService.getBuildAgentInformation()).thenThrow(new IllegalStateException("not connected")).thenReturn(List.of(agent(10, BuildAgentStatus.ACTIVE)));
        givenBuilds(0, 0);

        assertThatCode(throttle::awaitCapacity).doesNotThrowAnyException();

        verify(distributedDataAccessService, never()).getQueuedJobsSize();

        throttle.awaitCapacity();

        verify(distributedDataAccessService, times(2)).getBuildAgentInformation();
        verify(distributedDataAccessService).getQueuedJobsSize();
    }
}
