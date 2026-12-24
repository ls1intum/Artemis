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

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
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

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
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
        when(containers.prepareGradleContainer(startsWith("ci-gradle-prewarm-"), eq(IMAGE), any())).thenReturn("first", "second");
        when(containers.matchesGradleContainerConfig(any())).thenReturn(true);
        when(containers.matchesGradleWrapper(TEST_REPOSITORY)).thenReturn(true);
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, 10, IMAGE, "ci-");
    }

    @AfterEach
    void tearDown() {
        pool.shutdown();
    }

    @ParameterizedTest
    @CsvSource({ "0,grader:1", "3,registry:5000/grader", "1,''" })
    void disabledOrUnversionedPoolDoesNoWork(int size, String image) {
        pool.shutdown();
        pool = new GradleContainerPoolService(agent, containers, () -> jobs, () -> queue, size, image, "ci-");
        pool.start();
        pool.maintain(Instant.now());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        verifyNoInteractions(containers);
    }

    @Test
    void keepsSparesForTwoJobsThatAreStillPullingAndAdoptsEachOnlyOnce() {
        pool.maintain(Instant.now());
        pool.maintain(Instant.now());
        pool.maintain(Instant.now());
        verify(containers, times(2)).prepareGradleContainer(anyString(), eq(IMAGE), any());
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
        verify(containers, times(2)).matchesGradleContainerConfig(null);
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
        when(containers.matchesGradleWrapper(TEST_REPOSITORY)).thenReturn(false);
        assertThat(pool.claim(gradleJob(), "ci-job", null)).isNull();
        verify(containers, never()).matchesGradleWrapper(any());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        verify(containers).matchesGradleWrapper(TEST_REPOSITORY);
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
        verify(containers, never()).prepareGradleContainer(anyString(), anyString(), any());

        when(queue.isPaused()).thenReturn(false);
        pool.maintain(Instant.now());
        when(containers.matchesGradleContainerConfig(any())).thenReturn(false);
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        verify(containers, never()).adoptGradleContainer(anyString(), anyString());
    }

    @Test
    void retriesAfterPreparationFailureAndDiscardsAnUnusableClaim() {
        when(containers.prepareGradleContainer(anyString(), eq(IMAGE), any())).thenThrow(new IllegalStateException("Docker unavailable")).thenReturn("recovered");
        pool.maintain(Instant.now());
        assertThat(pool.claim(gradleJob(), "ci-job", TEST_REPOSITORY)).isNull();
        pool.maintain(Instant.now());
        verify(containers).prepareGradleContainer(anyString(), eq(IMAGE), any());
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
        when(containers.prepareGradleContainer(anyString(), eq(IMAGE), any())).thenAnswer(invocation -> {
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

    private BuildConfig gradleJob() {
        return job(ProgrammingLanguage.JAVA, ProjectType.GRADLE_GRADLE, IMAGE);
    }

    private BuildConfig job(ProgrammingLanguage language, ProjectType project, String image) {
        return new BuildConfig(BuildConfig.PREWARMED_GRADLE_SCRIPT_HEADER + "script", image, null, null, null, null, language, project, false, false, null, 0, null, null, null,
                null);
    }
}
