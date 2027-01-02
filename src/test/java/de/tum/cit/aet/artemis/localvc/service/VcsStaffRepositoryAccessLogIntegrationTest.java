package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.localci.service.LocalVCLocalCITestService;
import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTestBase;
import de.tum.cit.aet.artemis.programming.domain.AuthenticationMechanism;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPush;
import de.tum.cit.aet.artemis.programming.domain.VcsAccessLog;
import de.tum.cit.aet.artemis.programming.domain.VcsStaffRepositoryAccessLog;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO;
import de.tum.cit.aet.artemis.programming.dto.VcsAccessLogDTO;
import de.tum.cit.aet.artemis.programming.dto.VcsAccessLogEntryDTO;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.TestRepositoryPushRepository;
import de.tum.cit.aet.artemis.programming.repository.VcsStaffRepositoryAccessLogRepository;
import de.tum.cit.aet.artemis.programming.service.TestRepositoryPushService;
import de.tum.cit.aet.artemis.programming.service.VcsAccessLogOperations;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

/**
 * The access log of the tests and auxiliary repositories. They belong to the exercise and have no participation, so their entries refer to the exercise and to the repository
 * and are kept in a table of their own, which keeps them out of the log of the solution repository.
 */
class VcsStaffRepositoryAccessLogIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTestBase {

    private static final String TEST_PREFIX = "vcsstaffaccess";

    @Autowired
    private TestRepositoryPushService testPushService;

    @Autowired
    private TestRepositoryPushRepository testPushRepository;

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void retentionDetachesOnlyExpiredActorsAndKeepsTheirPushes() {
        var old = new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.HISTORICAL, null, null, "a".repeat(40));
        var cutoff = ZonedDateTime.now().minusDays(30);
        ReflectionTestUtils.setField(old, "acceptedAt", cutoff.minusDays(1));
        testPushService.recordPush(old);
        testPushService.recordPush(new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.GIT, "main", null, "b".repeat(40)));

        testPushRepository.clearActorsBefore(cutoff);

        var changes = testPushService.history(programmingExercise.getId(), null, 20).entries();
        assertThat(changes).extracting(change -> change.actorLogin()).containsExactly(instructor1Login, null);
        assertThat(changes.getLast().id()).isEqualTo(old.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void historyHidesExpiredLoginsEvenBeforeScheduledCleanup() throws Exception {
        var expired = new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.GIT, "main", null, "a".repeat(40));
        ReflectionTestUtils.setField(expired, "acceptedAt", ZonedDateTime.now().minusDays(366));
        testPushService.recordPush(expired);
        testPushService.recordPush(new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.EDITOR, "main", null, "b".repeat(40)));

        var page = request.get(historyUrl(), HttpStatus.OK, TestRepositoryPushPageDTO.class);
        assertThat(page.entries()).extracting(entry -> entry.actorLogin()).containsExactly(instructor1Login, null);
        assertThat(page.entries().getLast().id()).isEqualTo(expired.getId());
    }

    private String historyUrl() {
        return "/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository-pushes";
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void distinguishesRepeatedRevisionsAndPagesByExercise() throws Exception {
        String a = "a".repeat(40);
        String b = "b".repeat(40);
        var first = new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.EDITOR, "main", null, a);
        testPushService.recordPush(first);
        testPushService.recordPush(first);
        testPushService.recordPush(new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.GIT, "main", a, b));
        testPushService.recordPush(new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.REVERT, "main", b, a));

        var page = request.get(historyUrl() + "?size=2", HttpStatus.OK, TestRepositoryPushPageDTO.class);
        assertThat(page.entries()).extracting(entry -> entry.newSha()).containsExactly(a, b);
        assertThat(page.entries().getFirst().previousSha()).isEqualTo(b);
        assertThat(page.entries().getFirst().actorLogin()).isEqualTo(instructor1Login);
        assertThat(page.nextBeforeId()).isNotNull();
        var last = request.get(historyUrl() + "?size=2&beforeId=" + page.nextBeforeId(), HttpStatus.OK, TestRepositoryPushPageDTO.class);
        assertThat(last.entries()).singleElement().satisfies(entry -> assertThat(entry.id()).isEqualTo(first.getId()));
        assertThat(last.nextBeforeId()).isNull();
        var sandbox = new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.SANDBOX, "main", null, b);
        var sandboxId = testPushService.recordPush(sandbox);
        assertThat(sandboxId).isNotNull();
        assertThat(testPushService.recordPush(new TestRepositoryPush(programmingExercise, instructor1, TestRepositoryPush.Origin.SANDBOX, "main", null, b))).isEqualTo(sandboxId);
        assertThat(testPushService.history(programmingExercise.getId(), null, 20).entries()).hasSize(4);
        request.get(historyUrl() + "?size=51", HttpStatus.BAD_REQUEST, TestRepositoryPushPageDTO.class);
        request.get(historyUrl() + "?beforeId=0", HttpStatus.BAD_REQUEST, TestRepositoryPushPageDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentsCannotReadTestPushes() throws Exception {
        request.get(historyUrl(), HttpStatus.FORBIDDEN, TestRepositoryPushPageDTO.class);
    }

    private static final String AUXILIARY_NAME = "extras";

    @Autowired
    private VcsStaffRepositoryAccessLogRepository staffRepositoryAccessLogRepository;

    @Autowired
    private AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    @Autowired
    private VcsAccessLogService vcsAccessLogService;

    @Autowired
    private LocalVCBuildAgentAuthenticationService buildAgentAuthenticationService;

    @Autowired
    private TempFileUtilService tempFileUtilService;

    private LocalVCTestRepository testsRepository;

    private final List<Path> clones = new ArrayList<>();

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @BeforeEach
    void initRepositories() throws GitAPIException, IOException, URISyntaxException {
        testsRepository = localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey1, testsRepositorySlug);
        dockerClientTestService.mockInspectImage(dockerClient);
        vcsAccessLogRepository.deleteAll();
        staffRepositoryAccessLogRepository.deleteAll();
    }

    @AfterEach
    void removeRepositories() throws IOException {
        testsRepository.deleteWorkingCopy();
        for (Path clone : clones) {
            FileUtils.deleteDirectory(clone.toFile());
        }
        clones.clear();
        staffRepositoryAccessLogRepository.deleteAll();
    }

    private Git clone(String login, String slug) throws GitAPIException, IOException {
        Path directory = tempFileUtilService.createTempDirectory("vcs-staff-access-log-clone");
        clones.add(directory);
        return Git.cloneRepository().setURI(localVCLocalCITestService.buildLocalVCUri(login, projectKey1, slug)).setDirectory(directory.toFile())
                .setCredentialsProvider(LocalVCLocalCITestService.ONLY_THE_CREDENTIALS_IN_THE_URI).call();
    }

    private AuxiliaryRepository createAuxiliaryRepository() throws GitAPIException, IOException {
        var auxiliaryRepository = new AuxiliaryRepository();
        auxiliaryRepository.setName(AUXILIARY_NAME);
        auxiliaryRepository.setCheckoutDirectory(AUXILIARY_NAME);
        auxiliaryRepository.setExercise(programmingExercise);
        auxiliaryRepository = auxiliaryRepositoryRepository.save(auxiliaryRepository);
        localVCLocalCITestService.createRepository(projectKey1, projectKey1.toLowerCase(Locale.ROOT) + "-" + AUXILIARY_NAME);
        return auxiliaryRepository;
    }

    /** What the log shows for the tests repository: one entry per operation. */
    private List<VcsAccessLogEntryDTO> testsEntries() {
        return VcsAccessLogOperations
                .oneEntryPerOperation(staffRepositoryAccessLogRepository.findAllByExerciseIdAndRepositoryType(programmingExercise.getId(), RepositoryType.TESTS));
    }

    private List<VcsAccessLogEntryDTO> awaitTestsEntries(int count) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> testsEntries().size() >= count && testsEntries().stream().noneMatch(VcsStaffRepositoryAccessLogIntegrationTest::isAdvertisement));
        return testsEntries();
    }

    private static boolean isAdvertisement(VcsAccessLogEntryDTO entry) {
        return entry.repositoryActionType() == RepositoryActionType.READ || entry.repositoryActionType() == RepositoryActionType.WRITE;
    }

    /** The build agents that clone the repositories for the build of a push write entries of their own, which have no user, so the entries of people are looked at. */
    private void assertTheSolutionLogIsEmpty() {
        assertThat(vcsAccessLogRepository.findAllByParticipationId(solutionParticipation.getId())).filteredOn(entry -> entry.userId() != null).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aCloneOfTheTestsRepositoryIsLoggedForTheExerciseAndNotForTheSolution() throws Exception {
        String head = testsRepository.workingCopy().getRepository().resolve("HEAD").name();

        try (Git _ = clone(instructor1Login, testsRepositorySlug)) {
            assertThat(awaitTestsEntries(1)).singleElement().satisfies(entry -> {
                assertThat(entry.repositoryActionType()).isEqualTo(RepositoryActionType.CLONE);
                var stored = staffRepositoryAccessLogRepository.findByIdElseThrow(entry.id());
                assertThat(stored.getRepositoryType()).isEqualTo(RepositoryType.TESTS);
                assertThat(stored.getAuxiliaryRepository()).isNull();
                assertThat(entry.userId()).isEqualTo(instructor1.getId());
                assertThat(entry.authenticationMechanism()).isEqualTo(AuthenticationMechanism.USER_VCS_ACCESS_TOKEN);
                assertThat(entry.commitHash()).isEqualTo(head);
                assertThat(stored.getExercise().getId()).isEqualTo(programmingExercise.getId());
            });
        }
        assertTheSolutionLogIsEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aPushToTheTestsRepositoryIsLoggedWithTheCommitThatWasPushed() throws Exception {
        String previous = testsRepository.workingCopy().getRepository().resolve("HEAD").name();
        localVCLocalCITestService.commitFile(testsRepository.workingCopyPath(), testsRepository.workingCopy(), "first-file.txt");
        String commit = localVCLocalCITestService.commitFile(testsRepository.workingCopyPath(), testsRepository.workingCopy(), "tests-file.txt");
        localVCLocalCITestService.testPushSuccessful(testsRepository.workingCopy(), instructor1Login, projectKey1, testsRepositorySlug);

        assertThat(awaitTestsEntries(1)).singleElement().satisfies(entry -> {
            assertThat(entry.repositoryActionType()).isEqualTo(RepositoryActionType.PUSH);
            assertThat(entry.userId()).isEqualTo(instructor1.getId());
            assertThat(entry.commitHash()).isEqualTo(commit);
        });
        var history = request.get(historyUrl(), HttpStatus.OK, TestRepositoryPushPageDTO.class);
        assertThat(history.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.newSha()).isEqualTo(commit);
            assertThat(entry.previousSha()).isEqualTo(previous);
            assertThat(entry.origin()).isEqualTo(TestRepositoryPush.Origin.GIT);
            assertThat(entry.actorLogin()).isEqualTo(instructor1Login);
        });
        assertTheSolutionLogIsEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void aRefusedAttemptOnTheTestsRepositoryIsLoggedForTheExerciseAndNotForTheSolution() {
        assertThatThrownBy(() -> clone(student1Login, testsRepositorySlug).close()).isInstanceOf(GitAPIException.class);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(testsEntries()).singleElement().satisfies(entry -> {
            assertThat(entry.repositoryActionType()).isEqualTo(RepositoryActionType.CLONE_FAIL);
            assertThat(entry.userId()).isEqualTo(student1.getId());
        }));
        assertTheSolutionLogIsEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aCloneOfAnAuxiliaryRepositoryIsLoggedWithTheRepository() throws Exception {
        var auxiliaryRepository = createAuxiliaryRepository();

        try (Git _ = clone(instructor1Login, projectKey1.toLowerCase(Locale.ROOT) + "-" + AUXILIARY_NAME)) {
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(auxiliaryEntries(auxiliaryRepository)).singleElement().satisfies(entry -> {
                var stored = staffRepositoryAccessLogRepository.findByIdElseThrow(entry.id());
                assertThat(stored.getRepositoryType()).isEqualTo(RepositoryType.AUXILIARY);
                assertThat(stored.getRepositoryName()).isEqualTo(AUXILIARY_NAME);
                assertThat(entry.repositoryActionType()).isEqualTo(RepositoryActionType.CLONE);
                assertThat(entry.userId()).isEqualTo(instructor1.getId());
            }));
        }
        assertThat(testsEntries()).isEmpty();
        assertTheSolutionLogIsEmpty();
    }

    private List<VcsAccessLogEntryDTO> auxiliaryEntries(AuxiliaryRepository auxiliaryRepository) {
        return VcsAccessLogOperations.oneEntryPerOperation(staffRepositoryAccessLogRepository.findAllByAuxiliaryRepositoryId(auxiliaryRepository.getId()));
    }

    private VcsStaffRepositoryAccessLog store(String login, RepositoryType type, AuxiliaryRepository auxiliaryRepository, RepositoryActionType action, ZonedDateTime timestamp) {
        var target = new AccessLogTarget.OfStaffRepository(programmingExercise.getId(), type, auxiliaryRepository == null ? null : auxiliaryRepository.getId(),
                auxiliaryRepository == null ? null : auxiliaryRepository.getName());
        return vcsAccessLogService.createStaffRepositoryAccessLog(userUtilService.getUserByLogin(login), target, action, AuthenticationMechanism.PASSWORD, "hash", "10.0.0.1",
                timestamp);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theInstructorReadsTheLogOfTheTestsRepository() throws Exception {
        store(instructor1Login, RepositoryType.TESTS, null, RepositoryActionType.PUSH, ZonedDateTime.now());

        var log = request.getList("/api/programming/programming-exercises/" + programmingExercise.getId() + "/vcs-access-log/TESTS", HttpStatus.OK, VcsAccessLogDTO.class);

        assertThat(log).singleElement().satisfies(entry -> {
            assertThat(entry.repositoryActionType()).isEqualTo("PUSH");
            assertThat(entry.authenticationMechanism()).isEqualTo("PASSWORD");
            assertThat(entry.userId()).isEqualTo(instructor1.getId());
            assertThat(entry.buildAgent()).isFalse();
        });
    }

    /** The entries of build agents, which have no user, in the log of the participations of this exercise. Builds of earlier tests can still add entries for theirs. */
    private List<VcsAccessLog> buildAgentEntries() {
        Set<Long> participationIds = Set.of(programmingExercise.getTemplateParticipation().getId(), programmingExercise.getSolutionParticipation().getId());
        return vcsAccessLogRepository.findAll().stream().filter(entry -> entry.getUser() == null && participationIds.contains(entry.getParticipation().getId())).toList();
    }

    /**
     * A build agent clones the tests repository for every build. The lookup of the participation behind a repository answers the solution participation for it, so the clone used
     * to be listed as a clone of the solution repository, and the log of the tests repository stayed empty.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aBuildAgentCloneOfTheTestsRepositoryIsLoggedForTheTestsRepositoryAndNotForTheSolution() throws Exception {
        var testsUri = new LocalVCRepositoryUri(programmingExercise.getTestRepositoryUri());

        buildAgentAuthenticationService.saveBuildAgentVcsAccessLog(testsUri, "build-agent-1", "job-1", "10.0.0.7", AuthenticationMechanism.BUILD_JOB_TOKEN);

        await().atMost(Duration.ofSeconds(10))
                .until(() -> !staffRepositoryAccessLogRepository.findAllByExerciseIdAndRepositoryType(programmingExercise.getId(), RepositoryType.TESTS).isEmpty());
        var log = request.getList("/api/programming/programming-exercises/" + programmingExercise.getId() + "/vcs-access-log/TESTS", HttpStatus.OK, VcsAccessLogDTO.class);
        assertThat(log).singleElement().satisfies(entry -> {
            assertThat(entry.userId()).as("an agent is no user").isNull();
            assertThat(entry.name()).isEqualTo("Build agent build-agent-1 (build job job-1)");
            assertThat(entry.repositoryActionType()).isEqualTo("PULL");
            assertThat(entry.authenticationMechanism()).isEqualTo("BUILD_JOB_TOKEN");
            assertThat(entry.buildAgent()).isTrue();
        });
        // Cloning the repositories of the test itself is logged for their users, so only the entries of agents are of interest
        assertThat(buildAgentEntries()).as("nothing is written for the solution participation").isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aBuildAgentCloneOfTheSolutionRepositoryIsStillLoggedForTheSolutionParticipation() throws Exception {
        var solutionRepository = localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey1, solutionRepositorySlug);
        try {
            var solutionUri = new LocalVCRepositoryUri(programmingExercise.getSolutionRepositoryUri());

            buildAgentAuthenticationService.saveBuildAgentVcsAccessLog(solutionUri, "build-agent-1", "job-2", "10.0.0.7", AuthenticationMechanism.SSH);

            await().atMost(Duration.ofSeconds(10)).until(() -> !buildAgentEntries().isEmpty());
            assertThat(buildAgentEntries()).singleElement().satisfies(entry -> {
                assertThat(entry.getParticipation().getId()).isEqualTo(programmingExercise.getSolutionParticipation().getId());
                assertThat(entry.getAuthenticationMechanism()).isEqualTo(AuthenticationMechanism.SSH);
            });
            assertThat(staffRepositoryAccessLogRepository.findAllByExerciseIdAndRepositoryType(programmingExercise.getId(), RepositoryType.TESTS).stream()
                    .filter(entry -> entry.userId() == null)).as("not logged for the tests repository").isEmpty();
        }
        finally {
            solutionRepository.deleteWorkingCopy();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theLogOfTheTestsRepositoryHoldsNothingOfTheAuxiliaryRepositories() throws Exception {
        var auxiliaryRepository = createAuxiliaryRepository();
        store(instructor1Login, RepositoryType.AUXILIARY, auxiliaryRepository, RepositoryActionType.CLONE, ZonedDateTime.now());

        var testsLog = request.getList("/api/programming/programming-exercises/" + programmingExercise.getId() + "/vcs-access-log/TESTS", HttpStatus.OK, VcsAccessLogDTO.class);
        var auxiliaryLog = request.getList(
                "/api/programming/programming-exercises/" + programmingExercise.getId() + "/vcs-access-log/AUXILIARY?repositoryId=" + auxiliaryRepository.getId(), HttpStatus.OK,
                VcsAccessLogDTO.class);

        assertThat(testsLog).isEmpty();
        assertThat(auxiliaryLog).singleElement().satisfies(entry -> assertThat(entry.repositoryActionType()).isEqualTo("CLONE"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void anAuxiliaryRepositoryHasToBeNamedAndHasToExist() throws Exception {
        var auxiliaryRepository = createAuxiliaryRepository();
        String path = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/vcs-access-log/AUXILIARY";

        request.get(path, HttpStatus.BAD_REQUEST, List.class);
        request.get(path + "?repositoryId=" + (auxiliaryRepository.getId() + 1000), HttpStatus.NOT_FOUND, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void aTutorCannotReadTheLog() throws Exception {
        request.get(historyUrl(), HttpStatus.FORBIDDEN, TestRepositoryPushPageDTO.class);
        request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/vcs-access-log/TESTS", HttpStatus.FORBIDDEN, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void onlyTheRepositoriesOfAnExerciseHaveALog() throws Exception {
        request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/vcs-access-log/USER", HttpStatus.BAD_REQUEST, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void theEntriesOfARemovedAuxiliaryRepositoryStayWithItsName() throws Exception {
        var auxiliaryRepository = createAuxiliaryRepository();
        var entry = store(instructor1Login, RepositoryType.AUXILIARY, auxiliaryRepository, RepositoryActionType.CLONE, ZonedDateTime.now());

        auxiliaryRepositoryRepository.deleteById(auxiliaryRepository.getId());

        var stored = staffRepositoryAccessLogRepository.findById(entry.getId()).orElseThrow();
        assertThat(stored.getAuxiliaryRepository()).isNull();
        assertThat(stored.getRepositoryName()).isEqualTo(AUXILIARY_NAME);
    }

    @Test
    void theCleanupDeletesOnlyTheOutdatedEntriesOfBothLogs() {
        // Far in the past, so that the entries of other tests are recent
        var date = ZonedDateTime.now().minusYears(20);
        var outdatedStaffEntry = store(instructor1Login, RepositoryType.TESTS, null, RepositoryActionType.CLONE, date.minusDays(1));
        var recentStaffEntry = store(instructor1Login, RepositoryType.TESTS, null, RepositoryActionType.CLONE, date.plusDays(1));
        var outdatedEntry = vcsAccessLogRepository.save(solutionEntry(date.minusDays(1)));
        var recentEntry = vcsAccessLogRepository.save(solutionEntry(date.plusDays(1)));

        assertThat(staffRepositoryAccessLogRepository.deleteAllBeforeDate(date)).isEqualTo(1);
        assertThat(vcsAccessLogRepository.deleteAllBeforeDate(date)).isEqualTo(1);

        assertThat(staffRepositoryAccessLogRepository.existsById(outdatedStaffEntry.getId())).isFalse();
        assertThat(staffRepositoryAccessLogRepository.existsById(recentStaffEntry.getId())).isTrue();
        assertThat(vcsAccessLogRepository.existsById(outdatedEntry.getId())).isFalse();
        assertThat(vcsAccessLogRepository.existsById(recentEntry.getId())).isTrue();
    }

    private VcsAccessLog solutionEntry(ZonedDateTime timestamp) {
        return new VcsAccessLog(null, solutionParticipation, "Build agent", "", RepositoryActionType.PULL, AuthenticationMechanism.BUILD_JOB_TOKEN, "", "10.0.0.3", timestamp);
    }
}
