package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentAddressInfo;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobsStatisticsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildLogDTO;
import de.tum.cit.aet.artemis.buildagent.dto.FinishedBuildJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.PageableSearchDTO;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.api.queue.DistributedQueue;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.dto.CourseBuildJobDTO;
import de.tum.cit.aet.artemis.localci.dto.CourseFinishedBuildJobDTO;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTestBase;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;

// TestInstance.Lifecycle.PER_CLASS allows all test methods in this class to share the same instance of the test class.
// This reduces the overhead of repeatedly creating and tearing down a new Spring application context for each test method.
// This is especially useful when the test setup is expensive or when we want to share resources, such as database connections or mock objects, across multiple tests.
// In this case, we want to share the same GitService and UsernamePasswordCredentialsProvider.
@TestInstance(TestInstance.Lifecycle.PER_CLASS)

// ExecutionMode.SAME_THREAD ensures that all tests within this class are executed sequentially in the same thread, rather than in parallel or in a different thread.
// This is important in the context of LocalCI because it avoids potential race conditions or inconsistencies that could arise if multiple test methods are executed
// concurrently. For example, it prevents overloading the LocalCI's result processing system with too many build job results at the same time, which could lead to flaky tests
// or timeouts. By keeping everything in the same thread, we maintain more predictable and stable test behavior, while not increasing the test execution time significantly.
@Execution(ExecutionMode.SAME_THREAD)
class LocalCIResourceIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTestBase {

    private static final Logger log = LoggerFactory.getLogger(LocalCIResourceIntegrationTest.class);

    private static final String TEST_PREFIX = "localciresourceint";

    private ThreadPoolExecutor testExecutor;

    protected BuildJobQueueItem job1;

    protected BuildJobQueueItem job2;

    protected BuildAgentInformation agent1;

    protected BuildJob finishedJob1;

    protected BuildJob finishedJob2;

    protected BuildJob finishedJob3;

    protected BuildJob finishedJobForLogs;

    protected DistributedQueue<BuildJobQueueItem> queuedJobs;

    protected DistributedMap<String, BuildJobQueueItem> processingJobs;

    protected DistributedMap<String, BuildAgentInformation> buildAgentInformation;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @Value("${artemis.continuous-integration.build-agent.short-name}")
    private String buildAgentShortName;

    @Value("${artemis.continuous-integration.build-agent.display-name:}")
    private String buildAgentDisplayName;

    private BuildAgentDTO buildAgent;

    @BeforeEach
    void createJobs() {
        userUtilService.addAdmin(TEST_PREFIX);
        // Create a test executor with a single thread
        testExecutor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
        // Let the build agent configuration hand out our test executor
        buildAgentConfigurationOverrides.useBuildExecutor(testExecutor);

        buildJobRepository.deleteAll();
        // temporarily remove listener to avoid triggering build job processing
        sharedQueueProcessingService.removeListenerAndCancelScheduledFuture();
        // Reset pause state to ensure clean state for each test (prevents issues if a previous test left isPaused=true)
        sharedQueueProcessingService.setPauseState(false);

        JobTimingInfo jobTimingInfo1 = new JobTimingInfo(ZonedDateTime.now().plusMinutes(1), ZonedDateTime.now().plusMinutes(2), ZonedDateTime.now().plusMinutes(3), null, 20);
        JobTimingInfo jobTimingInfo2 = new JobTimingInfo(ZonedDateTime.now(), ZonedDateTime.now().plusMinutes(1), ZonedDateTime.now().plusMinutes(2), null, 20);
        JobTimingInfo jobTimingInfo3 = new JobTimingInfo(ZonedDateTime.now().minusMinutes(10), ZonedDateTime.now().minusMinutes(9), ZonedDateTime.now().plusSeconds(150), null, 20);

        BuildConfig buildConfig = new BuildConfig("echo 'test'", "test", "test", "test", "test", "test", null, null, false, false, null, 0, null, null, null, null);
        RepositoryInfo repositoryInfo = new RepositoryInfo("test", null, RepositoryType.USER, "test", "test", "test", null, null);

        String memberAddress = distributedDataAccessService.getLocalMemberAddress();
        buildAgent = new BuildAgentDTO(buildAgentShortName, memberAddress, buildAgentDisplayName);

        job1 = new BuildJobQueueItem("1", "job1", buildAgent, 1, course.getId(), 1, 1, 1, BuildStatus.SUCCESSFUL, repositoryInfo, jobTimingInfo1, buildConfig, null, null, null);
        job2 = new BuildJobQueueItem("2", "job2", buildAgent, 2, course.getId(), 1, 1, 2, BuildStatus.SUCCESSFUL, repositoryInfo, jobTimingInfo2, buildConfig, null, null, null);
        agent1 = new BuildAgentInformation(buildAgent, 2, 1, new ArrayList<>(List.of(job1)), BuildAgentStatus.IDLE, null, null,
                buildAgentConfiguration.getPauseAfterConsecutiveFailedJobs());
        BuildJobQueueItem finishedJobQueueItem1 = new BuildJobQueueItem("3", "job3", buildAgent, 3, course.getId(), 1, 1, 1, BuildStatus.SUCCESSFUL, repositoryInfo, jobTimingInfo1,
                buildConfig, null, null, null);
        BuildJobQueueItem finishedJobQueueItem2 = new BuildJobQueueItem("4", "job4", buildAgent, 4, course.getId() + 1, 1, 1, 1, BuildStatus.FAILED, repositoryInfo, jobTimingInfo2,
                buildConfig, null, null, null);
        BuildJobQueueItem finishedJobQueueItem3 = new BuildJobQueueItem("5", "job5", buildAgent, 5, course.getId() + 2, 1, 1, 1, BuildStatus.FAILED, repositoryInfo, jobTimingInfo3,
                buildConfig, null, null, null);
        BuildJobQueueItem finishedJobQueueItemForLogs = new BuildJobQueueItem("6", "job5", buildAgent, 5, course.getId(), programmingExercise.getId(), 1, 1, BuildStatus.FAILED,
                repositoryInfo, jobTimingInfo3, buildConfig, null, null, null);

        var submission1 = ParticipationFactory.generateProgrammingSubmission(true);
        var result1 = this.programmingExerciseUtilService.addProgrammingSubmissionWithResult(programmingExercise, submission1, TEST_PREFIX + "student1");
        result1.successful(true).rated(true).score(100D).assessmentType(AssessmentType.AUTOMATIC).completionDate(ZonedDateTime.now());

        var submission2 = ParticipationFactory.generateProgrammingSubmission(true);
        var result2 = this.programmingExerciseUtilService.addProgrammingSubmissionWithResult(programmingExercise, submission2, TEST_PREFIX + "student1");
        result2.successful(false).rated(true).score(0D).assessmentType(AssessmentType.AUTOMATIC).completionDate(ZonedDateTime.now());

        var submission3 = ParticipationFactory.generateProgrammingSubmission(true);
        var result3 = this.programmingExerciseUtilService.addProgrammingSubmissionWithResult(programmingExercise, submission3, TEST_PREFIX + "student1");
        result3.successful(false).rated(true).score(0D).assessmentType(AssessmentType.AUTOMATIC).completionDate(ZonedDateTime.now());

        var submissionForLogs = ParticipationFactory.generateProgrammingSubmission(true);
        var resultForLogs = this.programmingExerciseUtilService.addProgrammingSubmissionWithResult(programmingExercise, submissionForLogs, TEST_PREFIX + "student1");
        resultForLogs.successful(false).rated(true).score(0D).assessmentType(AssessmentType.AUTOMATIC).completionDate(ZonedDateTime.now());

        resultRepository.save(result1);
        resultRepository.save(result2);
        resultRepository.save(result3);
        resultRepository.save(resultForLogs);

        finishedJob1 = new BuildJob(finishedJobQueueItem1, BuildStatus.SUCCESSFUL, result1);
        finishedJob2 = new BuildJob(finishedJobQueueItem2, BuildStatus.FAILED, result2);
        finishedJob3 = new BuildJob(finishedJobQueueItem3, BuildStatus.FAILED, result3);
        finishedJobForLogs = new BuildJob(finishedJobQueueItemForLogs, BuildStatus.FAILED, resultForLogs);

        queuedJobs = distributedDataAccessService.getDistributedBuildJobQueue();
        processingJobs = distributedDataAccessService.getDistributedProcessingJobs();
        buildAgentInformation = distributedDataAccessService.getDistributedBuildAgentInformation();

        processingJobs.put(job1.id(), job1);
        processingJobs.put(job2.id(), job2);

        buildAgentInformation.put(buildAgentShortName, agent1);
    }

    @AfterEach
    void clearDataStructures() {
        // Shutdown the test executor
        if (testExecutor != null) {
            testExecutor.shutdown();
            try {
                testExecutor.awaitTermination(5, TimeUnit.SECONDS);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // Reset pause state to ensure clean state for next test (in case this test failed during pause/resume)
        sharedQueueProcessingService.setPauseState(false);
        sharedQueueProcessingService.init();
        queuedJobs.clear();
        processingJobs.clear();
        buildAgentInformation.clear();
        buildJobRepository.deleteAll();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetQueuedBuildJobs_returnsJobs() throws Exception {
        var retrievedJobs = request.get("/api/admin/queued-jobs", HttpStatus.OK, List.class);
        // Adding a lot of jobs as they get processed very quickly due to mocking
        queuedJobs.addAll(List.of(job1, job2));
        var retrievedJobs1 = request.get("/api/admin/queued-jobs", HttpStatus.OK, List.class);
        assertThat(retrievedJobs1).hasSize(retrievedJobs.size() + 2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetQueuedBuildJobs_instructorAccessForbidden() throws Exception {
        request.get("/api/admin/queued-jobs", HttpStatus.FORBIDDEN, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetQueuedResults_returnsEmptyQueue() throws Exception {
        assertThat(request.get("/api/admin/queued-results", HttpStatus.OK, List.class)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetRunningBuildJobs_returnsJobs() throws Exception {
        var retrievedJobs = request.get("/api/admin/running-jobs", HttpStatus.OK, List.class);
        assertThat(retrievedJobs).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetQueuedBuildJobsForCourse_returnsJobs() throws Exception {
        var retrievedJobs = request.get("/api/localci/courses/" + course.getId() + "/queued-jobs", HttpStatus.OK, List.class);
        assertThat(retrievedJobs).isEmpty();
        // Adding a lot of jobs as they get processed very quickly due to mocking
        queuedJobs.addAll(List.of(job1, job2));
        var retrievedJobs1 = request.get("/api/localci/courses/" + course.getId() + "/queued-jobs", HttpStatus.OK, List.class);
        assertThat(retrievedJobs1).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void testGetQueuedBuildJobsForCourse_wrongInstructorAccessForbidden() throws Exception {
        request.get("/api/localci/courses/" + course.getId() + "/queued-jobs", HttpStatus.FORBIDDEN, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetRunningBuildJobsForCourse_returnsJobs() throws Exception {
        var retrievedJobs = request.get("/api/localci/courses/" + course.getId() + "/running-jobs", HttpStatus.OK, List.class);
        assertThat(retrievedJobs).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void testGetRunningBuildJobsForCourse_wrongInstructorAccessForbidden() throws Exception {
        request.get("/api/localci/courses/" + course.getId() + "/running-jobs", HttpStatus.FORBIDDEN, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildAgents_returnsAgents() throws Exception {
        var retrievedAgents = request.get("/api/admin/build-agents", HttpStatus.OK, List.class);
        assertThat(retrievedAgents).hasSize(1);
    }

    /**
     * The admin view includes the addresses measured on the git path.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildAgentAddresses_showsAReportedOnlyAgent() throws Exception {
        String agentName = agent1.buildAgent().name();
        distributedDataAccessService.getDistributedBuildAgentReportedAddresses().put(agentName,
                new BuildAgentAddressInfo(agentName, Set.of("192.168.1.7"), ZonedDateTime.now(), true));
        try {
            var addresses = request.getList("/api/admin/build-agent-addresses", HttpStatus.OK, BuildAgentAddressInfo.class);

            assertThat(addresses).singleElement().satisfies(info -> assertThat(info.addresses()).containsExactly("192.168.1.7"));
        }
        finally {
            distributedDataAccessService.getDistributedBuildAgentReportedAddresses().remove(agentName);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildAgentDetails_returnsAgent() throws Exception {
        var retrievedAgent = request.get("/api/admin/build-agent?agentName=" + agent1.buildAgent().name(), HttpStatus.OK, BuildAgentInformation.class);
        assertThat(retrievedAgent.buildAgent().name()).isEqualTo(agent1.buildAgent().name());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildAgentDetails_byMemberAddress_returnsAgent() throws Exception {
        // Test that we can also look up an agent by its memberAddress (used when navigating from finished jobs)
        var retrievedAgent = request.get("/api/admin/build-agent?agentName=" + URLEncoder.encode(agent1.buildAgent().memberAddress(), StandardCharsets.UTF_8), HttpStatus.OK,
                BuildAgentInformation.class);
        assertThat(retrievedAgent.buildAgent().name()).isEqualTo(agent1.buildAgent().name());
        assertThat(retrievedAgent.buildAgent().memberAddress()).isEqualTo(agent1.buildAgent().memberAddress());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testCancelProcessingBuildJob() throws Exception {
        BuildJobQueueItem buildJob = processingJobs.get(job1.id());
        request.delete("/api/admin/build-jobs/" + buildJob.id() + "/cancel", HttpStatus.NO_CONTENT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testCancelQueuedBuildJob() throws Exception {
        queuedJobs.add(job1);
        request.delete("/api/admin/build-jobs/" + job1.id() + "/cancel", HttpStatus.NO_CONTENT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testCancelAllQueuedBuildJobs() throws Exception {
        request.delete("/api/admin/cancel-all-queued-jobs", HttpStatus.NO_CONTENT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testCancelAllRunningBuildJobs() throws Exception {
        request.delete("/api/admin/cancel-all-running-jobs", HttpStatus.NO_CONTENT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCancelBuildJobForCourse() throws Exception {
        BuildJobQueueItem buildJob = processingJobs.get(job1.id());
        request.delete("/api/localci/courses/" + course.getId() + "/build-jobs/" + buildJob.id() + "/cancel", HttpStatus.NO_CONTENT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCancelAllQueuedBuildJobsForCourse() throws Exception {
        queuedJobs.add(job1);
        queuedJobs.add(job2);
        request.delete("/api/localci/courses/" + course.getId() + "/cancel-all-queued-jobs", HttpStatus.NO_CONTENT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCancelAllRunningBuildJobsForCourse() throws Exception {
        request.delete("/api/localci/courses/" + course.getId() + "/cancel-all-running-jobs", HttpStatus.NO_CONTENT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "tutor1", "instructor2" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCancelBuildJobsForCourse_withoutInstructorRoleInTheCourse_isForbiddenAndCancelsNothing(String login) throws Exception {
        // tutor1 is a tutor of the course, instructor2 an instructor of no course of this test: neither may stop the builds of the course
        userUtilService.changeUser(TEST_PREFIX + login);
        queuedJobs.add(job1);
        queuedJobs.add(job2);
        String coursePath = "/api/localci/courses/" + course.getId();

        request.delete(coursePath + "/build-jobs/" + job1.id() + "/cancel", HttpStatus.FORBIDDEN);
        request.delete(coursePath + "/cancel-all-queued-jobs", HttpStatus.FORBIDDEN);
        request.delete(coursePath + "/cancel-all-running-jobs", HttpStatus.FORBIDDEN);

        assertThat(queuedJobs.size()).isEqualTo(2);
        assertThat(processingJobs.get(job1.id())).isNotNull();
        assertThat(processingJobs.get(job2.id())).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testCancelAllRunningBuildJobsForAgent() throws Exception {
        request.delete("/api/admin/cancel-all-running-jobs-for-agent?agentName=" + agent1.buildAgent().name(), HttpStatus.NO_CONTENT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetFinishedBuildJobs_returnsSortedJobs() throws Exception {
        buildJobRepository.save(finishedJob1);
        buildJobRepository.save(finishedJob2);
        buildJobRepository.save(finishedJob3);
        PageableSearchDTO<String> pageableSearchDTO = pageableSearchUtilService.configureFinishedJobsSearchDTO();
        pageableSearchDTO.setSortingOrder(SortingOrder.ASCENDING);
        var result = request.getList("/api/admin/finished-jobs", HttpStatus.OK, FinishedBuildJobDTO.class, pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable"));

        assertThat(result).isNotEmpty();

        // Ensure the saved jobs appear in the result list and are in the correct order, even if other jobs are in between
        List<String> resultIds = result.stream().map(FinishedBuildJobDTO::id).toList();
        List<String> expectedOrderedIds = List.of(finishedJob2.getBuildJobId(), finishedJob3.getBuildJobId(), finishedJob1.getBuildJobId());

        assertThat(resultIds).containsAll(expectedOrderedIds);
        assertThat(IntStream.range(0, expectedOrderedIds.size() - 1).allMatch(i -> resultIds.indexOf(expectedOrderedIds.get(i)) < resultIds.indexOf(expectedOrderedIds.get(i + 1))))
                .isTrue();

        // Ensure the jobs are sorted by buildCompletionDate in ascending order
        List<ZonedDateTime> completionDates = result.stream().map(FinishedBuildJobDTO::buildCompletionDate).toList();
        assertThat(completionDates).isSorted();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetFinishedBuildJobs_returnsFilteredJobs() throws Exception {

        // Create a failed job to filter for
        JobTimingInfo jobTimingInfo = new JobTimingInfo(ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(1).plusMinutes(2),
                ZonedDateTime.now().plusDays(1).plusMinutes(10), null, 0);
        BuildConfig buildConfig = new BuildConfig("echo 'test'", "test", "test", "test", "test", "test", null, null, false, false, null, 0, null, null, null, null);
        RepositoryInfo repositoryInfo = new RepositoryInfo("test", null, RepositoryType.USER, "test", "test", "test", null, null);
        var failedJob1 = new BuildJobQueueItem("5", "job5", buildAgent, 1, course.getId(), 1, 1, 1, BuildStatus.FAILED, repositoryInfo, jobTimingInfo, buildConfig, null, null,
                null);

        var submission = ParticipationFactory.generateProgrammingSubmission(true);
        var jobResult = this.programmingExerciseUtilService.addProgrammingSubmissionWithResult(programmingExercise, submission, TEST_PREFIX + "student1");
        jobResult.successful(false).rated(true).score(0D).assessmentType(AssessmentType.AUTOMATIC).completionDate(ZonedDateTime.now());
        var failedFinishedJob = new BuildJob(failedJob1, BuildStatus.FAILED, jobResult);

        // Save the jobs
        buildJobRepository.save(finishedJob1);
        buildJobRepository.save(finishedJob2);
        resultRepository.save(jobResult);
        buildJobRepository.save(failedFinishedJob);

        // Filter for the failed job
        PageableSearchDTO<String> pageableSearchDTO = pageableSearchUtilService.configureFinishedJobsSearchDTO();
        LinkedMultiValueMap<String, String> searchParams = pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable");
        searchParams.add("buildStatus", "FAILED");
        searchParams.add("startDate", jobTimingInfo.submissionDate().minusSeconds(10).toString());
        searchParams.add("endDate", jobTimingInfo.submissionDate().plusSeconds(10).toString());
        searchParams.add("searchTerm", "short");
        searchParams.add("buildDurationLower", "120");
        searchParams.add("buildDurationUpper", "600");

        // Check that only the failed job is returned
        var result = request.getList("/api/admin/finished-jobs", HttpStatus.OK, FinishedBuildJobDTO.class, searchParams);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().id()).isEqualTo(failedFinishedJob.getBuildJobId());
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = AssessmentType.class, names = "SEMI_AUTOMATIC")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void finishedExamJobIncludesTheCourseOfItsExerciseGroup(AssessmentType storedType) throws Exception {
        var examExercise = programmingExerciseUtilService.addProgrammingExerciseToExam(examUtilService.addExamWithExerciseGroup(course, true), 0);
        examExercise.setAssessmentType(storedType);
        programmingExerciseRepository.save(examExercise);
        finishedJob1.setExerciseId(examExercise.getId());
        finishedJob1.setResult(
                programmingExerciseUtilService.addProgrammingSubmissionWithResult(examExercise, ParticipationFactory.generateProgrammingSubmission(true), student2Login));
        buildJobRepository.save(finishedJob1);

        var params = pageableSearchUtilService.searchMapping(pageableSearchUtilService.configureFinishedJobsSearchDTO(), "pageable");
        var jobs = assertThatDb(() -> request.getList("/api/localci/courses/" + course.getId() + "/finished-jobs", HttpStatus.OK, CourseFinishedBuildJobDTO.class, params))
                .hasBeenCalledAtMostTimesExcludingLtiOriginRefresh(3);
        assertThat(jobs).singleElement().satisfies(job -> {
            var exercise = job.submissionResult().participation().exercise();
            assertThat(exercise.id()).isEqualTo(examExercise.getId());
            assertThat(exercise.assessmentType()).isEqualTo(storedType == null ? AssessmentType.AUTOMATIC : storedType);
            assertThat(exercise.course().id()).isEqualTo(course.getId());
            assertThat(exercise.course().accuracyOfScores()).isEqualTo(course.getAccuracyOfScores());
        });
        assertJobDetailsMatch(jobs);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void finishedCourseJobsIncludeTemplateAndSolutionResultsAndJobsWithoutResults() throws Exception {
        var template = programmingExercise.getTemplateParticipation();
        var solution = programmingExercise.getSolutionParticipation();
        finishedJob1.setResult(participationUtilService.addResultToSubmission(template, programmingExerciseUtilService.createProgrammingSubmission(template, false)));
        finishedJob3.setCourseId(course.getId());
        finishedJob3.setResult(participationUtilService.addResultToSubmission(solution, programmingExerciseUtilService.createProgrammingSubmission(solution, false)));
        finishedJobForLogs.setResult(null);
        buildJobRepository.saveAll(List.of(finishedJob1, finishedJob3, finishedJobForLogs));

        var params = pageableSearchUtilService.searchMapping(pageableSearchUtilService.configureFinishedJobsSearchDTO(), "pageable");
        var jobs = assertThatDb(() -> request.getList("/api/localci/courses/" + course.getId() + "/finished-jobs", HttpStatus.OK, CourseFinishedBuildJobDTO.class, params))
                .hasBeenCalledAtMostTimesExcludingLtiOriginRefresh(3);
        assertThat(jobs).hasSize(3).filteredOn(job -> job.submissionResult() == null).extracting(CourseFinishedBuildJobDTO::id).containsExactly(finishedJobForLogs.getBuildJobId());
        var results = jobs.stream().map(CourseFinishedBuildJobDTO::submissionResult).filter(java.util.Objects::nonNull).toList();
        assertThat(results).extracting(result -> result.participation().type()).containsExactlyInAnyOrder("template", "solution");
        assertJobDetailsMatch(jobs);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFinishedBuildJobsForCourse_returnsJobs() throws Exception {
        finishedJob3.setCourseId(course.getId());
        finishedJob3.setResult(
                programmingExerciseUtilService.addProgrammingSubmissionWithResult(programmingExercise, ParticipationFactory.generateProgrammingSubmission(true), student2Login));
        finishedJobForLogs.setResult(programmingExerciseUtilService.addProgrammingSubmissionWithResult(programmingExercise,
                ParticipationFactory.generateProgrammingSubmission(true), TEST_PREFIX + "instructor1"));
        buildJobRepository.saveAll(List.of(finishedJob1, finishedJob2, finishedJob3, finishedJobForLogs));
        PageableSearchDTO<String> pageableSearchDTO = pageableSearchUtilService.configureFinishedJobsSearchDTO();
        var result = assertThatDb(() -> request.getList("/api/localci/courses/" + course.getId() + "/finished-jobs", HttpStatus.OK, CourseFinishedBuildJobDTO.class,
                pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable"))).hasBeenCalledAtMostTimesExcludingLtiOriginRefresh(3);
        assertThat(result).extracting(CourseFinishedBuildJobDTO::id).containsExactlyInAnyOrder(finishedJob1.getBuildJobId(), finishedJob3.getBuildJobId(),
                finishedJobForLogs.getBuildJobId());
        assertThat(result.getFirst().id()).isEqualTo(finishedJob1.getBuildJobId());
        assertThat(result).extracting(job -> job.submissionResult().id()).containsExactlyInAnyOrder(finishedJob1.getResult().getId(), finishedJob3.getResult().getId(),
                finishedJobForLogs.getResult().getId());
        assertJobDetailsMatch(result);
    }

    private void assertJobDetailsMatch(List<CourseFinishedBuildJobDTO> jobs) throws Exception {
        // Compare every nested field of the projection with the entity-based single-job endpoint, outside the page's query budget.
        for (var job : jobs) {
            var detail = request.get("/api/localci/courses/" + course.getId() + "/build-jobs/" + job.id(), HttpStatus.OK, CourseFinishedBuildJobDTO.class);
            assertThat(job).isEqualTo(detail);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFinishedBuildJobsForCourse_withoutPagingParametersOrAddressSortIsBadRequest() throws Exception {
        request.getList("/api/localci/courses/" + course.getId() + "/finished-jobs", HttpStatus.BAD_REQUEST, CourseFinishedBuildJobDTO.class);

        PageableSearchDTO<String> pageableSearchDTO = pageableSearchUtilService.configureFinishedJobsSearchDTO();
        pageableSearchDTO.setSortedColumn("buildAgentAddress");
        request.getList("/api/localci/courses/" + course.getId() + "/finished-jobs", HttpStatus.BAD_REQUEST, CourseFinishedBuildJobDTO.class,
                pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetFinishedBuildJobs_adminCanSortByTheBuildAgentAddressButNeedsPagingParameters() throws Exception {
        request.getList("/api/admin/finished-jobs", HttpStatus.BAD_REQUEST, FinishedBuildJobDTO.class);

        PageableSearchDTO<String> pageableSearchDTO = pageableSearchUtilService.configureFinishedJobsSearchDTO();
        pageableSearchDTO.setSortedColumn("buildAgentAddress");
        request.getList("/api/admin/finished-jobs", HttpStatus.OK, FinishedBuildJobDTO.class, pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFinishedBuildJobViewsOfACourseOmitTheAddressOfTheBuildAgent() throws Exception {
        finishedJob1.setBuildAgentAddress("[10.20.30.40]:5701");
        buildAgentInformation.clear();
        buildJobRepository.save(finishedJob1);
        PageableSearchDTO<String> pageableSearchDTO = pageableSearchUtilService.configureFinishedJobsSearchDTO();

        var list = request.getList("/api/localci/courses/" + course.getId() + "/finished-jobs", HttpStatus.OK, Map.class,
                pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable"));
        var single = request.get("/api/localci/courses/" + course.getId() + "/build-jobs/" + finishedJob1.getBuildJobId(), HttpStatus.OK, Map.class);

        assertThat(list).hasSize(1).allSatisfy(view -> assertThat(view).doesNotContainKey("buildAgentAddress"));
        assertThat(single).doesNotContainKey("buildAgentAddress");
        String expectedName = buildAgentDisplayName == null || buildAgentDisplayName.isBlank() ? buildAgentShortName : buildAgentDisplayName;
        assertThat(single).containsEntry("buildAgentDisplayName", expectedName);
        assertThat(list.getFirst()).containsEntry("buildAgentDisplayName", expectedName);
        assertThat(list.toString() + single).doesNotContain("10.20.30.40");
    }

    private static Stream<Arguments> longAgentNames() {
        return Stream.of(Arguments.of("a".repeat(256), "a".repeat(255)), Arguments.of("a".repeat(254) + "😀 suffix", "a".repeat(254) + "😀"));
    }

    @ParameterizedTest
    @MethodSource("longAgentNames")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFinishedJobPersistsALongConfiguredAgentNameWithoutRejectingTheBuild(String configuredName, String expectedName) throws Exception {
        var queueItem = new BuildJobQueueItem(job1, new BuildAgentDTO("agent-short-name", "[10.20.30.40]:5701", configuredName), 0);
        var finishedJob = new BuildJob(queueItem, BuildStatus.SUCCESSFUL, null);
        finishedJob.setBuildJobId("long-agent-name-job");
        buildJobRepository.save(finishedJob);
        buildAgentInformation.clear();

        var single = request.get("/api/localci/courses/" + course.getId() + "/build-jobs/" + finishedJob.getBuildJobId(), HttpStatus.OK, Map.class);

        assertThat(single).containsEntry("buildAgentDisplayName", expectedName).doesNotContainKey("buildAgentAddress");
        assertThat(single.toString()).doesNotContain("10.20.30.40");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFinishedBuildJobsForCourse_excludesQueuedAndRunningJobs() throws Exception {
        buildJobRepository.save(finishedJob1);

        // A job that is still running must never show up in the finished-jobs list, not even when a filter is applied. The previous implementation only excluded
        // QUEUED/BUILDING on the unfiltered code path, so applying any filter (here: the course) leaked unfinished jobs into the result.
        BuildJob runningJob = buildJobRepository.save(buildJobForStatus(BuildStatus.BUILDING, "running-job"));
        BuildJob queuedJob = buildJobRepository.save(buildJobForStatus(BuildStatus.QUEUED, "queued-job"));

        PageableSearchDTO<String> pageableSearchDTO = pageableSearchUtilService.configureFinishedJobsSearchDTO();
        var result = request.getList("/api/localci/courses/" + course.getId() + "/finished-jobs", HttpStatus.OK, CourseFinishedBuildJobDTO.class,
                pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable"));

        assertThat(result).extracting(CourseFinishedBuildJobDTO::id).containsExactly(finishedJob1.getBuildJobId()).doesNotContain(runningJob.getBuildJobId(),
                queuedJob.getBuildJobId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetFinishedBuildJobs_filtersByBuildAgentAddress() throws Exception {
        buildJobRepository.save(finishedJob1);

        PageableSearchDTO<String> pageableSearchDTO = pageableSearchUtilService.configureFinishedJobsSearchDTO();

        LinkedMultiValueMap<String, String> matching = pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable");
        matching.add("buildAgentAddress", finishedJob1.getBuildAgentAddress());
        var matched = request.getList("/api/admin/finished-jobs", HttpStatus.OK, FinishedBuildJobDTO.class, matching);
        assertThat(matched).extracting(FinishedBuildJobDTO::id).contains(finishedJob1.getBuildJobId());

        LinkedMultiValueMap<String, String> nonMatching = pageableSearchUtilService.searchMapping(pageableSearchDTO, "pageable");
        nonMatching.add("buildAgentAddress", "no-such-agent:0000");
        var unmatched = request.getList("/api/admin/finished-jobs", HttpStatus.OK, FinishedBuildJobDTO.class, nonMatching);
        assertThat(unmatched).isEmpty();
    }

    /**
     * Builds an unfinished build job for the course under test, so that the finished-jobs filtering can be asserted against it.
     */
    private BuildJob buildJobForStatus(BuildStatus status, String buildJobId) {
        JobTimingInfo timingInfo = new JobTimingInfo(ZonedDateTime.now(), ZonedDateTime.now().plusMinutes(1), null, null, 0);
        BuildConfig buildConfig = new BuildConfig("echo 'test'", "test", "test", "test", "test", "test", null, null, false, false, null, 0, null, null, null, null);
        RepositoryInfo repositoryInfo = new RepositoryInfo("test", null, RepositoryType.USER, "test", "test", "test", null, null);
        var queueItem = new BuildJobQueueItem(buildJobId, "job-" + buildJobId, buildAgent, 1, course.getId(), 1, 1, 1, status, repositoryInfo, timingInfo, buildConfig, null);
        return new BuildJob(queueItem, status, null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildAgents_instructorAccessForbidden() throws Exception {
        request.get("/api/admin/build-agents", HttpStatus.FORBIDDEN, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildLogsForResult() throws Exception {
        try {
            buildJobRepository.save(finishedJobForLogs);
            BuildLogDTO buildLogEntry = new BuildLogDTO(ZonedDateTime.now(), "Dummy log");
            buildLogEntryService.saveBuildLogsToFile(List.of(buildLogEntry), "6", programmingExercise);
            var response = request.get("/api/localci/build-jobs/6/build-log", HttpStatus.OK, String.class);
            assertThat(response).contains("Dummy log");
        }
        finally {
            Path buildLogFile = Path.of("build-logs").resolve(programmingExercise.getCourseViaExerciseGroupOrCourseMember().getShortName())
                    .resolve(programmingExercise.getShortName()).resolve("6.log");
            Files.deleteIfExists(buildLogFile);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetBuildLogsForResult_asStudent_forbidden() throws Exception {
        buildJobRepository.save(finishedJobForLogs);
        request.get("/api/localci/build-jobs/6/build-log", HttpStatus.FORBIDDEN, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildLogsForResult_unknownBuildJob_notFound() throws Exception {
        request.get("/api/localci/build-jobs/unknown-build-job/build-log", HttpStatus.NOT_FOUND, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildJobStatistics() throws Exception {
        buildJobRepository.save(finishedJob1);
        buildJobRepository.save(finishedJob2);
        var response = request.get("/api/admin/build-job-statistics", HttpStatus.OK, BuildJobsStatisticsDTO.class);
        assertThat(response).isNotNull();
        assertThat(response.totalBuilds()).isGreaterThanOrEqualTo(2);
        assertThat(response.successfulBuilds()).isGreaterThanOrEqualTo(1);
        assertThat(response.failedBuilds()).isGreaterThanOrEqualTo(1);
        assertThat(response.cancelledBuilds()).isGreaterThanOrEqualTo(0);
    }

    /**
     * The course build overview must count only the builds of that course. Both overviews used to share one query with
     * a {@code (:courseId IS NULL OR b.courseId = :courseId)} guard; now that they are two methods, wiring the wrong one
     * here would show every course's builds in a single course's dashboard.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildJobStatisticsForCourseCountsOnlyThatCourse() throws Exception {
        // finishedJob1 was submitted for the course, finishedJob2 for a different one
        buildJobRepository.save(finishedJob1);
        buildJobRepository.save(finishedJob2);

        var response = request.get("/api/localci/courses/" + course.getId() + "/build-job-statistics", HttpStatus.OK, BuildJobsStatisticsDTO.class);

        assertThat(response.totalBuilds()).isEqualTo(1);
        assertThat(response.successfulBuilds()).isEqualTo(1);
        assertThat(response.failedBuilds()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testPauseBuildAgent() throws Exception {
        // Clear the manually added agent from BeforeEach - we want the service to manage its own agent
        buildAgentInformation.clear();
        // We need to clear the processing jobs to avoid the agent being set to ACTIVE again
        processingJobs.clear();
        // Reset initialized state so init() will re-register all listeners (including pause/resume topic listeners)
        sharedQueueProcessingService.resetInitializedState();
        // Re-initialize to register pause/resume topic listeners (they are removed in @BeforeEach)
        sharedQueueProcessingService.init();
        // Force immediate agent registration instead of waiting for the 10-second scheduled delay
        sharedQueueProcessingService.updateBuildAgentInformation();

        // Verify agent is registered (should be immediate after updateBuildAgentInformation, await is a safety net)
        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200)).until(() -> {
            var agent = buildAgentInformation.get(buildAgentShortName);
            return agent != null && (agent.status() == BuildAgentStatus.IDLE || agent.status() == BuildAgentStatus.ACTIVE);
        });

        request.put("/api/admin/agents/" + URLEncoder.encode(buildAgentShortName, StandardCharsets.UTF_8) + "/pause", null, HttpStatus.NO_CONTENT);
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            var agent = buildAgentInformation.get(buildAgentShortName);
            if (agent == null) {
                return false;
            }
            log.info("Current status of agent after pause operation {} : {}", agent.buildAgent().displayName(), agent.status());
            return agent.status() == BuildAgentStatus.PAUSED;
        });

        request.put("/api/admin/agents/" + URLEncoder.encode(buildAgentShortName, StandardCharsets.UTF_8) + "/resume", null, HttpStatus.NO_CONTENT);
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            var agent = buildAgentInformation.get(buildAgentShortName);
            if (agent == null) {
                return false;
            }
            log.info("Current status of agent after resume operation {} : {}", agent.buildAgent().displayName(), agent.status());
            return agent.status() == BuildAgentStatus.IDLE;
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testPauseAllBuildAgents() throws Exception {
        // Clear the manually added agent from BeforeEach - we want the service to manage its own agent
        buildAgentInformation.clear();
        // We need to clear the processing jobs to avoid the agent being set to ACTIVE again
        processingJobs.clear();
        // Reset initialized state so init() will re-register all listeners (including pause/resume topic listeners)
        sharedQueueProcessingService.resetInitializedState();
        // Re-initialize to register pause/resume topic listeners (they are removed in @BeforeEach)
        sharedQueueProcessingService.init();
        // Force immediate agent registration instead of waiting for the 10-second scheduled delay
        sharedQueueProcessingService.updateBuildAgentInformation();

        // Verify agent is registered (should be immediate after updateBuildAgentInformation, await is a safety net)
        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200)).until(() -> !buildAgentInformation.values().isEmpty());

        request.put("/api/admin/agents/pause-all", null, HttpStatus.NO_CONTENT);
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            var agents = buildAgentInformation.values();
            printAgentInformation(agents);
            return !agents.isEmpty() && agents.stream().allMatch(agent -> agent.status() == BuildAgentStatus.PAUSED);
        });

        request.put("/api/admin/agents/resume-all", null, HttpStatus.NO_CONTENT);
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            var agents = buildAgentInformation.values();
            printAgentInformation(agents);
            return !agents.isEmpty() && agents.stream().allMatch(agent -> agent.status() == BuildAgentStatus.IDLE);
        });
    }

    private static void printAgentInformation(Collection<BuildAgentInformation> agents) {
        log.info("Current statuses: {}", agents.stream().map(agent -> agent.buildAgent().displayName() + "=" + agent.status()).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildJob() {
        var now = ZonedDateTime.now();
        JobTimingInfo jobTimingInfo1 = new JobTimingInfo(now, now, null, now.plusSeconds(24), 24);
        JobTimingInfo jobTimingInfo2 = new JobTimingInfo(now, now.plusSeconds(5), null, now.plusSeconds(29), 24);
        JobTimingInfo jobTimingInfo3 = new JobTimingInfo(now.plusSeconds(1), null, null, null, 24);
        JobTimingInfo jobTimingInfo4 = new JobTimingInfo(now.plusSeconds(2), null, null, null, 24);
        JobTimingInfo jobTimingInfo5 = new JobTimingInfo(now.plusSeconds(3), null, null, null, 24);

        BuildConfig buildConfig = new BuildConfig("echo 'test'", "test", "test", "test", "test", "test", null, null, false, false, null, 0, null, null, null, null);
        RepositoryInfo repositoryInfo = new RepositoryInfo("test", null, RepositoryType.USER, "test", "test", "test", null, null);

        var job1 = new BuildJobQueueItem("1", "job1", buildAgent, 1, course.getId(), 1, 1, 1, BuildStatus.SUCCESSFUL, repositoryInfo, jobTimingInfo1, buildConfig, null, null,
                null);
        var job2 = new BuildJobQueueItem("2", "job2", buildAgent, 2, course.getId(), 1, 1, 2, BuildStatus.SUCCESSFUL, repositoryInfo, jobTimingInfo2, buildConfig, null, null,
                null);
        var job3 = new BuildJobQueueItem("3", "job3", buildAgent, 2, course.getId(), 1, 1, 2, BuildStatus.SUCCESSFUL, repositoryInfo, jobTimingInfo3, buildConfig, null, null,
                null);
        var job4 = new BuildJobQueueItem("4", "job4", buildAgent, 2, course.getId(), 1, 1, 2, BuildStatus.SUCCESSFUL, repositoryInfo, jobTimingInfo4, buildConfig, null, null,
                null);
        var job5 = new BuildJobQueueItem("5", "job5", buildAgent, 2, course.getId(), 1, 1, 2, BuildStatus.SUCCESSFUL, repositoryInfo, jobTimingInfo5, buildConfig, null, null,
                null);

        processingJobs.clear();
        processingJobs.put(job1.id(), job1);
        processingJobs.put(job2.id(), job2);
        queuedJobs.clear();
        queuedJobs.add(job3);
        queuedJobs.add(job4);
        queuedJobs.add(job5);

        agent1 = new BuildAgentInformation(buildAgent, 2, 2, new ArrayList<>(List.of(job1, job2)), BuildAgentStatus.ACTIVE, null, null,
                buildAgentConfiguration.getPauseAfterConsecutiveFailedJobs());
        buildAgentInformation.put(buildAgentShortName, agent1);

        var queueDurationEstimation = sharedQueueManagementService.getBuildJobEstimatedStartDate(job4.participationId());
        assertThat(queueDurationEstimation).isCloseTo(now.plusSeconds(48), within(2, ChronoUnit.SECONDS));
    }

    // --- Tests for getBuildJobById endpoint ---

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildJobById_runningJob() throws Exception {
        var result = request.get("/api/admin/build-jobs/" + job1.id(), HttpStatus.OK, BuildJobQueueItem.class);
        assertThat(result.id()).isEqualTo(job1.id());
        assertThat(result.name()).isEqualTo(job1.name());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildJobById_queuedJob() throws Exception {
        queuedJobs.add(job1);
        // Remove from processing to only have it in the queue
        processingJobs.remove(job1.id());
        var result = request.get("/api/admin/build-jobs/" + job1.id(), HttpStatus.OK, BuildJobQueueItem.class);
        assertThat(result.id()).isEqualTo(job1.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildJobById_finishedJob() throws Exception {
        buildJobRepository.save(finishedJob1);
        var result = request.get("/api/admin/build-jobs/" + finishedJob1.getBuildJobId(), HttpStatus.OK, FinishedBuildJobDTO.class);
        assertThat(result.id()).isEqualTo(finishedJob1.getBuildJobId());
        assertThat(result.status()).isEqualTo(BuildStatus.SUCCESSFUL);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetBuildJobById_notFound() throws Exception {
        request.get("/api/admin/build-jobs/nonexistent", HttpStatus.NOT_FOUND, Void.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildJobById_instructorForbidden() throws Exception {
        request.get("/api/admin/build-jobs/" + job1.id(), HttpStatus.FORBIDDEN, Void.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildJobByIdForCourse_runningJob() throws Exception {
        var result = request.get("/api/localci/courses/" + course.getId() + "/build-jobs/" + job1.id(), HttpStatus.OK, CourseBuildJobDTO.class);
        assertThat(result.id()).isEqualTo(job1.id());
        assertThat(result.buildConfig().commitHashToBuild()).isEqualTo(job1.buildConfig().commitHashToBuild());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCourseBuildJobViewsOmitBuildConfigurationAndAddresses() throws Exception {
        queuedJobs.add(job1);
        var queued = request.get("/api/localci/courses/" + course.getId() + "/queued-jobs", HttpStatus.OK, List.class);
        var running = request.get("/api/localci/courses/" + course.getId() + "/running-jobs", HttpStatus.OK, List.class);
        var single = request.get("/api/localci/courses/" + course.getId() + "/build-jobs/" + job1.id(), HttpStatus.OK, Map.class);

        var views = new ArrayList<Map<String, Object>>();
        queued.forEach(view -> views.add((Map<String, Object>) view));
        running.forEach(view -> views.add((Map<String, Object>) view));
        views.add(single);
        assertThat(views).isNotEmpty().allSatisfy(view -> {
            assertThat((Map<String, Object>) view.get("buildConfig")).containsOnlyKeys("commitHashToBuild");
            assertThat((Map<String, Object>) view.get("repositoryInfo")).doesNotContainKeys("assignmentRepositoryUri", "testRepositoryUri", "solutionRepositoryUri");
            assertThat((Map<String, Object>) view.get("buildAgent")).doesNotContainKey("memberAddress");
            assertThat(view).doesNotContainKey("submissionResult");
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildJobByIdForCourse_finishedJob() throws Exception {
        buildJobRepository.save(finishedJob1);
        var result = request.get("/api/localci/courses/" + course.getId() + "/build-jobs/" + finishedJob1.getBuildJobId(), HttpStatus.OK, CourseFinishedBuildJobDTO.class);
        assertThat(result.id()).isEqualTo(finishedJob1.getBuildJobId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildJobByIdForCourse_wrongCourse() throws Exception {
        request.get("/api/localci/courses/" + Long.MAX_VALUE + "/build-jobs/" + job1.id(), HttpStatus.FORBIDDEN, Void.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildJobByIdForCourse_notFound() throws Exception {
        request.get("/api/localci/courses/" + course.getId() + "/build-jobs/nonexistent", HttpStatus.NOT_FOUND, Void.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void testGetBuildJobByIdForCourse_wrongInstructorForbidden() throws Exception {
        request.get("/api/localci/courses/" + course.getId() + "/build-jobs/" + job1.id(), HttpStatus.FORBIDDEN, Void.class);
    }

    @Autowired
    private TempFileUtilService tempFileUtilService;

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void buildLogFallbackUsesPersistedCourseAndAdminScope() throws Exception {
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var job = buildJobForStatus(BuildStatus.SUCCESSFUL, "guard-course-log");
        job.setExerciseId(null);
        job = buildJobRepository.save(job);
        Path log = tempFileUtilService.createTempFile("guard-build-log", ".log");
        FileUtils.writeStringToFile(log.toFile(), "private archived build log", StandardCharsets.UTF_8);
        // Current storage resolves the directory through an exercise id. Isolate only that file lookup for legacy metadata.
        doReturn(new FileSystemResource(log)).when(fallbackBuildLogEntryService).retrieveBuildLogsFromFileForBuildJob(job.getBuildJobId());
        String url = "/api/localci/build-jobs/" + job.getBuildJobId() + "/build-log";
        try {
            userUtilService.unenrollUserFromCourse(caller, course);
            userUtilService.enrollUserInCourse(caller, course, CourseRole.TEACHING_ASSISTANT);
            request.get(url, HttpStatus.FORBIDDEN, String.class);
            userUtilService.unenrollUserFromCourse(caller, course);
            var foreignCourse = courseUtilService.addEmptyCourse();
            userUtilService.enrollUserInCourse(caller, foreignCourse, CourseRole.EDITOR);
            request.get(url, HttpStatus.FORBIDDEN, String.class);
            userUtilService.enrollUserInCourse(caller, course, CourseRole.EDITOR);
            request.performMvcRequest(get(url)).andExpect(status().isOk()).andExpect(content().string("private archived build log"))
                    .andExpect(content().contentTypeCompatibleWith("text/plain"))
                    .andExpect(header().string("Content-Disposition", "form-data; name=\"attachment\"; filename=\"build-guard-course-log.log\""));
            job.setCourseId(null);
            buildJobRepository.save(job);
            request.get(url, HttpStatus.FORBIDDEN, String.class);
            userUtilService.changeUser(TEST_PREFIX + "admin");
            assertThat(request.get(url, HttpStatus.OK, String.class)).isEqualTo("private archived build log");
        }
        finally {
            doCallRealMethod().when(fallbackBuildLogEntryService).retrieveBuildLogsFromFileForBuildJob(job.getBuildJobId());
            Files.deleteIfExists(log);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void buildLogOfDeletedExerciseIsAuthorizedThroughTheCourse() throws Exception {
        var job = buildJobForStatus(BuildStatus.SUCCESSFUL, "deleted-exercise-log");
        // build jobs are kept when their exercise is deleted, so the exercise id no longer resolves
        job.setExerciseId(Long.MAX_VALUE);
        job = buildJobRepository.save(job);
        Path log = tempFileUtilService.createTempFile("deleted-exercise-build-log", ".log");
        FileUtils.writeStringToFile(log.toFile(), "build log of a deleted exercise", StandardCharsets.UTF_8);
        doReturn(new FileSystemResource(log)).when(fallbackBuildLogEntryService).retrieveBuildLogsFromFileForBuildJob(job.getBuildJobId());
        String url = "/api/localci/build-jobs/" + job.getBuildJobId() + "/build-log";
        try {
            assertThat(request.get(url, HttpStatus.OK, String.class)).isEqualTo("build log of a deleted exercise");
            userUtilService.changeUser(TEST_PREFIX + "instructor2");
            request.get(url, HttpStatus.FORBIDDEN, String.class);
        }
        finally {
            doCallRealMethod().when(fallbackBuildLogEntryService).retrieveBuildLogsFromFileForBuildJob(job.getBuildJobId());
            Files.deleteIfExists(log);
        }
    }

}
