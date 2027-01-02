package de.tum.cit.aet.artemis.buildagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.core.service.distributed.api.topic.DistributedTopic;
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;

class GradleContainerPoolServiceTest {

    private static final String IMAGE = "registry:5000/grader:1";

    private static final Path TEST_REPOSITORY = Path.of("tests");

    private final BuildAgentConfiguration agent = mock();

    private final BuildJobContainerService containers = mock();

    private final BuildJobManagementService jobs = mock();

    private final SharedQueueProcessingService queue = mock();

    private GradleContainerPoolService pool;

    @BeforeEach
    void setUp() {
        when(agent.isDockerAvailable()).thenReturn(true);
        when(agent.getThreadPoolSize()).thenReturn(2);
        when(jobs.getRunningBuildJobIds()).thenReturn(Set.of());
        when(containers.prepareGradleContainer(startsWith("ci-gradle-prewarm-"), eq(GradleWarmup.initial(IMAGE)), any())).thenReturn("first", "second");
        when(containers.matchesGradleContainerConfig(any())).thenReturn(true);
        when(containers.gradleWrapper(TEST_REPOSITORY)).thenReturn(GradleGradingWrapper.GRADLE_9_9_4);
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, mock(), 10, IMAGE, "ci-");
    }

    @AfterEach
    void tearDown() {
        pool.shutdown();
    }

    @ParameterizedTest
    @CsvSource({ "0,grader:1", "3,registry:5000/grader", "1,''", "1,'grader:1,registry:5000/grader'", "2,'grader:1,'", "1,grader@sha256:abc", "1,grader:*" })
    void disabledOrUnversionedPoolDoesNoWork(int size, String image) {
        pool.shutdown();
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, mock(), size, image, "ci-");
        pool.start();
        pool.maintain(Instant.now());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        verifyNoInteractions(containers);
    }

    @Test
    void approvedDigestRequiresAnExactMatch() {
        String digest = "grader@sha256:" + "a".repeat(64);
        pool.shutdown();
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, mock(), 1, digest, "ci-");
        when(containers.prepareGradleContainer(anyString(), eq(GradleWarmup.initial(digest)), any())).thenReturn("pinned");
        pool.maintain(Instant.now());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        assertThat(pool.claim(scriptJob(markedScript("standard"), digest, false, null), "ci-job", TEST_REPOSITORY)).isEqualTo("pinned");
    }

    @ParameterizedTest
    @CsvSource({ "java25-3,GRADLE_9_8_0,split", "java25-7,GRADLE_9_9_2,split-analysis" })
    void onePoolFollowsTheMostFrequentCompatibleProfile(String tag, GradleGradingWrapper wrapper, String script) {
        String earlier = "ls1tum/artemis-maven-template:" + tag;
        pool.shutdown();
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, mock(), 1, IMAGE + ", " + earlier, "ci-");
        var expected = new GradleWarmup(earlier, wrapper, false);
        assertThat(GradleWarmup.initial(earlier).wrapper()).isEqualTo(wrapper);
        when(containers.prepareGradleContainer(anyString(), eq(expected), any())).thenReturn("earlier");
        when(containers.gradleWrapper(TEST_REPOSITORY)).thenReturn(wrapper, wrapper, GradleGradingWrapper.GRADLE_9_9_4, wrapper);
        var previousJob = scriptJob(markedScript(script), earlier, script.endsWith("analysis"), null);
        pool.maintain(Instant.now());
        // A miss still counts towards demand. A spare for the first image cannot grade an older exercise.
        assertThat(pool.claim(previousJob, "ci-old", TEST_REPOSITORY)).isNull();
        assertThat(pool.claim(previousJob, "ci-old", TEST_REPOSITORY)).isNull();
        await().untilAsserted(() -> {
            pool.maintain(Instant.now());
            verify(containers).prepareGradleContainer(anyString(), eq(expected), any());
        });
        assertThat(pool.claim(gradleJob(), "ci-new", TEST_REPOSITORY)).isNull();
        pool.maintain(Instant.now());
        assertThat(pool.claim(previousJob, "ci-old", TEST_REPOSITORY)).isEqualTo("earlier");
        pool.drain();
        verify(containers).stopUnresponsiveContainer("first");
        verify(containers, never()).stopUnresponsiveContainer("earlier");
    }

    @Test
    void tunesOnlyTheVerifiedLegacySplitPlan() {
        String image = "ls1tum/artemis-maven-template:java25-7";
        var script = markedScript("split");
        var job = scriptJob(script, image, false, null);
        assertThat(GradleWarmup.forJob(job, GradleGradingWrapper.GRADLE_9_9_2)).isEqualTo(new GradleWarmup(image, GradleGradingWrapper.GRADLE_9_9_2, true));
        assertThat(GradleWarmup.forJob(job, GradleGradingWrapper.GRADLE_9_9_4)).isNull();
        assertThat(GradleWarmup.tuneLegacyScript(job)).isTrue();
        assertThat(GradleWarmup.tuneLegacyScript(scriptJob(script + "echo custom", image, false, null))).isFalse();
        assertThat(GradleWarmup.tuneLegacyScript(scriptJob(script, image, false, new DockerRunConfig(List.of("JAVA_TOOL_OPTIONS=-Xmx384m"), null, 0, 0, 0)))).isFalse();
        assertThat(GradleWarmup.tuneLegacyScript(scriptJob(script, IMAGE, false, null))).isFalse();
    }

    @Test
    void sameImageNeverSharesDaemonsAcrossJvmSettingsOrWrappers() {
        when(containers.gradleWrapper(TEST_REPOSITORY)).thenReturn(GradleGradingWrapper.GRADLE_9_9_4, GradleGradingWrapper.GRADLE_9_8_0, GradleGradingWrapper.GRADLE_9_9_4);
        var untuned = new GradleWarmup(IMAGE, GradleGradingWrapper.GRADLE_9_9_4, false);
        when(containers.prepareGradleContainer(anyString(), eq(untuned), any())).thenReturn("untuned");
        pool.maintain(Instant.now());
        var earlier = scriptJob(markedScript("split"), IMAGE, false, null);
        assertThat(pool.claim(earlier, "ci-one", TEST_REPOSITORY)).isNull();
        await().untilAsserted(() -> {
            pool.maintain(Instant.now());
            verify(containers).prepareGradleContainer(anyString(), eq(untuned), any());
        });
        assertThat(pool.claim(earlier, "ci-two", TEST_REPOSITORY)).isNull();
        assertThat(pool.claim(gradleJob(), "ci-three", TEST_REPOSITORY)).isNull();
        // Equal frequencies favor the last job.
        await().untilAsserted(() -> {
            pool.maintain(Instant.now());
            verify(containers, times(2)).prepareGradleContainer(anyString(), eq(GradleWarmup.initial(IMAGE)), any());
        });
        assertThat(pool.claim(gradleJob(), "ci-four", TEST_REPOSITORY)).isEqualTo("second");
        pool.drain();
        verify(containers).stopUnresponsiveContainer("untuned");
    }

    @Test
    void countsAllApprovedJobsInTheLastDay() {
        var earlier = scriptJob(markedScript("split"), IMAGE, false, null);
        var tuned = scriptJob(markedScript("standard-analysis"), IMAGE, true, null);
        var custom = scriptJob(markedScript("split") + "echo changed", IMAGE, false, null);
        var mismatched = scriptJob(markedScript("split-analysis"), IMAGE, false, null);
        var env = new DockerRunConfig(List.of("JAVA_TOOL_OPTIONS=" + BuildConfig.GRADLE_PREWARM_JVM_OPTIONS), null, 0, 0, 0);
        var override = scriptJob(markedScript("split"), IMAGE, false, env);
        var untuned = new GradleWarmup(IMAGE, GradleGradingWrapper.GRADLE_9_9_4, false);
        when(containers.prepareGradleContainer(anyString(), eq(untuned), any())).thenReturn("untuned");
        for (int i = 0; i < 33; i++) {
            pool.claim(earlier, "ci-job", TEST_REPOSITORY);
        }
        for (int i = 0; i < 16; i++) {
            pool.claim(tuned, "ci-job", TEST_REPOSITORY);
        }
        for (var job : List.of(custom, mismatched, override)) {
            assertThat(pool.claim(job, "ci-job", TEST_REPOSITORY)).isNull();
        }
        pool.maintain(Instant.now());
        assertThat(pool.claim(earlier, "ci-job", TEST_REPOSITORY)).isEqualTo("untuned");
        pool.maintain(Instant.now().plus(Duration.ofHours(24)));
        assertThat(pool.claim(tuned, "ci-job", TEST_REPOSITORY)).isEqualTo("first");
    }

    @Test
    void reportsCapacityWhileWarmupBlocksThePreparationWorker() throws InterruptedException {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var reported = new CountDownLatch(1);
        var distributed = mock(DistributedDataAccessService.class);
        DistributedTopic<String> topic = mock();
        when(distributed.getGradleImageRankingTopic()).thenReturn(topic);
        doAnswer(call -> {
            if (started.getCount() == 0) {
                reported.countDown();
            }
            return null;
        }).when(topic).publish(startsWith("pool YWdlbnQ 1 "));
        when(containers.prepareGradleContainer(anyString(), any(), any())).thenAnswer(call -> {
            started.countDown();
            release.await(20, TimeUnit.SECONDS);
            return "container";
        });
        pool.shutdown();
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, distributed, 1, IMAGE, "ci-");
        ReflectionTestUtils.setField(pool, "agentName", "agent");
        try {
            pool.start();
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(reported.await(8, TimeUnit.SECONDS)).isTrue();
        }
        finally {
            release.countDown();
        }
    }

    @Test
    void respectsFleetAllocationsAndOnlyYieldsUntilACompatibleSpareIsReady() {
        ReflectionTestUtils.setField(pool, "agentName", "agent");
        var now = Instant.now();
        var job = scriptJob(markedScript("standard"), IMAGE, false, null);
        pool.updateRanking(IMAGE + ",outside:1,,v1 1:YWdlbnQ 0:b3RoZXI", now);
        pool.maintain(now);
        verify(containers, never()).prepareGradleContainer(anyString(), any(), any());
        assertThat(pool.yieldToWarmAgent(job)).isFalse();
        pool.updateRanking("pool b3RoZXI 1 " + IMAGE + " -" + IMAGE, now);
        assertThat(pool.yieldToWarmAgent(job)).isFalse();
        pool.updateRanking("pool b3RoZXI 1 " + IMAGE + " +" + IMAGE, now.minusSeconds(16));
        assertThat(pool.yieldToWarmAgent(job)).isFalse();
        pool.updateRanking("pool b3RoZXI 1 " + IMAGE + " +" + IMAGE, now);
        assertThat(pool.yieldToWarmAgent(job)).isTrue();
        assertThat(pool.yieldToWarmAgent(scriptJob(markedScript("standard") + "echo custom", IMAGE, false, null))).isFalse();

        pool.updateRanking(IMAGE + ",,,v1 0:YWdlbnQ 0:b3RoZXI", now);
        pool.maintain(now);
        pool.maintain(now);
        verify(containers).prepareGradleContainer(anyString(), any(), any());
        assertThat(pool.yieldToWarmAgent(job)).isFalse();
        assertThat(pool.claim(job, "ci-job", TEST_REPOSITORY)).isEqualTo("first");
        assertThat(pool.yieldToWarmAgent(job)).isTrue();

        pool.updateRanking(IMAGE + ",,,v1", now);
        pool.maintain(now);
        verify(containers).prepareGradleContainer(anyString(), any(), any());
        assertThat(pool.yieldToWarmAgent(job)).isFalse();
        pool.updateRanking(IMAGE + ",,,v1 0:b3RoZXI", now.minus(Duration.ofMinutes(10)));
        assertThat(pool.yieldToWarmAgent(job)).isFalse();
        pool.maintain(now);
        verify(containers, times(2)).prepareGradleContainer(anyString(), any(), any());
    }

    @Test
    void replenishesAfterTheLastJobWithoutWaitingForThePeriodicCheck() {
        pool.maintain(Instant.now());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isEqualTo("first");
        pool.release("first");
        pool.replenish();
        await().untilAsserted(() -> assertThat(pool.protectsFromCleanup("second", "ci-idle", Instant.now())).isTrue());
    }

    @Test
    void releasesIdleCapacityOnDiskPressure() {
        pool.maintain(Instant.now());
        ReflectionTestUtils.setField(pool, "diskReserveMiB", Integer.MAX_VALUE);
        pool.maintain(Instant.now());
        await().untilAsserted(() -> verify(containers).stopUnresponsiveContainer("first"));
        verify(containers).prepareGradleContainer(anyString(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({ "511,-1", "512,0", "1023,0", "1024,1", "1536,2" })
    void leavesMemoryForTheHost(long availableMiB, int extra) {
        assertThat(GradleContainerPoolService.additionalSpares(availableMiB * 1024)).isEqualTo(extra);
    }

    @Test
    void prefersApprovedFleetDemandUntilItExpires() throws InterruptedException {
        pool.shutdown();
        var now = Instant.now();
        var other = "grader:2";
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, mock(), 1, IMAGE + "," + other, "ci-");
        when(containers.prepareGradleContainer(anyString(), eq(GradleWarmup.initial(other)), any())).thenReturn("fleet");
        pool.claim(scriptJob(markedScript("standard"), IMAGE, false, null), "ci-local", TEST_REPOSITORY);
        pool.updateRanking("outside:1," + other + "," + IMAGE, now);
        pool.maintain(now);
        verify(containers).prepareGradleContainer(anyString(), eq(GradleWarmup.initial(other)), any());
        verify(containers, never()).prepareGradleContainer(anyString(), eq(GradleWarmup.initial("outside:1")), any());
        var stopping = new CountDownLatch(1);
        var allowStop = new CountDownLatch(1);
        doAnswer(invocation -> {
            stopping.countDown();
            allowStop.await();
            return null;
        }).when(containers).stopUnresponsiveContainer("fleet");
        var expired = now.plus(Duration.ofMinutes(10));
        try {
            pool.maintain(expired);
            assertThat(stopping.await(5, TimeUnit.SECONDS)).isTrue();
            pool.maintain(expired);
            verify(containers, never()).prepareGradleContainer(anyString(), eq(GradleWarmup.initial(IMAGE)), any());
        }
        finally {
            allowStop.countDown();
        }
        await().untilAsserted(() -> {
            pool.maintain(expired);
            verify(containers).prepareGradleContainer(anyString(), eq(GradleWarmup.initial(IMAGE)), any());
        });
    }

    @Test
    void ranksThreeImagesWithinTheSharedBudgetAndClaimsByExactProfile() {
        pool.shutdown();
        when(agent.getThreadPoolSize()).thenReturn(3);
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, mock(), 3, "grader:1,grader:2,grader:3,grader:4", "ci-");
        for (int i = 1; i <= 4; i++) {
            var image = "grader:" + i;
            when(containers.prepareGradleContainer(anyString(), eq(GradleWarmup.initial(image)), any())).thenReturn(image);
            for (int j = 0; j < i; j++) {
                pool.claim(scriptJob(markedScript("standard"), image, false, null), "ci-job", TEST_REPOSITORY);
            }
        }
        // Split demand for one image across two different JVM profiles.
        for (int i = 0; i < 2; i++) {
            pool.claim(scriptJob(markedScript("split"), "grader:3", false, null), "ci-job", TEST_REPOSITORY);
        }
        pool.maintain(Instant.now());
        verify(containers).prepareGradleContainer(anyString(), eq(GradleWarmup.initial("grader:3")), any());
        pool.maintain(Instant.now());
        pool.maintain(Instant.now());
        pool.maintain(Instant.now());
        verify(containers, times(3)).prepareGradleContainer(anyString(), any(), any());
        for (String image : List.of("grader:2", "grader:4", "grader:3")) {
            assertThat(pool.claim(scriptJob(markedScript("standard"), image, false, null), "ci-job", TEST_REPOSITORY)).isEqualTo(image);
        }
        assertThat(pool.claim(scriptJob(markedScript("standard"), "grader:1", false, null), "ci-job", TEST_REPOSITORY)).isNull();
    }

    @Test
    void diskPressureDiscardsOnlyUnusedSpares() {
        pool.maintain(Instant.now());
        pool.maintain(Instant.now());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isEqualTo("first");
        pool.discardIdleContainers();
        pool.drain();
        verify(containers).stopUnresponsiveContainer("second");
        verify(containers, never()).stopUnresponsiveContainer("first");
        assertThat(pool.protectsFromCleanup("first", "ci-job", Instant.EPOCH)).isTrue();
    }

    private BuildConfig scriptJob(String script, String image, boolean analysis, DockerRunConfig run) {
        return new BuildConfig(script, image, null, null, null, null, ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, analysis, false, null, 0, null, null, null, run);
    }

    @Test
    void keepsSparesForTwoJobsThatAreStillPullingAndAdoptsEachOnlyOnce() {
        pool.maintain(Instant.now());
        pool.maintain(Instant.now());
        pool.maintain(Instant.now());
        verify(containers, times(2)).prepareGradleContainer(anyString(), eq(GradleWarmup.initial(IMAGE)), any());
        when(jobs.getRunningBuildJobIds()).thenReturn(Set.of("one", "two"));
        pool.maintain(Instant.now());

        BuildConfig config = gradleJob();
        doAnswer(invocation -> {
            assertThat(pool.protectsFromCleanup("first", "/ci-gradle-prewarm-old-snapshot", Instant.EPOCH)).isTrue();
            return null;
        }).when(containers).adoptGradleContainer("first", "ci-one");
        assertThat(pool.claim(config, "ci-one", TEST_REPOSITORY)).isEqualTo("first");
        assertThat(pool.claim(config, "ci-two", TEST_REPOSITORY)).isEqualTo("second");
        assertThat(pool.claim(config, "ci-one", TEST_REPOSITORY)).isNull();
        verify(containers, times(3)).matchesGradleContainerConfig(null);
        assertThat(pool.protectsFromCleanup("first", "/ci-one", Instant.now().plusSeconds(5))).isFalse();
        pool.release("first");
        assertThat(pool.protectsFromCleanup("first", "/ci-one", Instant.EPOCH)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({ "JAVA,MAVEN_MAVEN,registry:5000/grader:1", "PYTHON,PLAIN_GRADLE,registry:5000/grader:1", "JAVA,PLAIN_GRADLE,grader:other", "JAVA,,registry:5000/grader:1" })
    void coldBuildDisplacesItsSpare(ProgrammingLanguage language, ProjectType project, String image) {
        when(agent.getThreadPoolSize()).thenReturn(1);
        pool.maintain(Instant.now());
        when(jobs.getRunningBuildJobIds()).thenReturn(Set.of("job"));
        assertThat(pool.claim(job(language, project, image), "ci-job", TEST_REPOSITORY)).isNull();
        pool.drain();
        verify(containers).stopUnresponsiveContainer("first");
        verify(containers, never()).adoptGradleContainer(anyString(), anyString());
    }

    @Test
    void unknownOrDifferentCheckedOutWrapperUsesColdPath() {
        pool.maintain(Instant.now());
        when(containers.gradleWrapper(TEST_REPOSITORY)).thenReturn(null);
        assertThat(pool.claim(gradleJob(), "ci-job", null)).isNull();
        verify(containers, never()).gradleWrapper(any());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        verify(containers).gradleWrapper(TEST_REPOSITORY);
        verify(containers, never()).adoptGradleContainer(anyString(), anyString());
    }

    @Test
    void jobsWithoutExplicitEligibilityUseTheColdPath() {
        pool.maintain(Instant.now());
        BuildConfig previousFormat = new BuildConfig("script", IMAGE, null, null, null, null, ProgrammingLanguage.JAVA, ProjectType.GRADLE_GRADLE, false, false, null, 0, null,
                null, null, null);
        assertThat(pool.claim(previousFormat, "ci-job", TEST_REPOSITORY)).isNull();
        verify(containers, never()).adoptGradleContainer(anyString(), anyString());
    }

    @Test
    void incompatibleRunConfigAndUnavailableOrBusyAgentUseColdPath() {
        when(jobs.getRunningBuildJobIds()).thenReturn(Set.of("job"));
        pool.maintain(Instant.now());
        when(jobs.getRunningBuildJobIds()).thenReturn(Set.of());
        when(agent.isDockerAvailable()).thenReturn(false);
        pool.maintain(Instant.now());
        when(agent.isDockerAvailable()).thenReturn(true);
        when(queue.isPaused()).thenReturn(true);
        pool.maintain(Instant.now());
        verify(containers, never()).prepareGradleContainer(anyString(), any(), any());

        when(queue.isPaused()).thenReturn(false);
        pool.maintain(Instant.now());
        when(containers.matchesGradleContainerConfig(any())).thenReturn(false);
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        verify(containers, never()).adoptGradleContainer(anyString(), anyString());
    }

    @Test
    void retriesAfterPreparationFailureAndDiscardsAnUnusableClaim() {
        when(containers.prepareGradleContainer(anyString(), eq(GradleWarmup.initial(IMAGE)), any())).thenThrow(new IllegalStateException("Docker unavailable"))
                .thenReturn("recovered");
        pool.maintain(Instant.now());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        pool.maintain(Instant.now());
        verify(containers).prepareGradleContainer(anyString(), eq(GradleWarmup.initial(IMAGE)), any());
        pool.maintain(Instant.now().plusSeconds(61));
        doThrow(new IllegalStateException("image changed")).when(containers).adoptGradleContainer("recovered", "ci-job");
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        assertThat(pool.protectsFromCleanup("recovered", "ci-job", Instant.EPOCH)).isFalse();
        verify(containers).stopUnresponsiveContainer("recovered");
    }

    @Test
    void retiresIdleDaemonsAndLeavesOrphansEligibleForCleanup() {
        pool.maintain(Instant.now());
        assertThat(pool.protectsFromCleanup("first", "/ci-gradle-prewarm-current", Instant.now())).isTrue();
        assertThat(pool.protectsFromCleanup("orphan", "/ci-gradle-prewarm-before-restart", Instant.EPOCH)).isFalse();
        pool.maintain(Instant.now().plus(Duration.ofHours(2)));
        pool.drain();
        assertThat(pool.protectsFromCleanup("first", "/ci-gradle-prewarm-current", Instant.now())).isFalse();
        verify(containers).stopUnresponsiveContainer("first");
    }

    @Test
    void cancellationDuringRenameDiscardsTheContainerWithoutStartingAColdBuild() {
        pool.maintain(Instant.now());
        doAnswer(invocation -> {
            Thread.currentThread().interrupt();
            return null;
        }).when(containers).adoptGradleContainer("first", "ci-job");
        try {
            assertThatThrownBy(() -> pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isInstanceOf(CancellationException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        }
        finally {
            Thread.interrupted();
        }
        verify(containers).stopUnresponsiveContainer("first");
        assertThat(pool.protectsFromCleanup("first", "ci-job", Instant.EPOCH)).isFalse();
    }

    @Test
    void aJobCanProceedWhilePreparationIsBlockedAndPauseWaitsForItsCleanup() throws InterruptedException {
        when(agent.getThreadPoolSize()).thenReturn(1);
        var started = new CountDownLatch(1);
        var allowReturn = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var name = blockPreparation(started, interrupted, allowReturn);
        pool.start();
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(pool.protectsFromCleanup("late-spare", "/" + name.get(), Instant.EPOCH)).isTrue();
            when(jobs.getRunningBuildJobIds()).thenReturn(Set.of("job"));
            assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
            assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
            when(queue.isPaused()).thenReturn(true);
        }
        finally {
            allowReturn.countDown();
        }
        pool.drain();
        verify(containers).stopUnresponsiveContainer("late-spare");
        assertThat(pool.protectsFromCleanup("late-spare", "/" + name.get(), Instant.EPOCH)).isFalse();
    }

    @Test
    void pauseAndResumeCanPrewarmWhileDockerIsStillDisposingOfAnIdleContainer() throws InterruptedException {
        var stopping = new CountDownLatch(1);
        var allowStop = new CountDownLatch(1);
        doAnswer(invocation -> {
            stopping.countDown();
            allowStop.await();
            return null;
        }).when(containers).stopUnresponsiveContainer("first");
        pool.maintain(Instant.now());
        when(queue.isPaused()).thenReturn(true);
        var drained = CompletableFuture.runAsync(() -> pool.drain(Duration.ofMillis(100)));
        try {
            assertThat(stopping.await(5, TimeUnit.SECONDS)).isTrue();
            drained.orTimeout(5, TimeUnit.SECONDS).join();
            assertThat(pool.protectsFromCleanup("first", "/ci-gradle-prewarm-first", Instant.EPOCH)).isFalse();
            assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();

            when(queue.isPaused()).thenReturn(false);
            pool.start();
            await().atMost(Duration.ofSeconds(5)).until(() -> pool.protectsFromCleanup("second", "/ci-gradle-prewarm-second", Instant.EPOCH));
            assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isEqualTo("second");
        }
        finally {
            allowStop.countDown();
        }
    }

    @Test
    void shutdownDiscardsAContainerReturnedAfterInterruption() throws InterruptedException {
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var allowReturn = new CountDownLatch(1);
        blockPreparation(started, interrupted, allowReturn);
        pool.start();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Void> shutdown = CompletableFuture.runAsync(pool::shutdown);
        try {
            assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(shutdown).isNotDone();
            assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        }
        finally {
            allowReturn.countDown();
        }
        shutdown.orTimeout(5, TimeUnit.SECONDS).join();
        verify(containers).stopUnresponsiveContainer("late-spare");
        verify(containers, never()).adoptGradleContainer(anyString(), anyString());
    }

    private AtomicReference<String> blockPreparation(CountDownLatch started, CountDownLatch interrupted, CountDownLatch allowReturn) {
        var name = new AtomicReference<String>();
        when(containers.prepareGradleContainer(anyString(), eq(GradleWarmup.initial(IMAGE)), any())).thenAnswer(invocation -> {
            name.set(invocation.getArgument(0));
            started.countDown();
            try {
                allowReturn.await(5, TimeUnit.SECONDS);
            }
            catch (InterruptedException expected) {
                interrupted.countDown();
                allowReturn.await(5, TimeUnit.SECONDS);
            }
            return "late-spare";
        });
        return name;
    }

    static String markedScript(String profile) {
        try {
            return Files.readString(Path.of("src/buildagent/go/internal/gradle/testdata", profile + ".sh")).replace("#!/usr/bin/env bash\n",
                    BuildConfig.PREWARMED_GRADLE_SCRIPT_HEADER);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private BuildConfig gradleJob() {
        return job(ProgrammingLanguage.JAVA, ProjectType.GRADLE_GRADLE, IMAGE);
    }

    private BuildConfig job(ProgrammingLanguage language, ProjectType project, String image) {
        return new BuildConfig(markedScript("standard"), image, null, null, null, null, language, project, false, false, null, 0, null, null, null, null);
    }
}
