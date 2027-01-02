package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.FixedRateTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.buildagent.dto.DockerImageBuild;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.dto.BuildJobStatisticsDTO;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository.GradleBuildTime;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository.GradleImageDemand;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTest;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;

class SharedQueueManagementServiceIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final Duration ONE_YEAR = Duration.ofDays(365);

    @Autowired
    private ScheduledAnnotationBeanPostProcessor scheduledAnnotationBeanPostProcessor;

    /**
     * Builds that an earlier class has triggered can still wait or run, and each of them stores a build job when it ends. The tests of this class count all stored build jobs,
     * so the build agent pauses until the tests are done, and nothing of the earlier builds is left when a test starts.
     */
    @BeforeEach
    void pauseBuildAgent() {
        sharedQueueProcessingService.removeListenerAndCancelScheduledFuture();
        sharedQueueProcessingService.setPauseState(true);
        distributedDataAccessService.getDistributedBuildJobQueue().clear();

        // The agent queues the result of a build before it removes the build from the processing jobs. So no further result arrives once there are none left.
        String agentAddress = distributedDataAccessService.getLocalMemberAddress();
        await("end of the running build").pollDelay(Duration.ZERO).until(() -> distributedDataAccessService.getProcessingJobIdsForAgent(agentAddress).isEmpty());
        distributedDataAccessService.getDistributedBuildResultQueue().clear();
        var resultExecutor = (ThreadPoolExecutor) ReflectionTestUtils.getField(localCIResultProcessingService, "resultProcessingExecutor");
        await("results in progress").pollDelay(Duration.ZERO).until(() -> resultExecutor.getQueue().isEmpty() && resultExecutor.getActiveCount() == 0);
        distributedDataAccessService.getDistributedDeferredBuildResultQueue().clear();
        buildJobRepository.deleteAll();
    }

    @AfterEach
    void resumeBuildAgent() {
        startIdleBuildAgent();
    }

    /**
     * The scheduled push clears the shared "dockerImageCleanupInfo" map before it refills it from the database. A test that fills the same map itself (for example
     * {@code BuildAgentDockerServiceTest}) would lose its entries whenever the push fires in between, so the test context configures the task to never fire on its own.
     */
    @Test
    void testScheduledPushOfDockerImageCleanupInfoNeverFiresOnItsOwnInTests() {
        // The runnable of a scheduled task is wrapped, its string form names the scheduled method.
        FixedRateTask pushTask = scheduledAnnotationBeanPostProcessor.getScheduledTasks().stream().map(ScheduledTask::getTask)
                .filter(task -> task instanceof FixedRateTask && task.getRunnable().toString().endsWith("SharedQueueManagementService.pushDockerImageCleanupInfo"))
                .map(FixedRateTask.class::cast).findFirst().orElseThrow();

        assertThat(pushTask.getIntervalDuration()).isGreaterThanOrEqualTo(ONE_YEAR);
        assertThat(pushTask.getInitialDelayDuration()).isGreaterThanOrEqualTo(ONE_YEAR);
    }

    @Test
    void schedulesAcrossTheFleetWithinAgentSlotsAndExcludesPausedAgents() {
        var idle = new BuildAgentInformation(new BuildAgentDTO("a", "addr", "a"), 2, 0, List.of(), BuildAgentStatus.IDLE, "", null, 0);
        var busy = new BuildAgentInformation(new BuildAgentDTO("b", "addr", "b"), 1, 1, List.of(), BuildAgentStatus.ACTIVE, "", null, 0);
        var paused = new BuildAgentInformation(new BuildAgentDTO("c", "addr", "c"), 2, 0, List.of(), BuildAgentStatus.PAUSED, "", null, 0);
        var agents = Map.of("a", idle, "b", busy, "c", paused);
        var pools = Map.of("YQ", pool("a", 2), "Yg", pool("b", 1), "Yw", pool("c", 2));
        var spike = List.of(new GradleImageDemand("grader:1", 300), new GradleImageDemand("grader:2", 1));
        assertThat(SharedQueueManagementService.gradlePlan(spike, agents, List.of(), pools)).isEqualTo("grader:1,grader:2,,v1 0:YQ 1:Yg 0:YQ");
        assertThat(SharedQueueManagementService.gradlePlan(List.of(new GradleImageDemand("grader:1", 30)), agents, List.of(), pools)).isEqualTo("grader:1,,,v1 0:YQ");
        assertThat(SharedQueueManagementService.gradlePlan(List.of(new GradleImageDemand("grader:1", 31)), agents, List.of(), pools)).isEqualTo("grader:1,,,v1 0:YQ 0:Yg");
        assertThat(SharedQueueManagementService.gradlePlan(List.of(), agents, List.of(), pools)).isEqualTo(",,,v1");
    }

    @Test
    void sendsOneSpareToTheFastestMeasuredDockerAgentInAFleetOfTwenty() {
        var agents = new HashMap<String, BuildAgentInformation>();
        var pools = new HashMap<String, GradlePoolSnapshot>();
        var times = new ArrayList<GradleBuildTime>();
        for (int i = 0; i < 20; i++) {
            var name = "agent-" + i;
            pools.put(GradlePoolSnapshot.encodedName(name), pool(name, 1));
            agents.put(name, new BuildAgentInformation(new BuildAgentDTO(name, "member-" + i, name), 2, 0, List.of(), BuildAgentStatus.IDLE, "", null, 0));
            if (i > 0) {
                times.add(new GradleBuildTime("grader:1", "member-" + i, 30 - i));
            }
        }
        times.add(new GradleBuildTime("grader:2", "member-0", 1));
        assertThat(SharedQueueManagementService.gradlePlan(List.of(new GradleImageDemand("grader:1", 1)), agents, times, pools)).isEqualTo("grader:1,,,v1 0:YWdlbnQtMTk");
    }

    private static GradlePoolSnapshot pool(String name, int capacity) {
        return GradlePoolSnapshot.parse(GradlePoolSnapshot.announcement(name, capacity, List.of("grader:1", "grader:2"), List.of()), Instant.now());
    }

    @Test
    void honorsTheAdvertisedLimitAndKeepsAReadySpareOnTheSlowerAgent() {
        var a = new BuildAgentInformation(new BuildAgentDTO("a", "addr-a", "a"), 4, 0, List.of(), BuildAgentStatus.IDLE, "", null, 0);
        var b = new BuildAgentInformation(new BuildAgentDTO("b", "addr-b", "b"), 2, 0, List.of(), BuildAgentStatus.IDLE, "", null, 0);
        var agents = Map.of("a", a, "b", b);
        var pools = Map.of("YQ", pool("a", 1), "Yg", GradlePoolSnapshot.parse("pool Yg 1 grader:1 +grader:1", Instant.now()));
        var ranking = List.of(new GradleImageDemand("grader:1", 1), new GradleImageDemand("grader:2", 150));
        var times = List.of(new GradleBuildTime("grader:1", "addr-a", 1));
        assertThat(SharedQueueManagementService.gradlePlan(ranking, agents, times, pools)).isEqualTo("grader:1,grader:2,,v1 0:Yg 1:YQ");
        assertThat(SharedQueueManagementService.gradlePlan(ranking, agents, times, Map.of())).isEqualTo("grader:1,grader:2,,v1");
        assertThat(GradlePoolSnapshot.parse("pool Yg bad grader:1 +grader:1", Instant.now())).isNull();
    }

    @Test
    void keepsTheOnlyCompatibleAgentForTheSecondImage() {
        var agents = Map.of("a", availableAgent("a"), "b", availableAgent("b"));
        var pools = Map.of("YQ", pool("a", 1), "Yg", GradlePoolSnapshot.parse("pool Yg 1 grader:1 ", Instant.now()));
        var ranking = List.of(new GradleImageDemand("grader:1", 1), new GradleImageDemand("grader:2", 1));
        assertThat(SharedQueueManagementService.gradlePlan(ranking, agents, List.of(), pools)).isEqualTo("grader:1,grader:2,,v1 0:Yg 1:YQ");
    }

    @Test
    void countsEachMatchingReadyContainerOnlyOnce() {
        var agents = Map.of("a", availableAgent("a"), "b", availableAgent("b"));
        var pools = Map.of("YQ", GradlePoolSnapshot.parse("pool YQ 2 grader:1 +grader:1", Instant.now()), "Yg", pool("b", 1));
        var demand = List.of(new GradleImageDemand("grader:1", 31));
        assertThat(SharedQueueManagementService.gradlePlan(demand, agents, List.of(), pools)).isEqualTo("grader:1,,,v1 0:YQ 0:Yg");
    }

    private static BuildAgentInformation availableAgent(String name) {
        return new BuildAgentInformation(new BuildAgentDTO(name, "addr-" + name, name), 2, 0, List.of(), BuildAgentStatus.IDLE, "", null, 0);
    }

    @Test
    void comparesOnlyRecentSuccessfulExecutionsOfTheSameGradleImage() {
        var exercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(courseUtilService.addEmptyCourse());
        exercise.setProjectType(ProjectType.PLAIN_GRADLE);
        programmingExerciseRepository.save(exercise);
        var now = ZonedDateTime.now().withNano(0);
        for (int i = 0; i < 4; i++) {
            var job = statisticsBuild(exercise.getId(), BuildStatus.SUCCESSFUL, now.minusSeconds(12), now.minusSeconds(3).plusNanos(i * 500_000_000L));
            job.setBuildSubmissionDate(i == 2 ? now.minusHours(2) : now.minusMinutes(1));
            job.setBuildFailed(i == 3);
            job.setBuildAgentAddress("member");
            job.setDockerImage("grader:1");
            buildJobRepository.save(job);
        }
        assertThat(buildJobRepository.findGradleBuildTimes(now.minusHours(1), List.of("grader:1"))).containsExactly(new GradleBuildTime("grader:1", "member", 9_250_000_000.0));
    }

    @Test
    void publishesOnlyThreeApprovedGradleImagesFromThePastDay() {
        var gradle = programmingExerciseUtilService.addProgrammingExerciseToCourse(courseUtilService.addEmptyCourse());
        gradle.setProjectType(ProjectType.PLAIN_GRADLE);
        programmingExerciseRepository.save(gradle);
        var maven = programmingExerciseUtilService.addProgrammingExerciseToCourse(courseUtilService.addEmptyCourse());
        maven.setProjectType(ProjectType.PLAIN_MAVEN);
        programmingExerciseRepository.save(maven);
        var now = ZonedDateTime.now();
        saveBuild(gradle.getId(), "a:1", now.minusHours(8));
        saveBuild(gradle.getId(), "a:1", now.minusHours(7));
        saveBuild(gradle.getId(), "b:1", now.minusHours(1));
        saveBuild(gradle.getId(), "c:1", now.minusHours(2));
        saveBuild(gradle.getId(), "d:1", now.minusHours(3));
        saveBuild(gradle.getId(), "d:1", now.minusHours(25));
        saveBuild(maven.getId(), "d:1", now);
        saveBuild(gradle.getId(), "outside:1", now);

        var topic = distributedDataAccessService.getGradleImageRankingTopic();
        var message = new AtomicReference<String>();
        var listener = topic.addMessageListener(message::set);
        var original = ReflectionTestUtils.getField(sharedQueueManagementService, "prewarmImages");
        try {
            ReflectionTestUtils.setField(sharedQueueManagementService, "prewarmImages", List.of("d:1", "c:1", "b:1", "a:1"));
            sharedQueueManagementService.publishGradleImageRanking();
            await().untilAsserted(() -> assertThat(message.get()).isEqualTo("a:1,b:1,c:1,v1"));
        }
        finally {
            topic.removeMessageListener(listener);
            ReflectionTestUtils.setField(sharedQueueManagementService, "prewarmImages", original);
        }
    }

    private void saveBuild(long exerciseId, String image, ZonedDateTime submitted) {
        var job = new BuildJob();
        job.setExerciseId(exerciseId);
        job.setDockerImage(image);
        job.setBuildSubmissionDate(submitted);
        buildJobRepository.save(job);
    }

    @Test
    void testPushDockerImageCleanupInfo() {

        DistributedMap<String, ZonedDateTime> dockerImageCleanupInfo = distributedDataAccessService.getDistributedDockerImageCleanupInfo();
        dockerImageCleanupInfo.clear();

        ZonedDateTime now = ZonedDateTime.now();

        BuildJob b1 = new BuildJob();
        b1.setDockerImage("image1");
        b1.setBuildStartDate(now);
        buildJobRepository.save(b1);

        BuildJob b2 = new BuildJob();
        b2.setDockerImage("image2");
        b2.setBuildStartDate(now.plusMinutes(1));
        buildJobRepository.save(b2);

        BuildJob b3 = new BuildJob();
        b3.setDockerImage("image3");
        b3.setBuildStartDate(now.plusMinutes(2));
        buildJobRepository.save(b3);

        sharedQueueManagementService.pushDockerImageCleanupInfo();

        // Verify that the dockerImageCleanupInfo map contains three entries
        assertThat(dockerImageCleanupInfo.size()).isEqualTo(3);

        // Verify that the dockerImageCleanupInfo map contains the correct entries
        assertThat(dockerImageCleanupInfo.get("image1").getSecond()).isEqualTo(now.getSecond());
        assertThat(dockerImageCleanupInfo.get("image2").getSecond()).isEqualTo(now.plusMinutes(1).getSecond());
        assertThat(dockerImageCleanupInfo.get("image3").getSecond()).isEqualTo(now.plusMinutes(2).getSecond());
    }

    @Test
    void testLastBuildDatesWalkTheImageIndexAndSkipJobsWithoutImage() {
        assertThat(sharedQueueManagementService.findLastBuildDatesForDockerImages()).isEmpty();

        var started = ZonedDateTime.parse("2026-01-01T12:00:00+05:30");
        buildJobRepository.saveAll(List.of(imageBuild("image1", started), imageBuild("image1", started.plusMinutes(1)), imageBuild("image1", null), imageBuild("image2", null),
                imageBuild("", started), imageBuild(null, started.plusMinutes(2)), imageBuild(null, null)));

        queryInterceptor.startQueryCount();
        var imageBuilds = sharedQueueManagementService.findLastBuildDatesForDockerImages();

        assertThat(imageBuilds).extracting(DockerImageBuild::dockerImage, build -> build.lastBuildCompletionDate() == null ? null : build.lastBuildCompletionDate().toInstant())
                .containsExactlyInAnyOrder(tuple("image1", started.plusMinutes(1).toInstant()), tuple("image2", null), tuple("", started.toInstant()));
        // One probe for the first image, then the last start date and the next image for each of the three images.
        assertThat(queryInterceptor.getQueryCount()).isEqualTo(1 + 2 * 3);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.toLowerCase(Locale.ROOT).contains("group by"));
    }

    @Test
    void testLastBuildDatesAtAndAboveIndexedImageLimit() {
        var started = ZonedDateTime.parse("2026-01-01T12:00:00Z");
        buildJobRepository.saveAll(IntStream.range(0, 1024).mapToObj(index -> imageBuild("image" + index, started)).toList());
        buildJobRepository.save(imageBuild(null, started));

        assertThat(sharedQueueManagementService.findLastBuildDatesForDockerImages()).hasSize(1024).extracting(DockerImageBuild::dockerImage).doesNotContainNull()
                .contains("image1023");

        // A named image beyond the limit selects the grouped query, which also reports the group without an image.
        buildJobRepository.saveAll(List.of(imageBuild("overflow", started), imageBuild("image0", started.plusMinutes(1))));

        assertThat(sharedQueueManagementService.findLastBuildDatesForDockerImages()).hasSize(1026)
                .extracting(DockerImageBuild::dockerImage, build -> build.lastBuildCompletionDate().toInstant())
                .contains(tuple(null, started.toInstant()), tuple("image0", started.plusMinutes(1).toInstant()), tuple("overflow", started.toInstant()));
    }

    private static BuildJob imageBuild(String image, ZonedDateTime started) {
        var buildJob = new BuildJob();
        buildJob.setDockerImage(image);
        buildJob.setBuildStartDate(started);
        return buildJob;
    }

    @Test
    void testBuildStatisticsCountSuccessfulJobsWithoutStartDates() {
        long exerciseId = 42L;
        var started = ZonedDateTime.parse("2026-01-01T12:00:00Z");
        buildJobRepository.saveAll(List.of(statisticsBuild(exerciseId, BuildStatus.SUCCESSFUL, started, started.plusSeconds(11)),
                statisticsBuild(exerciseId, BuildStatus.SUCCESSFUL, started, started.plusSeconds(30)),
                statisticsBuild(exerciseId, BuildStatus.SUCCESSFUL, null, started.plusSeconds(34)),
                statisticsBuild(exerciseId, BuildStatus.FAILED, started, started.plusSeconds(42)),
                statisticsBuild(exerciseId + 1, BuildStatus.SUCCESSFUL, started, started.plusSeconds(50))));

        queryInterceptor.startQueryCount();
        var statistics = buildJobRepository.findBuildJobStatisticsByExerciseId(exerciseId);

        assertThat(statistics).isEqualTo(new BuildJobStatisticsDTO(21, 3, exerciseId));
        assertThat(queryInterceptor.getStatements()).singleElement().satisfies(sql -> assertThat(sql.toLowerCase(Locale.ROOT)).contains("count(*)"));
    }

    private static BuildJob statisticsBuild(long exerciseId, BuildStatus status, ZonedDateTime started, ZonedDateTime completed) {
        var buildJob = new BuildJob();
        buildJob.setExerciseId(exerciseId);
        buildJob.setBuildStatus(status);
        buildJob.setBuildStartDate(started);
        buildJob.setBuildCompletionDate(completed);
        return buildJob;
    }

    /**
     * Stores a build agent under {@code shortName} whose reported member address is {@code memberAddress}.
     *
     * @param shortName     the build agent short name, which is the key of the build agent information map
     * @param memberAddress the address the agent reports for itself, as returned by the distributed data provider
     */
    private void storeBuildAgent(String shortName, String memberAddress) {
        distributedDataAccessService.getDistributedBuildAgentInformation().put(shortName,
                new BuildAgentInformation(new BuildAgentDTO(shortName, memberAddress, shortName), 1, 0, List.of(), null, null, null, 0));
    }

    /**
     * A client name matching another agent's short name must not remove that agent.
     */
    @Test
    void testHandleClientDisconnectionIgnoresShortNameCollision() {
        DistributedMap<String, BuildAgentInformation> buildAgents = distributedDataAccessService.getDistributedBuildAgentInformation();
        buildAgents.clear();
        storeBuildAgent("artemis-build-agent-1", "artemis-node-2");

        sharedQueueManagementService.handleClientDisconnection("artemis-build-agent-1");

        assertThat(buildAgents.get("artemis-build-agent-1")).isNotNull();
    }

    /**
     * The Redis provider identifies clients by {@code spring.data.redis.client-name}, which is unrelated to the build
     * agent short name used as the map key and only matches the stored member address. Removing by the reported
     * identifier alone therefore silently misses, leaving crashed agents in the map forever.
     */
    @Test
    void testHandleClientDisconnectionRemovesAgentMatchedByMemberAddress() {
        DistributedMap<String, BuildAgentInformation> buildAgents = distributedDataAccessService.getDistributedBuildAgentInformation();
        buildAgents.clear();
        storeBuildAgent("artemis-build-agent-1", "artemis-1001");

        sharedQueueManagementService.handleClientDisconnection("artemis-1001");

        assertThat(buildAgents.get("artemis-build-agent-1")).isNull();
    }

    @Test
    void testHandleClientDisconnectionKeepsOtherAgents() {
        DistributedMap<String, BuildAgentInformation> buildAgents = distributedDataAccessService.getDistributedBuildAgentInformation();
        buildAgents.clear();
        storeBuildAgent("artemis-build-agent-1", "artemis-1001");
        storeBuildAgent("artemis-build-agent-2", "artemis-1002");

        sharedQueueManagementService.handleClientDisconnection("artemis-1001");

        assertThat(buildAgents.get("artemis-build-agent-1")).isNull();
        assertThat(buildAgents.get("artemis-build-agent-2")).isNotNull();
    }
}
