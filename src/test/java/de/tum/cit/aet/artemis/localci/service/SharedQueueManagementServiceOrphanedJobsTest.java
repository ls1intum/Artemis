package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.core.config.DatabaseConfiguration;
import de.tum.cit.aet.artemis.core.service.ProfileService;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.listener.MapEntryRemovedEvent;
import de.tum.cit.aet.artemis.core.service.distributed.api.queue.DistributedQueue;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.localci.test_repository.BuildJobTestRepository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;

/**
 * Unit tests for taking over the build jobs of a build agent that disappeared.
 * <p>
 * When an agent dies mid-build its jobs stay in the processing map with nobody working on them. Nothing else notices:
 * the student waits for a result that will never arrive, and the job is not in the queue any more, so no other agent
 * picks it up. This sweep is the only thing that recovers those builds, which puts weight on the cases it must not get
 * wrong - re-queuing a job that another node already took over would build the same submission twice, and re-queuing a
 * job whose agent is merely slow to register would take the build away from an agent that is still running it.
 */
@ExtendWith(MockitoExtension.class)
class SharedQueueManagementServiceOrphanedJobsTest {

    private static final String VANISHED_AGENT = "agent-that-died";

    private static final String LIVE_AGENT = "agent-still-here";

    @Mock
    private BuildJobTestRepository buildJobRepository;

    @Mock
    private ProfileService profileService;

    @Mock
    private DistributedDataAccessService distributedDataAccessService;

    @Mock
    private LocalCIQueueWebsocketService localCIQueueWebsocketService;

    @Mock
    private DistributedQueue<BuildJobQueueItem> buildJobQueue;

    @Mock
    private DistributedMap<String, BuildJobQueueItem> processingJobs;

    @Mock
    private DatabaseConfiguration databaseConfiguration;

    private SharedQueueManagementService sharedQueueManagementService;

    @BeforeEach
    void setUp() {
        sharedQueueManagementService = new SharedQueueManagementService(databaseConfiguration, buildJobRepository, profileService, distributedDataAccessService,
                Optional.of(localCIQueueWebsocketService));
        lenient().when(distributedDataAccessService.isConnectedToCluster()).thenReturn(true);
        lenient().when(distributedDataAccessService.getDistributedProcessingJobs()).thenReturn(processingJobs);
        lenient().when(distributedDataAccessService.getDistributedBuildJobQueue()).thenReturn(buildJobQueue);
    }

    /**
     * @param startedAt when the agent began the build; jobs started within the grace period are left alone because their
     *                      agent may simply not have registered itself yet
     */
    private static BuildJobQueueItem jobOn(String agentName, String id, int retryCount, ZonedDateTime startedAt) {
        return new BuildJobQueueItem(id, id, new BuildAgentDTO(agentName, "127.0.0.1:5701", agentName), 10L, 1L, 3L, retryCount, 1, BuildStatus.BUILDING,
                new RepositoryInfo("repo", RepositoryType.USER, RepositoryType.USER, "assignment", "tests", "solution", new String[0], new String[0]),
                new JobTimingInfo(startedAt.minusMinutes(1), startedAt, null, null, 60),
                new BuildConfig(null, null, "commit", "commit", "commit", "main", null, null, false, false, List.of(), 0, null, null, null, null), null, null);
    }

    private static BuildJobQueueItem longRunningJobOn(String agentName, String id) {
        return jobOn(agentName, id, 0, ZonedDateTime.now().minusMinutes(10));
    }

    private static BuildAgentInformation agentInformation(String name) {
        return new BuildAgentInformation(new BuildAgentDTO(name, "127.0.0.1:5701", name), 1, 0, List.of(), null, "ssh-key", null, 0);
    }

    private void withProcessingJobs(BuildJobQueueItem... jobs) {
        lenient().when(distributedDataAccessService.getProcessingJobs()).thenReturn(new ArrayList<>(List.of(jobs)));
    }

    private void withRegisteredAgents(BuildAgentInformation... agents) {
        lenient().when(distributedDataAccessService.getBuildAgentInformation()).thenReturn(new ArrayList<>(List.of(agents)));
    }

    @Test
    void requeue_whenThisNodeIsNotConnectedToTheCluster_doesNothing() {
        // Without cluster membership the view of the agents is unreliable, and acting on it would re-queue live jobs.
        when(distributedDataAccessService.isConnectedToCluster()).thenReturn(false);

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        verifyNoInteractions(buildJobQueue, processingJobs, buildJobRepository);
    }

    @Test
    void requeue_whenEveryProcessingJobBelongsToARegisteredAgent_doesNothing() {
        withRegisteredAgents(agentInformation(LIVE_AGENT));
        withProcessingJobs(longRunningJobOn(LIVE_AGENT, "job-1"));

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        verify(buildJobQueue, never()).add(any());
        verify(distributedDataAccessService, never()).removeProcessingAttempt(any());
    }

    @Test
    void requeue_forAJobOfAnAgentThatIsGone_putsItBackOnTheQueueForAnyAgent() {
        withRegisteredAgents(agentInformation(LIVE_AGENT));
        withProcessingJobs(longRunningJobOn(VANISHED_AGENT, "orphan"));
        when(distributedDataAccessService.removeProcessingAttempt(argThat(job -> job != null && job.id().equals("orphan")))).thenReturn(true);

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        ArgumentCaptor<BuildJobQueueItem> requeued = ArgumentCaptor.captor();
        verify(buildJobQueue).add(requeued.capture());
        assertThat(requeued.getValue().id()).as("the retry keeps the job id, so the clone token stays valid").isEqualTo("orphan");
        assertThat(requeued.getValue().retryCount()).as("the retry count is raised so the job cannot be re-queued forever").isEqualTo(1);
        // The dead agent must not be named on the retry, otherwise no other agent would consider the job to be theirs.
        assertThat(requeued.getValue().buildAgent().name()).isEmpty();
        // Taking the job out of the processing map is what stops a second node from re-queuing it as well.
        verify(distributedDataAccessService).removeProcessingAttempt(argThat(job -> job.id().equals("orphan")));
    }

    @Test
    void requeue_forAJobThatAnotherNodeAlreadyTookOver_doesNotQueueItASecondTime() {
        // Every core node sees the same vanished agent, so the map removal is the only thing that decides who re-queues.
        withRegisteredAgents(agentInformation(LIVE_AGENT));
        withProcessingJobs(longRunningJobOn(VANISHED_AGENT, "orphan"));
        when(distributedDataAccessService.removeProcessingAttempt(argThat(job -> job != null && job.id().equals("orphan")))).thenReturn(false);

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        verify(buildJobQueue, never()).add(any());
        verify(buildJobRepository, never()).updateBuildJobStatus(anyString(), any());
    }

    @Test
    void requeue_forAJobThatHasAlreadyBeenRetriedTooOften_marksItFailedInsteadOfRetryingForever() {
        // A job that fails on every agent would otherwise circle the cluster forever and never produce a result for the student.
        withRegisteredAgents(agentInformation(LIVE_AGENT));
        withProcessingJobs(jobOn(VANISHED_AGENT, "hopeless", 5, ZonedDateTime.now().minusMinutes(10)));
        when(distributedDataAccessService.removeProcessingAttempt(argThat(job -> job != null && job.id().equals("hopeless")))).thenReturn(true);

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        verify(buildJobRepository).updateBuildJobStatus("hopeless", BuildStatus.FAILED);
        verify(buildJobQueue, never()).add(any());
    }

    @Test
    void requeue_leavesAJustStartedJobAlone() {
        // An agent that has only just come up may not be in the map yet; taking its fresh job away would kill a running build.
        withRegisteredAgents(agentInformation(LIVE_AGENT));
        withProcessingJobs(jobOn(VANISHED_AGENT, "just-started", 0, ZonedDateTime.now()));

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        verify(buildJobQueue, never()).add(any());
        verify(distributedDataAccessService, never()).removeProcessingAttempt(any());
    }

    @Test
    void requeue_forAJobThatNeverRecordedAStartDate_stillTakesItOver() {
        // A job with no start date has been sitting in the processing map since before the agent reported progress, so it is stuck.
        withRegisteredAgents(agentInformation(LIVE_AGENT));
        BuildJobQueueItem noStartDate = new BuildJobQueueItem("no-start", "no-start", new BuildAgentDTO(VANISHED_AGENT, "127.0.0.1:5701", VANISHED_AGENT), 10L, 1L, 3L, 0, 1,
                BuildStatus.BUILDING, new RepositoryInfo("repo", RepositoryType.USER, RepositoryType.USER, "assignment", "tests", "solution", new String[0], new String[0]),
                new JobTimingInfo(ZonedDateTime.now().minusMinutes(5), null, null, null, 60),
                new BuildConfig(null, null, "commit", "commit", "commit", "main", null, null, false, false, List.of(), 0, null, null, null, null), null, null);
        withProcessingJobs(noStartDate);
        when(distributedDataAccessService.removeProcessingAttempt(argThat(job -> job != null && job.id().equals("no-start")))).thenReturn(true);

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        verify(buildJobQueue).add(any());
    }

    @Test
    void requeue_whenOneJobCannotBeHandled_stillHandlesTheOthers() {
        // One unusable entry must not stop the sweep, or a single bad job would strand every other orphaned build.
        withRegisteredAgents(agentInformation(LIVE_AGENT));
        withProcessingJobs(longRunningJobOn(VANISHED_AGENT, "explodes"), longRunningJobOn(VANISHED_AGENT, "recoverable"));
        when(distributedDataAccessService.removeProcessingAttempt(argThat(job -> job != null && job.id().equals("explodes"))))
                .thenThrow(new IllegalStateException("the distributed map is unavailable"));
        when(distributedDataAccessService.removeProcessingAttempt(argThat(job -> job != null && job.id().equals("recoverable")))).thenReturn(true);

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        ArgumentCaptor<BuildJobQueueItem> requeued = ArgumentCaptor.captor();
        verify(buildJobQueue).add(requeued.capture());
        assertThat(requeued.getValue().id()).isEqualTo("recoverable");
    }

    @Test
    void delayedRemovalEventRetriesOnlyJobsOfTheRemovedProcess() {
        var old = agentInformation(LIVE_AGENT);
        var replacement = new BuildAgentInformation(new BuildAgentDTO(LIVE_AGENT, "new-process", "Replacement"), 1, 0, List.of(), null, null, null, 0);
        var oldJob = longRunningJobOn(LIVE_AGENT, "old-job");
        var newJob = new BuildJobQueueItem(longRunningJobOn(LIVE_AGENT, "new-job"), replacement.buildAgent(), 0);
        DistributedMap<String, BuildAgentInformation> registrations = new LocalDataProviderService().getMap("agents");
        registrations.put(LIVE_AGENT, replacement);
        when(distributedDataAccessService.getDistributedBuildAgentInformation()).thenReturn(registrations);
        when(distributedDataAccessService.removeProcessingAttempt(oldJob)).thenReturn(true);
        withProcessingJobs(oldJob, newJob);

        sharedQueueManagementService.new BuildAgentListener().entryRemoved(new MapEntryRemovedEvent<>(LIVE_AGENT, old));

        verify(distributedDataAccessService).removeProcessingAttempt(oldJob);
        verify(distributedDataAccessService, never()).removeProcessingAttempt(newJob);
    }

    @Test
    void delayedRemovalEventAfterRejoiningWithConfiguredNameKeepsLiveJobs() {
        var rejoined = agentInformation(LIVE_AGENT);
        DistributedMap<String, BuildAgentInformation> registrations = new LocalDataProviderService().getMap("agents");
        registrations.put(LIVE_AGENT, rejoined);
        when(distributedDataAccessService.getDistributedBuildAgentInformation()).thenReturn(registrations);
        withProcessingJobs(longRunningJobOn(LIVE_AGENT, "live-job"));

        sharedQueueManagementService.new BuildAgentListener().entryRemoved(new MapEntryRemovedEvent<>(LIVE_AGENT, rejoined));

        verify(distributedDataAccessService, never()).removeProcessingAttempt(any());
    }

    @Test
    void sweepRecoversOldProcessJobsEvenWhenAReplacementHasTheSameName() {
        var oldJob = longRunningJobOn(LIVE_AGENT, "old-job");
        var replacement = new BuildAgentInformation(new BuildAgentDTO(LIVE_AGENT, "new-process", "Replacement"), 1, 0, List.of(), null, null, null, 0);
        withProcessingJobs(oldJob);
        withRegisteredAgents(replacement);
        when(distributedDataAccessService.removeProcessingAttempt(oldJob)).thenReturn(true);

        sharedQueueManagementService.requeueJobsOfVanishedAgents();

        verify(distributedDataAccessService).removeProcessingAttempt(oldJob);
        verify(buildJobQueue).add(any());
    }

    @Test
    void disconnectKeepsReplacementThatRegisteredWhileMembershipWasChecked() {
        var old = agentInformation(LIVE_AGENT);
        var replacement = new BuildAgentInformation(new BuildAgentDTO(LIVE_AGENT, "new-process", "Replacement"), 1, 0, List.of(), null, null, null, 0);
        DistributedMap<String, BuildAgentInformation> registrations = new LocalDataProviderService().getMap("agents");
        registrations.put(LIVE_AGENT, old);
        when(distributedDataAccessService.getDistributedBuildAgentInformation()).thenReturn(registrations);
        doCallRealMethod().when(distributedDataAccessService).removeBuildAgentRegistration(LIVE_AGENT, old.buildAgent().memberAddress(), true);
        when(distributedDataAccessService.getClusterMemberAddresses()).thenAnswer(_ -> {
            registrations.put(LIVE_AGENT, replacement);
            return Set.of("core", "new-process");
        });

        sharedQueueManagementService.handleClientDisconnection(old.buildAgent().memberAddress());

        assertThat(registrations.get(LIVE_AGENT)).isEqualTo(replacement);
    }

    @Test
    void isSubmissionProcessing_reportsTheTimingOfTheBuildThatIsRunningForThatCommit() {
        ZonedDateTime startedAt = ZonedDateTime.now().minusSeconds(30);
        BuildJobQueueItem running = new BuildJobQueueItem("job", "job", new BuildAgentDTO(LIVE_AGENT, "127.0.0.1:5701", LIVE_AGENT), 10L, 1L, 3L, 0, 1, BuildStatus.BUILDING,
                new RepositoryInfo("repo", RepositoryType.USER, RepositoryType.USER, "assignment", "tests", "solution", new String[0], new String[0]),
                new JobTimingInfo(startedAt.minusSeconds(5), startedAt, null, startedAt.plusSeconds(60), 60),
                new BuildConfig(null, null, "abc123", "abc123", "commit", "main", null, null, false, false, List.of(), 0, null, null, null, null), null, null);
        withProcessingJobs(running);

        var timing = sharedQueueManagementService.isSubmissionProcessing(10L, "abc123");

        assertThat(timing).isNotNull();
        assertThat(timing.buildStartDate()).isEqualTo(startedAt);
        assertThat(timing.estimatedCompletionDate()).isEqualTo(startedAt.plusSeconds(60));
    }

    @Test
    void isSubmissionProcessing_forADifferentCommitOfTheSameParticipation_reportsNothing() {
        // A student who pushed again must not be shown the progress of the build of their previous commit.
        withProcessingJobs(longRunningJobOn(LIVE_AGENT, "job"));

        assertThat(sharedQueueManagementService.isSubmissionProcessing(10L, "a-different-commit")).isNull();
    }

    @Test
    void isSubmissionProcessing_whenNothingOfThatParticipationIsRunning_reportsNothing() {
        withProcessingJobs();

        assertThat(sharedQueueManagementService.isSubmissionProcessing(10L, "commit")).isNull();
    }
}
