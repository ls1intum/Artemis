package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.config.Constants.LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY;
import static de.tum.cit.aet.artemis.core.config.Constants.LOCAL_CI_RESULTS_DIRECTORY;
import static de.tum.cit.aet.artemis.localci.service.LocalVCLocalCITestService.ONLY_THE_CREDENTIALS_IN_THE_URI;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.web.util.UriComponentsBuilder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.ldap.LdapUserDto;
import de.tum.cit.aet.artemis.account.util.UserFactory;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.CreateTestRunDTO;
import de.tum.cit.aet.artemis.exam.service.StudentExamService;
import de.tum.cit.aet.artemis.exam.util.ExamPrepareExercisesTestUtil;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationLocalCILocalVCTestBase;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.OnlineIdeExperienceLevel;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.dto.CreateProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseTimelineUpdateDTO;
import de.tum.cit.aet.artemis.programming.dto.ReopenDateChangeDTO;
import de.tum.cit.aet.artemis.programming.dto.ReopenIndividualDueDateDTO;
import de.tum.cit.aet.artemis.programming.dto.ReopenIndividualDueDatesDTO;
import de.tum.cit.aet.artemis.programming.dto.ReopenResultDTO;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;

/**
 * Integration tests for LocalVC fetch and push operations.
 * Tests verify that fetching and pushing changes is possible for authorized users in:
 * - Template, tests, solution, aux repos (only editors and instructors)
 * - Student repos (only students with access to the repo + TAs and above)
 * <p>
 * Programming exercises are created via REST API which automatically creates repositories.
 * Docker/LocalCI execution is mocked to avoid lengthy tests.
 */
class LocalVCFetchAndPushIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTestBase {

    private static final String TEST_PREFIX = "localvcfetchpush";

    @Value("${artemis.version-control.url}")
    private URI localVCBaseUri;

    @Autowired
    private StudentExamService studentExamService;

    @Autowired
    private TempFileUtilService tempFileUtilService;

    private Course course;

    private User student1;

    private User student2;

    private User tutor1;

    private User editor1;

    private User instructor1;

    // Store cloned repository paths for cleanup
    private final java.util.List<Path> clonedRepoPaths = new java.util.ArrayList<>();

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @BeforeEach
    void setup() throws InvalidNameException {
        // Create users
        List<User> users = userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        student1 = users.stream().filter(u -> u.getLogin().equals(TEST_PREFIX + "student1")).findFirst().orElseThrow();
        student2 = users.stream().filter(u -> u.getLogin().equals(TEST_PREFIX + "student2")).findFirst().orElseThrow();
        tutor1 = users.stream().filter(u -> u.getLogin().equals(TEST_PREFIX + "tutor1")).findFirst().orElseThrow();
        editor1 = users.stream().filter(u -> u.getLogin().equals(TEST_PREFIX + "editor1")).findFirst().orElseThrow();
        instructor1 = users.stream().filter(u -> u.getLogin().equals(TEST_PREFIX + "instructor1")).findFirst().orElseThrow();

        // Setup course without programming exercise (we'll create exercises via REST API)
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);

        // Mock LDAP authentication
        mockLdapUserAuthentication();

        // Mock Docker image inspection
        dockerClientTestService.mockInspectImage(dockerClient);
    }

    private void mockLdapUserAuthentication() throws InvalidNameException {
        var student1Ldap = new LdapUserDto().login(TEST_PREFIX + "student1");
        student1Ldap.setUid(new LdapName("cn=student1,ou=test,o=lab"));

        var student2Ldap = new LdapUserDto().login(TEST_PREFIX + "student2");
        student2Ldap.setUid(new LdapName("cn=student2,ou=test,o=lab"));

        var tutor1Ldap = new LdapUserDto().login(TEST_PREFIX + "tutor1");
        tutor1Ldap.setUid(new LdapName("cn=tutor1,ou=test,o=lab"));

        var editor1Ldap = new LdapUserDto().login(TEST_PREFIX + "editor1");
        editor1Ldap.setUid(new LdapName("cn=editor1,ou=test,o=lab"));

        var instructor1Ldap = new LdapUserDto().login(TEST_PREFIX + "instructor1");
        instructor1Ldap.setUid(new LdapName("cn=instructor1,ou=test,o=lab"));

        var fakeUser = new LdapUserDto().login(localVCBaseUsername);
        fakeUser.setUid(new LdapName("cn=" + localVCBaseUsername + ",ou=test,o=lab"));

        doReturn(Optional.of(student1Ldap)).when(ldapUserService).findByLogin(student1Ldap.getLogin());
        doReturn(Optional.of(student2Ldap)).when(ldapUserService).findByLogin(student2Ldap.getLogin());
        doReturn(Optional.of(tutor1Ldap)).when(ldapUserService).findByLogin(tutor1Ldap.getLogin());
        doReturn(Optional.of(editor1Ldap)).when(ldapUserService).findByLogin(editor1Ldap.getLogin());
        doReturn(Optional.of(instructor1Ldap)).when(ldapUserService).findByLogin(instructor1Ldap.getLogin());
        doReturn(Optional.of(fakeUser)).when(ldapUserService).findByLogin(localVCBaseUsername);

        doReturn(true).when(ldapTemplate).compare(anyString(), anyString(), any());
    }

    @AfterEach
    void tearDown() throws IOException {
        // Clean up cloned repositories
        for (Path repoPath : clonedRepoPaths) {
            if (Files.exists(repoPath)) {
                FileUtils.deleteDirectory(repoPath.toFile());
            }
        }
        clonedRepoPaths.clear();
        buildJobRepository.deleteAll();
    }

    /**
     * Creates a programming exercise via REST API which automatically creates template, solution, and tests repositories.
     */
    private ProgrammingExercise createProgrammingExerciseViaApi(String channelName) throws Exception {
        // Mock Docker for the initial template and solution builds
        mockDockerClientForExerciseCreation();

        ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);
        newExercise.setProjectType(ProjectType.PLAIN_GRADLE);
        newExercise.setAllowOfflineIde(true);
        newExercise.setChannelName(channelName);

        return request.postWithResponseBody("/api/programming/programming-exercises/setup",
                CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);
    }

    /**
     * Creates a team programming exercise via REST API whose due date has just passed, so that students can practice it, together with a team of student1 and student2.
     */
    private ProgrammingExercise createTeamProgrammingExerciseOpenForPractice(String channelName, String teamShortName) throws Exception {
        mockDockerClientForExerciseCreation();
        ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);
        newExercise.setProjectType(ProjectType.PLAIN_GRADLE);
        newExercise.setAllowOfflineIde(true);
        newExercise.setChannelName(channelName);
        newExercise.setMode(ExerciseMode.TEAM);
        ProgrammingExercise exercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);

        Team team = new Team();
        team.setName(teamShortName);
        team.setShortName(teamShortName);
        team.setExercise(exercise);
        team.setStudents(Set.of(student1, student2));
        teamRepository.save(team);

        exercise = programmingExerciseRepository.findByIdElseThrow(exercise.getId());
        exercise.setDueDate(ZonedDateTime.now().minusMinutes(1));
        return programmingExerciseRepository.save(exercise);
    }

    /**
     * Creates a programming exercise with an auxiliary repository via REST API.
     */
    private ProgrammingExercise createProgrammingExerciseWithAuxRepoViaApi() throws Exception {
        // Mock Docker for the initial template and solution builds
        mockDockerClientForExerciseCreation();

        ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);
        newExercise.setProjectType(ProjectType.PLAIN_GRADLE);
        newExercise.setAllowOfflineIde(true);
        newExercise.setChannelName("test-aux-repo");

        // Add auxiliary repository configuration
        AuxiliaryRepository auxRepo = new AuxiliaryRepository();
        auxRepo.setName("testaux");
        auxRepo.setCheckoutDirectory("aux");
        auxRepo.setDescription("Auxiliary repository for testing");
        newExercise.setAuxiliaryRepositories(Set.of(auxRepo));

        return request.postWithResponseBody("/api/programming/programming-exercises/setup",
                CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);
    }

    /**
     * Clones a repository from the server and returns the Git handle.
     * The cloned repository is tracked for cleanup.
     */
    private Git cloneRepository(String username, String projectKey, String repositorySlug) throws GitAPIException, IOException {
        String repoUri = buildRepositoryUri(username, projectKey, repositorySlug);
        Path clonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-test-clone-");
        clonedRepoPaths.add(clonePath);

        return Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(repoUri).setDirectory(clonePath.toFile()).call();
    }

    /**
     * Builds a repository URI with credentials for the local VC server.
     */
    private String buildRepositoryUri(String username, String projectKey, String repositorySlug) {
        String userInfo = username + ":" + UserFactory.USER_PASSWORD;
        return UriComponentsBuilder.fromUri(localVCBaseUri).port(port).userInfo(userInfo).pathSegment("git", projectKey.toUpperCase(Locale.ROOT), repositorySlug + ".git").build()
                .toUri().toString();
    }

    /**
     * Builds a repository URI with a specific token as password for the local VC server.
     */
    private String buildRepositoryUriWithToken(String username, String token, String projectKey, String repositorySlug) {
        String userInfo = username + ":" + token;
        return UriComponentsBuilder.fromUri(localVCBaseUri).port(port).userInfo(userInfo).pathSegment("git", projectKey.toUpperCase(Locale.ROOT), repositorySlug + ".git").build()
                .toUri().toString();
    }

    /**
     * Tests fetch operation - expects success.
     */
    private void testFetchSuccessful(Git git, String username, String projectKey, String repositorySlug) {
        try {
            String repoUri = buildRepositoryUri(username, projectKey, repositorySlug);
            git.fetch().setRemote(repoUri).setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/origin/*")).call();
        }
        catch (GitAPIException e) {
            throw new AssertionError("Fetch should have succeeded but failed: " + e.getMessage(), e);
        }
    }

    /**
     * Tests fetch operation - expects error containing the given message.
     */
    private void testFetchReturnsForbidden(Git git, String username, String projectKey, String repositorySlug) {
        String repoUri = buildRepositoryUri(username, projectKey, repositorySlug);
        try {
            git.fetch().setRemote(repoUri).setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/origin/*")).call();
            throw new AssertionError("Fetch should have failed but succeeded");
        }
        catch (TransportException e) {
            assertThat(e.getMessage()).contains(AbstractProgrammingIntegrationLocalCILocalVCTestBase.FORBIDDEN);
        }
        catch (GitAPIException e) {
            throw new AssertionError("Expected TransportException but got: " + e.getClass().getSimpleName(), e);
        }
    }

    /**
     * Tests push operation - expects success.
     */
    private void testPushSuccessful(Git git, String username, String projectKey, String repositorySlug) {
        try {
            String repoUri = buildRepositoryUri(username, projectKey, repositorySlug);
            git.push().setRemote(repoUri).setRefSpecs(new RefSpec("HEAD:refs/heads/main")).call();
        }
        catch (GitAPIException e) {
            throw new AssertionError("Push should have succeeded but failed: " + e.getMessage(), e);
        }
    }

    /**
     * Tests push operation - expects error containing the given message.
     */
    private void testPushReturnsForbidden(Git git, String username, String projectKey, String repositorySlug) {
        String repoUri = buildRepositoryUri(username, projectKey, repositorySlug);
        try {
            git.push().setRemote(repoUri).setRefSpecs(new RefSpec("HEAD:refs/heads/main")).call();
            throw new AssertionError("Push should have failed but succeeded");
        }
        catch (TransportException e) {
            assertThat(e.getMessage()).contains(AbstractProgrammingIntegrationLocalCILocalVCTestBase.FORBIDDEN);
        }
        catch (GitAPIException e) {
            throw new AssertionError("Expected TransportException but got: " + e.getClass().getSimpleName(), e);
        }
    }

    /**
     * Creates a file and commits it to the repository.
     */
    private void commitFile(Git git, String fileName) throws GitAPIException, IOException {
        Path repoPath = git.getRepository().getWorkTree().toPath();
        Path filePath = repoPath.resolve(fileName);
        FileUtils.writeStringToFile(filePath.toFile(), "Test content for " + fileName, StandardCharsets.UTF_8);
        git.add().addFilepattern(fileName).call();
        GitService.commit(git).setMessage("Add " + fileName).call();
    }

    /**
     * Mocks Docker client for exercise creation (template and solution builds).
     */
    private void mockDockerClientForExerciseCreation() throws IOException {
        // Mock the test results for template (all fail) and solution (all succeed) builds
        Map<String, String> templateBuildTestResults = dockerClientTestService.createMapFromTestResultsFolder(ALL_FAIL_TEST_RESULTS_PATH);
        Map<String, String> solutionBuildTestResults = dockerClientTestService.createMapFromTestResultsFolder(ALL_SUCCEED_TEST_RESULTS_PATH);
        dockerClientTestService.mockInputStreamReturnedFromContainer(dockerClient, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + LOCAL_CI_RESULTS_DIRECTORY,
                templateBuildTestResults, solutionBuildTestResults);

        // Mock commit hash retrieval for both template and solution builds
        dockerClientTestService.mockInputStreamReturnedFromContainer(dockerClient, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/testing-dir/assignment/.git/refs/heads/[^/]+",
                Map.of("assignmentCommitHash", DUMMY_COMMIT_HASH), Map.of("assignmentCommitHash", DUMMY_COMMIT_HASH));

        dockerClientTestService.mockInputStreamReturnedFromContainer(dockerClient, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/testing-dir/.git/refs/heads/[^/]+",
                Map.of("testsCommitHash", DUMMY_COMMIT_HASH), Map.of("testsCommitHash", DUMMY_COMMIT_HASH));
    }

    /**
     * Mocks Docker client for student build execution.
     */
    private void mockDockerClientForStudentBuild() throws IOException {
        Map<String, String> testResults = dockerClientTestService.createMapFromTestResultsFolder(ALL_SUCCEED_TEST_RESULTS_PATH);
        dockerClientTestService.mockInputStreamReturnedFromContainer(dockerClient, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + LOCAL_CI_RESULTS_DIRECTORY, testResults,
                testResults);

        dockerClientTestService.mockInputStreamReturnedFromContainer(dockerClient, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/testing-dir/assignment/.git/refs/heads/[^/]+",
                Map.of("commitHash", DUMMY_COMMIT_HASH), Map.of("commitHash", DUMMY_COMMIT_HASH));

        dockerClientTestService.mockInputStreamReturnedFromContainer(dockerClient, LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/testing-dir/.git/refs/heads/[^/]+",
                Map.of("testsCommitHash", DUMMY_COMMIT_HASH), Map.of("testsCommitHash", DUMMY_COMMIT_HASH));
    }

    @Nested
    class CourseExerciseTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_templateRepository() throws Exception {
            // Create exercise via REST API - this creates template, solution, and tests repos
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-template-repo");
            String projectKey = exercise.getProjectKey();
            String templateRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-exercise";

            // Students should NOT be able to fetch or push
            try (Git studentGit = cloneRepository(instructor1.getLogin(), projectKey, templateRepoSlug)) {
                testFetchReturnsForbidden(studentGit, student1.getLogin(), projectKey, templateRepoSlug);
                testPushReturnsForbidden(studentGit, student1.getLogin(), projectKey, templateRepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git tutorGit = cloneRepository(instructor1.getLogin(), projectKey, templateRepoSlug)) {
                testFetchSuccessful(tutorGit, tutor1.getLogin(), projectKey, templateRepoSlug);
                testPushReturnsForbidden(tutorGit, tutor1.getLogin(), projectKey, templateRepoSlug);
            }

            // Editors should be able to fetch and push
            try (Git editorGit = cloneRepository(instructor1.getLogin(), projectKey, templateRepoSlug)) {
                testFetchSuccessful(editorGit, editor1.getLogin(), projectKey, templateRepoSlug);
                commitFile(editorGit, "editor-file.txt");
                testPushSuccessful(editorGit, editor1.getLogin(), projectKey, templateRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git instructorGit = cloneRepository(instructor1.getLogin(), projectKey, templateRepoSlug)) {
                testFetchSuccessful(instructorGit, instructor1.getLogin(), projectKey, templateRepoSlug);
                commitFile(instructorGit, "instructor-file.txt");
                testPushSuccessful(instructorGit, instructor1.getLogin(), projectKey, templateRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_solutionRepository() throws Exception {
            // Create exercise via REST API
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-solution-repo");
            String projectKey = exercise.getProjectKey();
            String solutionRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-solution";

            // Students should NOT be able to fetch or push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, solutionRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, solutionRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, solutionRepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, solutionRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, solutionRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, solutionRepoSlug);
            }

            // Editors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, solutionRepoSlug)) {
                testFetchSuccessful(git, editor1.getLogin(), projectKey, solutionRepoSlug);
                commitFile(git, "editor-solution.txt");
                testPushSuccessful(git, editor1.getLogin(), projectKey, solutionRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, solutionRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, solutionRepoSlug);
                commitFile(git, "instructor-solution.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, solutionRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_testsRepository() throws Exception {
            // Create exercise via REST API
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-tests-repo");
            String projectKey = exercise.getProjectKey();
            String testsRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";

            // Students should NOT be able to fetch or push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, testsRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, testsRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, testsRepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, testsRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, testsRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, testsRepoSlug);
            }

            // Editors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, testsRepoSlug)) {
                testFetchSuccessful(git, editor1.getLogin(), projectKey, testsRepoSlug);
                commitFile(git, "editor-test.txt");
                testPushSuccessful(git, editor1.getLogin(), projectKey, testsRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, testsRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, testsRepoSlug);
                commitFile(git, "instructor-test.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, testsRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_auxiliaryRepository() throws Exception {
            // Create exercise with auxiliary repository via REST API
            ProgrammingExercise exercise = createProgrammingExerciseWithAuxRepoViaApi();
            String projectKey = exercise.getProjectKey();

            // Get the auxiliary repository slug from the created exercise
            assertThat(exercise.getAuxiliaryRepositories()).hasSize(1);
            AuxiliaryRepository auxRepo = exercise.getAuxiliaryRepositories().iterator().next();
            String auxRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + auxRepo.getName().toLowerCase(Locale.ROOT);

            // First, push an initial commit as instructor to populate the aux repo (empty repos cause DetachedHeadException on push)
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, auxRepoSlug)) {
                commitFile(git, "initial-aux.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, auxRepoSlug);
            }

            // Students should NOT be able to fetch or push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, auxRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, auxRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, auxRepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, auxRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, auxRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, auxRepoSlug);
            }

            // Editors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, auxRepoSlug)) {
                testFetchSuccessful(git, editor1.getLogin(), projectKey, auxRepoSlug);
                commitFile(git, "editor-aux.txt");
                testPushSuccessful(git, editor1.getLogin(), projectKey, auxRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, auxRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, auxRepoSlug);
                commitFile(git, "instructor-aux.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, auxRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testFetchPush_studentRepository_duringWorkingTime() throws Exception {
            // Create exercise via REST API (as instructor)
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-student-repo");
            String projectKey = exercise.getProjectKey();

            // Switch back to student1 and start exercise via REST API
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();

            StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);

            assertThat(participation).isNotNull();
            assertThat(participation.student().getId()).isEqualTo(student1.getId());

            String student1RepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();

            // Student1 should be able to fetch and push to their own repository
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), projectKey, student1RepoSlug);
                commitFile(git, "student1-submission.txt");
                testPushSuccessful(git, student1.getLogin(), projectKey, student1RepoSlug);
            }

            // Student2 should NOT be able to access student1's repository
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, student2.getLogin(), projectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student2.getLogin(), projectKey, student1RepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, student1RepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, student1RepoSlug);
            }

            // Editors should be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, editor1.getLogin(), projectKey, student1RepoSlug);
                commitFile(git, "editor-feedback.txt");
                testPushSuccessful(git, editor1.getLogin(), projectKey, student1RepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, student1RepoSlug);
                commitFile(git, "instructor-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStartParticipation_withOnlineIdeExperienceLevel_writesTheEduIdeConfiguration() throws Exception {
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-online-ide-level");
            String projectKey = exercise.getProjectKey();
            setAllowOnlineIde(exercise.getId(), true);
            var buildConfig = programmingExerciseBuildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exercise.getId());
            buildConfig.setOnlineIdeExperienceLevel(OnlineIdeExperienceLevel.ADVANCED);
            programmingExerciseBuildConfigRepository.save(buildConfig);

            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);

            String student1RepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                Path configuration = git.getRepository().getWorkTree().toPath().resolve(OnlineIdeExperienceLevel.EDU_IDE_CONFIGURATION_PATH);
                assertThat(configuration).as("the student repository carries the selected level").exists();
                assertThat(Files.readString(configuration)).contains("\"level\": \"advanced\"");
                assertThat(git.log().call()).as("the configuration is part of the initial commit").hasSize(1);
            }

            // Without the online IDE, the level has no effect and no configuration is written
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            setAllowOnlineIde(exercise.getId(), false);

            userUtilService.changeUser(TEST_PREFIX + "student2");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);

            String student2RepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + student2.getLogin();
            try (Git git = cloneRepository(student2.getLogin(), projectKey, student2RepoSlug)) {
                assertThat(git.getRepository().getWorkTree().toPath().resolve(OnlineIdeExperienceLevel.EDU_IDE_CONFIGURATION_PATH)).doesNotExist();
            }
        }

        private void setAllowOnlineIde(long exerciseId, boolean allowOnlineIde) {
            ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);
            exercise.setAllowOnlineIde(allowOnlineIde);
            programmingExerciseRepository.save(exercise);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_studentRepository_afterDueDate() throws Exception {
            // Create exercise via REST API (due date in the future initially)
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-after-due");
            String projectKey = exercise.getProjectKey();

            // Student1 starts the exercise via REST API (this creates the repository)
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);

            // Now set due date to the past (re-fetch exercise to avoid Hibernate orphan removal of the new participation)
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            exercise = programmingExerciseRepository.findByIdElseThrow(exercise.getId());
            exercise.setDueDate(ZonedDateTime.now().minusMinutes(1));
            programmingExerciseRepository.save(exercise);

            String student1RepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();

            // Student1 should be able to fetch but NOT push after due date
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), projectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, student1RepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), projectKey, student1RepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, student1RepoSlug);
            }

            // Instructors should still be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, student1RepoSlug);
                commitFile(git, "instructor-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_twoStudentsStartExercise() throws Exception {
            // Create exercise via REST API
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-two-students");
            String projectKey = exercise.getProjectKey();

            // Student1 starts the exercise via REST API
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            StudentParticipationDTO participation1 = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);

            assertThat(participation1).isNotNull();
            assertThat(participation1.student().getId()).isEqualTo(student1.getId());

            // Student2 starts the exercise via REST API
            userUtilService.changeUser(TEST_PREFIX + "student2");
            mockDockerClientForStudentBuild();
            StudentParticipationDTO participation2 = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);

            assertThat(participation2).isNotNull();
            assertThat(participation2.student().getId()).isEqualTo(student2.getId());

            String student1RepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();
            String student2RepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + student2.getLogin();

            // Student1 can access their own repo
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), projectKey, student1RepoSlug);
                commitFile(git, "student1-work.txt");
                testPushSuccessful(git, student1.getLogin(), projectKey, student1RepoSlug);
            }

            // Student2 can access their own repo
            try (Git git = cloneRepository(student2.getLogin(), projectKey, student2RepoSlug)) {
                testFetchSuccessful(git, student2.getLogin(), projectKey, student2RepoSlug);
                commitFile(git, "student2-work.txt");
                testPushSuccessful(git, student2.getLogin(), projectKey, student2RepoSlug);
            }

            // Student1 cannot access student2's repo
            try (Git git = cloneRepository(student2.getLogin(), projectKey, student2RepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, student2RepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, student2RepoSlug);
            }

            // Student2 cannot access student1's repo
            try (Git git = cloneRepository(student1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, student2.getLogin(), projectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student2.getLogin(), projectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_studentRepository_beforeStartDate() throws Exception {
            // Create exercise with start date in the future
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-before-start");
            exercise.setStartDate(ZonedDateTime.now().plusHours(1));
            programmingExerciseRepository.save(exercise);

            String projectKey = exercise.getProjectKey();

            // Create participation for student1 via utility (not REST API since start date is in future)
            participationUtilService.addStudentParticipationForProgrammingExercise(exercise, student1.getLogin());
            String student1RepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();

            // Student1 should NOT be able to fetch or push before start date
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, student1RepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, student1RepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, student1RepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, student1RepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, student1RepoSlug);
                commitFile(git, "instructor-file.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, student1RepoSlug);
            }
        }
    }

    @Nested
    class TeamModeTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teamRepository_teamMemberAccess() throws Exception {
            // Create team exercise via REST API
            mockDockerClientForExerciseCreation();
            ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);
            newExercise.setProjectType(ProjectType.PLAIN_GRADLE);
            newExercise.setAllowOfflineIde(true);
            newExercise.setChannelName("test-team-exercise");
            newExercise.setMode(ExerciseMode.TEAM);
            ProgrammingExercise exercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                    CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);

            String projectKey = exercise.getProjectKey();

            // Create team with student1 as member
            Team team = new Team();
            team.setName("Team 1");
            team.setShortName("team1");
            team.setExercise(exercise);
            team.setStudents(Set.of(student1));
            teamRepository.save(team);

            String teamRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-team1";

            // Team member (student1) starts the exercise via REST API (creates repo)
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);

            // Team member (student1) should be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), projectKey, teamRepoSlug);
                commitFile(git, "team-work.txt");
                testPushSuccessful(git, student1.getLogin(), projectKey, teamRepoSlug);
            }

            // Non-team member (student2) should NOT be able to access
            try (Git git = cloneRepository(student1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchReturnsForbidden(git, student2.getLogin(), projectKey, teamRepoSlug);
                testPushReturnsForbidden(git, student2.getLogin(), projectKey, teamRepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, teamRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, teamRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, teamRepoSlug);
                commitFile(git, "instructor-team-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, teamRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teamRepository_beforeStartDate() throws Exception {
            // Create team exercise with start date in the future
            mockDockerClientForExerciseCreation();
            ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusDays(7), course);
            newExercise.setProjectType(ProjectType.PLAIN_GRADLE);
            newExercise.setAllowOfflineIde(true);
            newExercise.setChannelName("test-team-before-start");
            newExercise.setMode(ExerciseMode.TEAM);
            ProgrammingExercise exercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                    CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);

            String projectKey = exercise.getProjectKey();

            // Create team with student1 as member
            Team team = new Team();
            team.setName("Team 2");
            team.setShortName("team2");
            team.setExercise(exercise);
            team.setStudents(Set.of(student1));
            team = teamRepository.save(team);

            // Add team participation
            participationUtilService.addTeamParticipationForProgrammingExercise(exercise, team);

            String teamRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-team2";

            // Team member should NOT be able to access before start date
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, teamRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, teamRepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, teamRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, teamRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, teamRepoSlug);
                commitFile(git, "instructor-setup.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, teamRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teamRepository_afterDueDate() throws Exception {
            // Create team exercise (due date in the future initially)
            mockDockerClientForExerciseCreation();
            ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(2), ZonedDateTime.now().plusDays(7), course);
            newExercise.setProjectType(ProjectType.PLAIN_GRADLE);
            newExercise.setAllowOfflineIde(true);
            newExercise.setChannelName("test-team-after-due");
            newExercise.setMode(ExerciseMode.TEAM);
            ProgrammingExercise exercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                    CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);

            String projectKey = exercise.getProjectKey();

            // Create team with student1 as member
            Team team = new Team();
            team.setName("Team 3");
            team.setShortName("team3");
            team.setExercise(exercise);
            team.setStudents(Set.of(student1));
            teamRepository.save(team);

            String teamRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-team3";

            // Team member (student1) starts the exercise via REST API (creates repo)
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);

            // Now set due date to the past (re-fetch exercise to avoid Hibernate orphan removal of the new participation)
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            exercise = programmingExerciseRepository.findByIdElseThrow(exercise.getId());
            exercise.setDueDate(ZonedDateTime.now().minusMinutes(1));
            programmingExerciseRepository.save(exercise);

            // Team member should be able to fetch but NOT push after due date
            try (Git git = cloneRepository(student1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), projectKey, teamRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, teamRepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(student1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), projectKey, teamRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, teamRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, teamRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, teamRepoSlug);
                commitFile(git, "instructor-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, teamRepoSlug);
            }
        }
    }

    @Nested
    class AssignmentRepositoryTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teachingAssistantAssignmentRepository() throws Exception {
            // Create exercise via REST API
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-ta-assignment");
            String projectKey = exercise.getProjectKey();

            // TA starts the exercise via REST API (creates repo)
            userUtilService.changeUser(TEST_PREFIX + "tutor1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);

            String taRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + tutor1.getLogin();

            // Students should NOT be able to access TA's assignment repository
            try (Git git = cloneRepository(tutor1.getLogin(), projectKey, taRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, taRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, taRepoSlug);
            }

            // TA (owner) should be able to fetch and push to their personal repository
            try (Git git = cloneRepository(tutor1.getLogin(), projectKey, taRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, taRepoSlug);
                commitFile(git, "ta-work.txt");
                testPushSuccessful(git, tutor1.getLogin(), projectKey, taRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, taRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, taRepoSlug);
                commitFile(git, "instructor-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, taRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_instructorAssignmentRepository() throws Exception {
            // Create exercise via REST API
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-instructor-assignment");
            String projectKey = exercise.getProjectKey();

            // Instructor starts the exercise via REST API (creates repo)
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);

            String instructorRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + instructor1.getLogin();

            // Students should NOT be able to access instructor's assignment repository
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, instructorRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, instructorRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, instructorRepoSlug);
            }

            // TAs should be able to fetch but NOT push to instructor's repository
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, instructorRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, instructorRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, instructorRepoSlug);
            }

            // Instructor (owner) should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, instructorRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, instructorRepoSlug);
                commitFile(git, "instructor-work.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, instructorRepoSlug);
            }
        }
    }

    @Nested
    class PracticeRepositoryTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_studentPracticeRepository() throws Exception {
            // Create exercise with due date in the past (practice repos are allowed after due date)
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-student-practice");
            exercise.setDueDate(ZonedDateTime.now().minusMinutes(1));
            programmingExerciseRepository.save(exercise);

            String projectKey = exercise.getProjectKey();

            // Create practice participation for student1 via REST API
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            StudentParticipationDTO practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);
            assertThat(practiceParticipation.testRun()).isTrue();

            String practiceRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-practice-" + student1.getLogin();

            // Mock Docker for additional builds
            mockDockerClientForStudentBuild();

            // Student1 (owner) should be able to fetch and push to their practice repository
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), projectKey, practiceRepoSlug);
                commitFile(git, "practice-work.txt");
                testPushSuccessful(git, student1.getLogin(), projectKey, practiceRepoSlug);
            }

            // Student2 should NOT be able to access student1's practice repository
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchReturnsForbidden(git, student2.getLogin(), projectKey, practiceRepoSlug);
                testPushReturnsForbidden(git, student2.getLogin(), projectKey, practiceRepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), projectKey, practiceRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, practiceRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
                commitFile(git, "instructor-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teamExercisePracticeRepository_belongsToTheStudentNotToTheTeam() throws Exception {
            ProgrammingExercise exercise = createTeamProgrammingExerciseOpenForPractice("test-team-practice", "practiceteam1");
            String projectKey = exercise.getProjectKey();

            // student1 practices on their own, although they belong to a team
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            StudentParticipationDTO practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);
            assertThat(practiceParticipation.testRun()).isTrue();
            assertThat(practiceParticipation.team()).isNull();

            String practiceRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-practice-" + student1.getLogin();
            mockDockerClientForStudentBuild();

            // student1 (owner) can fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), projectKey, practiceRepoSlug);
                commitFile(git, "team-practice-work.txt");
                testPushSuccessful(git, student1.getLogin(), projectKey, practiceRepoSlug);
            }

            // the teammate student2 has no access to the individual practice repository
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchReturnsForbidden(git, student2.getLogin(), projectKey, practiceRepoSlug);
                testPushReturnsForbidden(git, student2.getLogin(), projectKey, practiceRepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), projectKey, practiceRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, practiceRepoSlug);
            }

            // instructors can fetch and push
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
                commitFile(git, "instructor-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teachingAssistantPracticeRepository() throws Exception {
            // Create exercise with due date in the past
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-ta-practice");
            exercise.setDueDate(ZonedDateTime.now().minusMinutes(1));
            programmingExerciseRepository.save(exercise);

            String projectKey = exercise.getProjectKey();

            // Create practice participation for tutor1 via REST API
            userUtilService.changeUser(TEST_PREFIX + "tutor1");
            mockDockerClientForStudentBuild();
            StudentParticipationDTO practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);
            assertThat(practiceParticipation.testRun()).isTrue();

            String practiceRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-practice-" + tutor1.getLogin();

            // Mock Docker for additional builds
            mockDockerClientForStudentBuild();

            // Students should NOT be able to access TA's practice repository
            try (Git git = cloneRepository(tutor1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, practiceRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, practiceRepoSlug);
            }

            // TA (owner) should be able to fetch and push
            try (Git git = cloneRepository(tutor1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), projectKey, practiceRepoSlug);
                commitFile(git, "ta-practice-work.txt");
                testPushSuccessful(git, tutor1.getLogin(), projectKey, practiceRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(tutor1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
                commitFile(git, "instructor-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_instructorPracticeRepository() throws Exception {
            // Create exercise with due date in the past
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-instructor-practice");
            exercise.setDueDate(ZonedDateTime.now().minusMinutes(1));
            programmingExerciseRepository.save(exercise);

            String projectKey = exercise.getProjectKey();

            // Create practice participation for instructor1 via REST API
            // Note: instructor1 is already the current user from @WithMockUser
            mockDockerClientForStudentBuild();
            StudentParticipationDTO practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);
            assertThat(practiceParticipation.testRun()).isTrue();

            String practiceRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-practice-" + instructor1.getLogin();

            // Mock Docker for additional builds
            mockDockerClientForStudentBuild();

            // Students should NOT be able to access instructor's practice repository
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), projectKey, practiceRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, practiceRepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), projectKey, practiceRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), projectKey, practiceRepoSlug);
            }

            // Instructor (owner) should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
                commitFile(git, "instructor-practice-work.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
            }
        }
    }

    @Nested
    class CourseEndTests {

        private void setCourseEnd(ZonedDateTime end) {
            course.setEndDate(end);
            course = courseRepository.save(course);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testPushToInstructorRepositories_afterCourseEnd_isForbiddenButReadingWorks() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-course-end-staff");
            String projectKey = exercise.getProjectKey();
            String prefix = projectKey.toLowerCase(Locale.ROOT);
            List<String> slugs = List.of(prefix + "-exercise", prefix + "-solution", prefix + "-tests");

            setCourseEnd(ZonedDateTime.now().minusMinutes(1));

            for (String slug : slugs) {
                try (Git git = cloneRepository(instructor1.getLogin(), projectKey, slug)) {
                    testFetchSuccessful(git, tutor1.getLogin(), projectKey, slug);
                    testFetchSuccessful(git, instructor1.getLogin(), projectKey, slug);
                    commitFile(git, "after-course-end.txt");
                    testPushReturnsForbidden(git, editor1.getLogin(), projectKey, slug);
                    testPushReturnsForbidden(git, instructor1.getLogin(), projectKey, slug);
                }
            }

            // Extending the course end opens the repositories again, nothing else has to be done
            setCourseEnd(ZonedDateTime.now().plusDays(1));
            for (String slug : slugs) {
                try (Git git = cloneRepository(instructor1.getLogin(), projectKey, slug)) {
                    commitFile(git, "after-extension.txt");
                    testPushSuccessful(git, instructor1.getLogin(), projectKey, slug);
                }
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testPushToAuxiliaryRepository_afterCourseEnd_isForbidden() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseWithAuxRepoViaApi();
            String projectKey = exercise.getProjectKey();
            AuxiliaryRepository auxRepo = exercise.getAuxiliaryRepositories().iterator().next();
            String auxRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + auxRepo.getName().toLowerCase(Locale.ROOT);

            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, auxRepoSlug)) {
                commitFile(git, "initial-aux.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, auxRepoSlug);
            }

            setCourseEnd(ZonedDateTime.now().minusMinutes(1));

            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, auxRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), projectKey, auxRepoSlug);
                commitFile(git, "after-course-end.txt");
                testPushReturnsForbidden(git, instructor1.getLogin(), projectKey, auxRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testPushToPracticeRepository_afterCourseEnd_isForbiddenForEveryone() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-course-end-practice");
            exercise.setDueDate(ZonedDateTime.now().minusMinutes(1));
            programmingExerciseRepository.save(exercise);
            String projectKey = exercise.getProjectKey();

            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            StudentParticipationDTO practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);
            assertThat(practiceParticipation.testRun()).isTrue();
            String practiceRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-practice-" + student1.getLogin();
            mockDockerClientForStudentBuild();

            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                commitFile(git, "before-course-end.txt");
                testPushSuccessful(git, student1.getLogin(), projectKey, practiceRepoSlug);
            }

            setCourseEnd(ZonedDateTime.now().minusMinutes(1));

            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), projectKey, practiceRepoSlug);
                commitFile(git, "after-course-end.txt");
                testPushReturnsForbidden(git, student1.getLogin(), projectKey, practiceRepoSlug);
                testPushReturnsForbidden(git, instructor1.getLogin(), projectKey, practiceRepoSlug);
            }

            setCourseEnd(ZonedDateTime.now().plusDays(1));
            mockDockerClientForStudentBuild();
            try (Git git = cloneRepository(student1.getLogin(), projectKey, practiceRepoSlug)) {
                commitFile(git, "after-extension.txt");
                testPushSuccessful(git, student1.getLogin(), projectKey, practiceRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testPushToGradedRepository_afterCourseEnd_isNotAffectedByTheCourseEnd() throws Exception {
            // A graded repository closes at its own deadline, the course end only matters for practice and instructor repositories
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-course-end-graded");
            String projectKey = exercise.getProjectKey();

            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);
            String gradedRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();
            mockDockerClientForStudentBuild();

            setCourseEnd(ZonedDateTime.now().minusMinutes(1));

            try (Git git = cloneRepository(student1.getLogin(), projectKey, gradedRepoSlug)) {
                commitFile(git, "graded-work.txt");
                testPushSuccessful(git, student1.getLogin(), projectKey, gradedRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStartPracticeMode_afterCourseEnd_isForbidden() throws Exception {
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-course-end-start-practice");
            exercise.setDueDate(ZonedDateTime.now().minusMinutes(1));
            programmingExerciseRepository.save(exercise);
            setCourseEnd(ZonedDateTime.now().minusMinutes(1));

            userUtilService.changeUser(TEST_PREFIX + "student1");
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null, StudentParticipationDTO.class, HttpStatus.FORBIDDEN);

            setCourseEnd(ZonedDateTime.now().plusDays(1));
            mockDockerClientForStudentBuild();
            var practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);

            // resuming the practice participation is closed with the course as well
            setCourseEnd(ZonedDateTime.now().minusMinutes(1));
            String resumePath = "/api/exercise/exercises/" + exercise.getId() + "/participations/" + practiceParticipation.id() + "/resume-programming-participation";
            request.put(resumePath, null, HttpStatus.FORBIDDEN);

            setCourseEnd(ZonedDateTime.now().plusDays(1));
            request.put(resumePath, null, HttpStatus.OK);
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class ArchivedRepositoryTests {

        private Path pathOf(String projectKey, String slug) {
            return localVCBasePath.resolve(projectKey.toUpperCase(Locale.ROOT)).resolve(slug + ".git");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testArchivedRepository_isServedFromTheArchiveAndRefusesPushes() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-archived-git");
            String projectKey = exercise.getProjectKey();
            String testsSlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";
            Path repositoryPath = pathOf(projectKey, testsSlug);

            try (Git live = cloneRepository(instructor1.getLogin(), projectKey, testsSlug)) {
                String head = live.getRepository().resolve("HEAD").name();
                assertThat(RepositoryArchive.archive(repositoryPath)).isTrue();
                assertThat(repositoryPath).doesNotExist();

                // Everybody who may read still clones and fetches, from the archive
                try (Git cloned = cloneRepository(instructor1.getLogin(), projectKey, testsSlug)) {
                    assertThat(cloned.getRepository().resolve("HEAD").name()).isEqualTo(head);
                }
                testFetchSuccessful(live, tutor1.getLogin(), projectKey, testsSlug);

                // Nobody pushes, not even an instructor
                commitFile(live, "after-archiving.txt");
                testPushReturnsForbidden(live, instructor1.getLogin(), projectKey, testsSlug);
                assertThat(repositoryPath).doesNotExist();
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testArchivedRepository_isOpenedByTheServerForReadingAndCheckouts() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-archived-reader");
            String projectKey = exercise.getProjectKey();
            String testsSlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";
            Path repositoryPath = pathOf(projectKey, testsSlug);
            var repositoryUri = new LocalVCRepositoryUri(localVCBaseUri, projectKey.toUpperCase(Locale.ROOT), testsSlug);
            String liveHead = bareGitRepositoryServiceSpy.getLastCommitHash(repositoryUri);
            int commitCount = bareGitRepositoryServiceSpy.getCommitInfos(repositoryUri).size();
            assertThat(RepositoryArchive.archive(repositoryPath)).isTrue();

            assertThat(bareGitRepositoryServiceSpy.getLastCommitHash(repositoryUri)).isEqualTo(liveHead);
            assertThat(bareGitRepositoryServiceSpy.getCommitInfos(repositoryUri)).hasSize(commitCount);
            try (var reader = bareGitRepositoryServiceSpy.getBareRepository(repositoryUri, false)) {
                assertThat(reader.resolve("HEAD").name()).isEqualTo(liveHead);
                Path extracted = reader.getDirectory().toPath();
                assertThat(extracted).isDirectory();
                reader.close();
                assertThat(extracted).doesNotExist();
            }
            // Writing is refused
            assertThatThrownBy(() -> bareGitRepositoryServiceSpy.getBareRepository(repositoryUri, true)).hasMessageContaining("bare repository");
            // A checkout reads from the archive and does not keep pointing at the directory that was extracted for it
            try (var checkout = gitServiceSpy.getOrCheckoutRepository(repositoryUri, false, false)) {
                assertThat(checkout.resolve("HEAD").name()).isEqualTo(liveHead);
                assertThat(Path.of(URI.create(checkout.getConfig().getString("remote", "origin", "url")))).isEqualTo(repositoryPath.toAbsolutePath().normalize());
            }
            // Reading it again with a pull finds the working copy and has nothing to pull from, because the directory is gone
            try (var checkout = gitServiceSpy.getOrCheckoutRepository(repositoryUri, true, false)) {
                assertThat(checkout.resolve("HEAD").name()).isEqualTo(liveHead);
            }
            // Discarding local changes resets to the head of the archive without fetching from the directory that is gone
            Path trackedFile;
            byte[] archivedContent;
            try (var checkout = gitServiceSpy.getOrCheckoutRepository(repositoryUri, false, false); var files = Files.list(checkout.getLocalPath())) {
                trackedFile = files.filter(Files::isRegularFile).findFirst().orElseThrow();
                archivedContent = Files.readAllBytes(trackedFile);
                FileUtils.writeStringToFile(trackedFile.toFile(), "an edit that was never committed", StandardCharsets.UTF_8);
            }
            try (var checkout = gitServiceSpy.getOrCheckoutRepositoryDiscardingLocalChanges(repositoryUri, false)) {
                assertThat(checkout.resolve("HEAD").name()).isEqualTo(liveHead);
                assertThat(trackedFile).hasBinaryContent(archivedContent);
            }
            // The content of an archived repository cannot be replaced, and the replacement is not even started in the working copy
            var replaced = new AtomicBoolean();
            assertThatThrownBy(() -> gitServiceSpy.replaceWorkingCopyContent(repositoryUri, _ -> replaced.set(true))).isInstanceOf(AccessForbiddenException.class);
            assertThat(replaced).isFalse();
            assertThat(repositoryPath.getParent().toFile().list((_, name) -> name.contains(".staging-"))).isEmpty();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testArchivedRepository_resetBringsAnOlderCheckoutToTheHeadOfTheArchive() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-archived-stale-checkout");
            String projectKey = exercise.getProjectKey();
            String testsSlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";
            Path repositoryPath = pathOf(projectKey, testsSlug);
            var repositoryUri = new LocalVCRepositoryUri(localVCBaseUri, projectKey.toUpperCase(Locale.ROOT), testsSlug);

            // The server checks the repository out, then a commit is pushed that the checkout never fetches, and the repository is archived
            String checkedOutHead;
            try (var checkout = gitServiceSpy.getOrCheckoutRepository(repositoryUri, false, false)) {
                checkedOutHead = checkout.resolve("HEAD").name();
            }
            String pushedHead;
            try (Git client = cloneRepository(instructor1.getLogin(), projectKey, testsSlug)) {
                commitFile(client, "pushed-before-archiving.txt");
                testPushSuccessful(client, instructor1.getLogin(), projectKey, testsSlug);
                pushedHead = client.getRepository().resolve("HEAD").name();
            }
            assertThat(pushedHead).isNotEqualTo(checkedOutHead);
            assertThat(RepositoryArchive.archive(repositoryPath)).isTrue();

            try (var checkout = gitServiceSpy.getOrCheckoutRepositoryDiscardingLocalChanges(repositoryUri, false)) {
                assertThat(checkout.resolve("HEAD").name()).isEqualTo(pushedHead);
                assertThat(checkout.getLocalPath().resolve("pushed-before-archiving.txt")).exists();
            }
            assertThat(repositoryPath.getParent().toFile().list((_, name) -> name.contains(".staging-"))).isEmpty();
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class ArchiveScheduleTests {

        private Path pathOf(String projectKey, String slug) {
            return localVCBasePath.resolve(projectKey.toUpperCase(Locale.ROOT)).resolve(slug + ".git");
        }

        private RepositoryArchiveScheduleService schedule(boolean dryRun) {
            return new RepositoryArchiveScheduleService(programmingExerciseRepository, programmingExerciseStudentParticipationRepository, localVCBasePath, Duration.ofDays(30),
                    Duration.ofHours(1), dryRun);
        }

        private void setDates(ProgrammingExercise exercise, ZonedDateTime dueDate, ZonedDateTime courseEnd) {
            // Reloaded, because saving the stale exercise would delete the participations created since
            var reloaded = programmingExerciseRepository.findById(exercise.getId()).orElseThrow();
            reloaded.setDueDate(dueDate);
            programmingExerciseRepository.save(reloaded);
            course.setEndDate(courseEnd);
            course = courseRepository.save(course);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testNightlyJob_archivesTheRepositoriesOfAnEndedCourseAndKeepsTheOthers() throws Exception {
            ProgrammingExercise ended = createProgrammingExerciseViaApi("test-archive-ended");
            String endedKey = ended.getProjectKey();
            String prefix = endedKey.toLowerCase(Locale.ROOT);

            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + ended.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);
            String gradedSlug = prefix + "-" + student1.getLogin();

            setDates(ended, null, ZonedDateTime.now().minusDays(60));

            schedule(false).archiveIdleRepositories();

            for (String slug : List.of(prefix + "-exercise", prefix + "-solution", prefix + "-tests", gradedSlug)) {
                assertThat(RepositoryArchive.isArchived(pathOf(endedKey, slug))).as(slug).isTrue();
            }
            // Idempotent: a second run changes nothing
            schedule(false).archiveIdleRepositories();
            assertThat(RepositoryArchive.isArchived(pathOf(endedKey, prefix + "-tests"))).isTrue();
            assertThat(pathOf(endedKey, prefix + "-tests").getParent().toFile().list((_, name) -> name.contains(".staging-"))).isEmpty();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testNightlyJob_doesNothingBeforeTheMarginHasPassedAndInADryRun() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-archive-margin");
            String projectKey = exercise.getProjectKey();
            String testsSlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";

            setDates(exercise, null, ZonedDateTime.now().minusDays(10));
            schedule(false).archiveIdleRepositories();
            assertThat(pathOf(projectKey, testsSlug)).isDirectory();

            setDates(exercise, null, ZonedDateTime.now().minusDays(60));
            schedule(true).archiveIdleRepositories();
            assertThat(pathOf(projectKey, testsSlug)).isDirectory();
            assertThat(RepositoryArchive.zipPath(pathOf(projectKey, testsSlug))).doesNotExist();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testNightlyJob_archivesAGradedRepositoryAfterItsDueDateWhileTheCourseRuns() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-archive-due");
            String projectKey = exercise.getProjectKey();
            String prefix = projectKey.toLowerCase(Locale.ROOT);

            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);
            String gradedSlug = prefix + "-" + student1.getLogin();

            setDates(exercise, ZonedDateTime.now().minusDays(40), ZonedDateTime.now().plusDays(100));
            schedule(false).archiveIdleRepositories();

            assertThat(RepositoryArchive.isArchived(pathOf(projectKey, gradedSlug))).isTrue();
            // The template, solution and tests repositories stay live until the course ends
            assertThat(pathOf(projectKey, prefix + "-tests")).isDirectory();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testNightlyJob_removesOnlyStaleTemporaryDirectoriesAndNotInADryRun() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-archive-staging");
            String projectKey = exercise.getProjectKey();
            Path tests = pathOf(projectKey, projectKey.toLowerCase(Locale.ROOT) + "-tests");
            setDates(exercise, null, ZonedDateTime.now().minusDays(60));

            Path stale = Files.createDirectory(tests.resolveSibling(tests.getFileName() + ".staging-" + UUID.randomUUID()));
            Path fresh = Files.createDirectory(tests.resolveSibling(tests.getFileName() + ".staging-" + UUID.randomUUID()));
            Files.setLastModifiedTime(stale, FileTime.from(Instant.now().minus(Duration.ofDays(3))));

            schedule(true).archiveIdleRepositories();
            assertThat(stale).isDirectory();

            schedule(false).archiveIdleRepositories();
            assertThat(stale).doesNotExist();
            assertThat(fresh).isDirectory();
            assertThat(RepositoryArchive.isArchived(tests)).isTrue();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testNightlyJob_repairsARepositoryThatHasBothDirectoryAndArchive() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-archive-repair");
            String projectKey = exercise.getProjectKey();
            Path tests = pathOf(projectKey, projectKey.toLowerCase(Locale.ROOT) + "-tests");
            setDates(exercise, null, ZonedDateTime.now().minusDays(60));

            // An interrupted archiving: the archive is published, the directory is not deleted yet
            assertThat(RepositoryArchive.archive(tests)).isTrue();
            Path backup = tests.resolveSibling("tests-backup.zip");
            FileUtils.copyFile(RepositoryArchive.zipPath(tests).toFile(), backup.toFile());
            RepositoryArchive.reopen(tests);
            FileUtils.copyFile(backup.toFile(), RepositoryArchive.zipPath(tests).toFile());
            FileUtils.deleteQuietly(backup.toFile());
            assertThat(tests).isDirectory();

            schedule(false).archiveIdleRepositories();

            assertThat(RepositoryArchive.isArchived(tests)).isTrue();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testNightlyJob_keepsAPushOfAnArchivingThatStoppedAfterTheDirectoryWasMovedAway() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-archive-recover");
            String projectKey = exercise.getProjectKey();
            Path tests = pathOf(projectKey, projectKey.toLowerCase(Locale.ROOT) + "-tests");
            setDates(exercise, null, ZonedDateTime.now().minusDays(60));

            // The archive is published, a push finished after it was compared, and the server stopped right after it moved the directory away
            assertThat(RepositoryArchive.archive(tests)).isTrue();
            Path backup = tests.resolveSibling("tests-backup.zip");
            FileUtils.copyFile(RepositoryArchive.zipPath(tests).toFile(), backup.toFile());
            RepositoryArchive.reopen(tests);
            FileUtils.copyFile(backup.toFile(), RepositoryArchive.zipPath(tests).toFile());
            FileUtils.deleteQuietly(backup.toFile());
            try (Git git = Git.open(tests.toFile())) {
                var update = git.getRepository().updateRef("refs/heads/pushed");
                update.setNewObjectId(git.getRepository().resolve("HEAD"));
                update.update();
            }
            Path unverified = tests.resolveSibling(tests.getFileName() + ".unverified-" + UUID.randomUUID());
            FileUtils.moveDirectory(tests.toFile(), unverified.toFile());

            schedule(false).archiveIdleRepositories();

            assertThat(unverified).doesNotExist();
            try (var repository = RepositoryArchive.open(tests)) {
                assertThat(repository.exactRef("refs/heads/pushed")).isNotNull();
            }
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class ReopenArchivedRepositoriesTests {

        private Path pathOf(String projectKey, String slug) {
            return localVCBasePath.resolve(projectKey.toUpperCase(Locale.ROOT)).resolve(slug + ".git");
        }

        private int reopen(String url, Object body, HttpStatus status) throws Exception {
            var result = request.postWithResponseBody(url, body, ReopenResultDTO.class, status);
            return result == null ? -1 : result.repositories();
        }

        private void archiveAll(String projectKey, List<String> slugs) throws Exception {
            for (String slug : slugs) {
                assertThat(RepositoryArchive.archive(pathOf(projectKey, slug))).as(slug).isTrue();
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testReopenForCourseEnd_reopensOnlyWhatTheNewDateLeavesArchived() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-course");
            String projectKey = exercise.getProjectKey();
            String prefix = projectKey.toLowerCase(Locale.ROOT);
            List<String> slugs = List.of(prefix + "-exercise", prefix + "-solution", prefix + "-tests");
            course.setEndDate(ZonedDateTime.now().minusDays(100));
            course = courseRepository.save(course);
            archiveAll(projectKey, slugs);
            String url = "/api/programming/courses/" + course.getId() + "/repository-archive/reopen";

            // Another date that is far enough in the past leaves everything archived
            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().minusDays(50), false), HttpStatus.OK)).isZero();
            slugs.forEach(slug -> assertThat(RepositoryArchive.isArchived(pathOf(projectKey, slug))).isTrue());

            // A dry run counts and changes nothing
            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().plusDays(1), true), HttpStatus.OK)).isEqualTo(3);
            slugs.forEach(slug -> assertThat(RepositoryArchive.isArchived(pathOf(projectKey, slug))).isTrue());

            // Within the margin after the new date the repositories are live again, and so are the ones that are called again
            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().minusDays(10), false), HttpStatus.OK)).isEqualTo(3);
            slugs.forEach(slug -> assertThat(pathOf(projectKey, slug)).isDirectory());
            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().minusDays(10), false), HttpStatus.OK)).isZero();

            // They accept pushes again as soon as the course end allows it
            course.setEndDate(ZonedDateTime.now().plusDays(1));
            course = courseRepository.save(course);
            try (Git git = cloneRepository(instructor1.getLogin(), projectKey, prefix + "-tests")) {
                commitFile(git, "after-reopen.txt");
                testPushSuccessful(git, instructor1.getLogin(), projectKey, prefix + "-tests");
                // The reopened repository has the commit, a push that is refused does not always throw
                var testsUri = new LocalVCRepositoryUri(localVCBaseUri, projectKey.toUpperCase(Locale.ROOT), prefix + "-tests");
                assertThat(bareGitRepositoryServiceSpy.getLastCommitHash(testsUri)).isEqualTo(git.getRepository().resolve("HEAD").name());
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testReopenForCourseEnd_countsAndRestoresAnArchiveWithALeftoverDirectory() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-leftover");
            String projectKey = exercise.getProjectKey();
            String prefix = projectKey.toLowerCase(Locale.ROOT);
            Path tests = pathOf(projectKey, prefix + "-tests");
            course.setEndDate(ZonedDateTime.now().minusDays(100));
            course = courseRepository.save(course);
            archiveAll(projectKey, List.of(prefix + "-tests"));
            // What a push leaves behind that fails because the repository was archived while it was running
            Files.createDirectories(tests.resolve("refs/heads"));
            String url = "/api/programming/courses/" + course.getId() + "/repository-archive/reopen";

            // The dry run counts the repository and leaves the folder as it is
            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().plusDays(1), true), HttpStatus.OK)).isEqualTo(1);
            assertThat(tests.resolve("refs/heads")).isDirectory();
            assertThat(tests.resolve("HEAD")).doesNotExist();

            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().plusDays(1), false), HttpStatus.OK)).isEqualTo(1);
            assertThat(tests.resolve("HEAD")).isRegularFile();
            assertThat(RepositoryArchive.zipPath(tests)).doesNotExist();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testReopenForExerciseDueDate_reopensTheGradedRepositories() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-due");
            String projectKey = exercise.getProjectKey();
            String prefix = projectKey.toLowerCase(Locale.ROOT);
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);
            String gradedSlug = prefix + "-" + student1.getLogin();
            var reloaded = programmingExerciseRepository.findById(exercise.getId()).orElseThrow();
            reloaded.setDueDate(ZonedDateTime.now().minusDays(60));
            programmingExerciseRepository.save(reloaded);
            course.setEndDate(ZonedDateTime.now().minusDays(100));
            course = courseRepository.save(course);
            archiveAll(projectKey, List.of(gradedSlug, prefix + "-tests"));
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            String url = "/api/programming/programming-exercises/" + exercise.getId() + "/repository-archive/reopen";

            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().minusDays(50), false), HttpStatus.OK)).isZero();
            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().plusDays(2), false), HttpStatus.OK)).isEqualTo(1);

            assertThat(pathOf(projectKey, gradedSlug)).isDirectory();
            // The tests repository follows the course end and not the due date of the exercise
            assertThat(RepositoryArchive.isArchived(pathOf(projectKey, prefix + "-tests"))).isTrue();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testSavingTheTimeline_reopensTheGradedRepositoriesWithoutAReopenRequest() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-timeline");
            String projectKey = exercise.getProjectKey();
            String prefix = projectKey.toLowerCase(Locale.ROOT);
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);
            String gradedSlug = prefix + "-" + student1.getLogin();
            var reloaded = programmingExerciseRepository.findById(exercise.getId()).orElseThrow();
            reloaded.setDueDate(ZonedDateTime.now().minusDays(60));
            reloaded = programmingExerciseRepository.save(reloaded);
            course.setEndDate(ZonedDateTime.now().minusDays(100));
            course = courseRepository.save(course);
            archiveAll(projectKey, List.of(gradedSlug, prefix + "-tests"));
            userUtilService.changeUser(TEST_PREFIX + "instructor1");

            // This is what saving the dates of several exercises at once sends, and what a variant group runs for each of its programming exercises
            var timeline = new ProgrammingExerciseTimelineUpdateDTO(exercise.getId(), reloaded.getReleaseDate(), reloaded.getStartDate(), ZonedDateTime.now().plusDays(2),
                    reloaded.getAssessmentType(), null, null, null);
            request.put("/api/programming/programming-exercises/timeline", timeline, HttpStatus.OK);

            assertThat(pathOf(projectKey, gradedSlug)).isDirectory();
            assertThat(RepositoryArchive.zipPath(pathOf(projectKey, gradedSlug))).doesNotExist();
            // The tests repository follows the course end and not the due date of the exercise
            assertThat(RepositoryArchive.isArchived(pathOf(projectKey, prefix + "-tests"))).isTrue();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testReopenForExerciseDueDate_ignoresIndividualDueDatesThatTheSaveRemoves() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-due-individual");
            String projectKey = exercise.getProjectKey();
            String prefix = projectKey.toLowerCase(Locale.ROOT);
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            var participation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class,
                    HttpStatus.CREATED);
            String gradedSlug = prefix + "-" + student1.getLogin();
            var reloaded = programmingExerciseRepository.findById(exercise.getId()).orElseThrow();
            reloaded.setDueDate(ZonedDateTime.now().minusDays(90));
            programmingExerciseRepository.save(reloaded);
            // An extension that is long over as well
            var graded = programmingExerciseStudentParticipationRepository.findById(participation.id()).orElseThrow();
            graded.setIndividualDueDate(ZonedDateTime.now().minusDays(60));
            programmingExerciseStudentParticipationRepository.save(graded);
            archiveAll(projectKey, List.of(gradedSlug));
            userUtilService.changeUser(TEST_PREFIX + "instructor1");

            // Saving the new due date removes the extension, so the student inherits it and the repository has to be writable
            String url = "/api/programming/programming-exercises/" + exercise.getId() + "/repository-archive/reopen";
            assertThat(reopen(url, new ReopenDateChangeDTO(ZonedDateTime.now().plusDays(2), false), HttpStatus.OK)).isEqualTo(1);
            assertThat(pathOf(projectKey, gradedSlug)).isDirectory();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testReopenForIndividualDueDates_rejectsAMissingEntry() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-null-entry");
            var changes = new ReopenIndividualDueDatesDTO(Collections.singletonList(null), true);
            reopen("/api/programming/programming-exercises/" + exercise.getId() + "/repository-archive/reopen-individual", changes, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testReopenForIndividualDueDates_reopensTheRepositoryOfThatStudentOnly() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-individual");
            String projectKey = exercise.getProjectKey();
            String prefix = projectKey.toLowerCase(Locale.ROOT);
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            var participation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class,
                    HttpStatus.CREATED);
            String gradedSlug = prefix + "-" + student1.getLogin();
            // A second student, whose repository must stay archived
            userUtilService.changeUser(TEST_PREFIX + "student2");
            mockDockerClientForStudentBuild();
            request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class, HttpStatus.CREATED);
            String otherGradedSlug = prefix + "-" + student2.getLogin();
            var reloaded = programmingExerciseRepository.findById(exercise.getId()).orElseThrow();
            reloaded.setDueDate(ZonedDateTime.now().minusDays(60));
            programmingExerciseRepository.save(reloaded);
            archiveAll(projectKey, List.of(gradedSlug, otherGradedSlug));
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            String url = "/api/programming/programming-exercises/" + exercise.getId() + "/repository-archive/reopen-individual";

            var other = new ReopenIndividualDueDatesDTO(List.of(new ReopenIndividualDueDateDTO(participation.id() + 1000, ZonedDateTime.now())), false);
            assertThat(reopen(url, other, HttpStatus.OK)).isZero();
            var changes = new ReopenIndividualDueDatesDTO(List.of(new ReopenIndividualDueDateDTO(participation.id(), ZonedDateTime.now().plusDays(2))), false);
            assertThat(reopen(url, changes, HttpStatus.OK)).isEqualTo(1);
            assertThat(pathOf(projectKey, gradedSlug)).isDirectory();
            assertThat(RepositoryArchive.isArchived(pathOf(projectKey, otherGradedSlug))).isTrue();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testReopen_isOnlyAllowedForInstructors() throws Exception {
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-forbidden");
            userUtilService.changeUser(TEST_PREFIX + "student1");
            var change = new ReopenDateChangeDTO(ZonedDateTime.now().plusDays(1), true);

            reopen("/api/programming/courses/" + course.getId() + "/repository-archive/reopen", change, HttpStatus.FORBIDDEN);
            reopen("/api/programming/programming-exercises/" + exercise.getId() + "/repository-archive/reopen", change, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "EDITOR")
        void testReopen_editorsMaySaveTheDueDateOfAnExerciseButNotTheCourseEnd() throws Exception {
            userUtilService.changeUser(TEST_PREFIX + "instructor1");
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-reopen-editor");
            userUtilService.changeUser(TEST_PREFIX + "editor1");
            var change = new ReopenDateChangeDTO(ZonedDateTime.now().plusDays(1), true);

            assertThat(reopen("/api/programming/programming-exercises/" + exercise.getId() + "/repository-archive/reopen", change, HttpStatus.OK)).isZero();
            reopen("/api/programming/courses/" + course.getId() + "/repository-archive/reopen", change, HttpStatus.FORBIDDEN);
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class ExamExerciseTests {

        private Exam exam;

        private ProgrammingExercise examProgrammingExercise;

        private StudentExam studentExam1;

        private String examProjectKey;

        /**
         * Creates an exam programming exercise via REST API which automatically creates template, solution, and tests repositories.
         */
        private ProgrammingExercise createExamProgrammingExerciseViaApi(ExerciseGroup exerciseGroup) throws Exception {
            // Mock Docker for the initial template and solution builds
            mockDockerClientForExerciseCreation();

            ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExerciseForExam(exerciseGroup);
            newExercise.setProjectType(ProjectType.PLAIN_GRADLE);
            newExercise.setAllowOfflineIde(true);

            return request.postWithResponseBody("/api/programming/programming-exercises/setup",
                    CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);
        }

        @BeforeEach
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void setupExam() throws Exception {
            // Enroll TEST_PREFIX users into the course via UCR (addEmptyCourse enrolls "" prefix users only)
            userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);

            // Create exam with exercise group
            exam = examUtilService.addExamWithExerciseGroup(course, true);
            ExerciseGroup exerciseGroup = exam.getExerciseGroups().getFirst();

            // Set exam dates for working time
            ZonedDateTime now = ZonedDateTime.now();
            exam.setStartDate(now.minusMinutes(30));
            exam.setEndDate(now.plusHours(1));
            exam.setWorkingTime(5400); // 1.5 hours in seconds
            examRepository.save(exam);

            // Create programming exercise for exam via REST API (creates template, solution, tests repos)
            examProgrammingExercise = createExamProgrammingExerciseViaApi(exerciseGroup);
            examProjectKey = examProgrammingExercise.getProjectKey();

            // Register students as ExamUsers (required for generate-student-exams)
            exam = examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, 2);

            // Reload exam with exercise groups and exercises to ensure everything is properly loaded
            exam = examRepository.findByIdWithExamUsersExerciseGroupsAndExercisesElseThrow(exam.getId());

            // Generate student exams using the service directly (avoids REST API validation issues)
            List<StudentExam> generatedExams = studentExamService.generateStudentExams(exam);

            // Find student exams for student1 and student2. Matched on the user id: a generated student exam carries an
            // id-only user, so its login is not populated.
            studentExam1 = generatedExams.stream().filter(se -> se.getUser().getId().equals(student1.getId())).findFirst().orElseThrow();
            StudentExam studentExam2 = generatedExams.stream().filter(se -> se.getUser().getId().equals(student2.getId())).findFirst().orElseThrow();

            // Set started date for the student exams (simulating that students have started the exam)
            studentExam1.setStartedAndStartDate(now.minusMinutes(30));
            studentExamRepository.save(studentExam1);
            studentExam2.setStartedAndStartDate(now.minusMinutes(30));
            studentExamRepository.save(studentExam2);

            // Start exercises to create student participation repositories and wait for completion
            ExamPrepareExercisesTestUtil.prepareExerciseStart(request, exam, course);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_examTemplateRepository() throws Exception {
            String templateRepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-exercise";

            // Students should NOT be able to fetch or push
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, templateRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), examProjectKey, templateRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), examProjectKey, templateRepoSlug);
            }

            // Tutors should be able to fetch but NOT push
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, templateRepoSlug)) {
                testFetchSuccessful(git, tutor1.getLogin(), examProjectKey, templateRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), examProjectKey, templateRepoSlug);
            }

            // Editors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, templateRepoSlug)) {
                testFetchSuccessful(git, editor1.getLogin(), examProjectKey, templateRepoSlug);
                commitFile(git, "editor-exam-file.txt");
                testPushSuccessful(git, editor1.getLogin(), examProjectKey, templateRepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, templateRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), examProjectKey, templateRepoSlug);
                commitFile(git, "instructor-exam-file.txt");
                testPushSuccessful(git, instructor1.getLogin(), examProjectKey, templateRepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_examStudentRepository_duringWorkingTime() throws Exception {
            // Participation was created in setup by start-exercises
            String student1RepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();

            // Mock Docker for CI execution
            mockDockerClientForStudentBuild();

            // Student1 should be able to fetch and push during exam working time
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), examProjectKey, student1RepoSlug);
                commitFile(git, "exam-answer.txt");
                testPushSuccessful(git, student1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Student2 should NOT be able to access student1's repository
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, student2.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student2.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
                commitFile(git, "instructor-exam-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_examStudentRepository_twoStudents() throws Exception {
            // Participations were created in setup by start-exercises
            String student1RepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();
            String student2RepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-" + student2.getLogin();

            // Mock Docker for CI execution
            mockDockerClientForStudentBuild();

            // Student1 can access their own exam repo
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), examProjectKey, student1RepoSlug);
                commitFile(git, "exam-work.txt");
                testPushSuccessful(git, student1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Student2 can access their own exam repo
            try (Git git = cloneRepository(student2.getLogin(), examProjectKey, student2RepoSlug)) {
                testFetchSuccessful(git, student2.getLogin(), examProjectKey, student2RepoSlug);
                commitFile(git, "exam-work.txt");
                testPushSuccessful(git, student2.getLogin(), examProjectKey, student2RepoSlug);
            }

            // Student1 cannot access student2's exam repo
            try (Git git = cloneRepository(student2.getLogin(), examProjectKey, student2RepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), examProjectKey, student2RepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), examProjectKey, student2RepoSlug);
            }

            // Student2 cannot access student1's exam repo
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, student2.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student2.getLogin(), examProjectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_examStudentRepository_afterExamEnd() throws Exception {
            // Set exam to ended
            exam.setEndDate(ZonedDateTime.now().minusMinutes(10));
            exam.setGracePeriod(0);
            examRepository.save(exam);

            // Update student exam
            studentExam1.setSubmitted(true);
            studentExamRepository.save(studentExam1);

            // Participation was created in setup by start-exercises
            String student1RepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();

            // Student1 should be able to fetch but NOT push after exam end
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Instructors should still be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
                commitFile(git, "instructor-exam-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_examStudentRepository_beforeExamStart() throws Exception {
            // Set exam to not yet started
            ZonedDateTime now = ZonedDateTime.now();
            exam.setStartDate(now.plusHours(1));
            exam.setEndDate(now.plusHours(2));
            examRepository.save(exam);

            // Update student exam to reflect the exam hasn't started
            studentExam1.setStartedAndStartDate(null);
            studentExamRepository.save(studentExam1);

            // Participation was created in setup by start-exercises
            String student1RepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();

            // Student1 should NOT be able to fetch or push before exam starts
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
                commitFile(git, "instructor-setup.txt");
                testPushSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_examStudentRepository_duringGracePeriod() throws Exception {
            // Set exam to be in grace period:
            // - Exam started 2 hours ago
            // - Exam official end time is 5 minutes ago (for students without extended time)
            // - Grace period is 10 minutes (so grace period ends in 5 minutes)
            // - Student has extended working time so their individual time is still ongoing
            //
            // For regular exams, individual end date = exam.startDate + workingTime
            // To have the individual end be 5 min from now: workingTime = 2h + 5min = 125min = 7500sec
            ZonedDateTime now = ZonedDateTime.now();
            exam.setStartDate(now.minusHours(2)); // Exam started 2 hours ago
            exam.setEndDate(now.minusMinutes(5)); // Official end was 5 minutes ago
            exam.setGracePeriod(600); // 10 minute grace period (grace period ends in 5 minutes)
            examRepository.save(exam);

            // Update student exam - student has extended working time
            // For regular exams: individualEndDate = exam.startDate + workingTime
            // exam.startDate = now - 2h, workingTime = 7500s (125 min)
            // So individualEndDate = (now - 2h) + 125min = now + 5min (still ongoing)
            studentExam1.setWorkingTime(7500); // 125 minutes (extends 5 minutes beyond now)
            studentExam1.setStartedAndStartDate(now.minusHours(2)); // Started when exam started
            studentExam1.setSubmitted(false);
            studentExamRepository.save(studentExam1);

            // Participation was created in setup by start-exercises
            String student1RepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();

            // Mock Docker for CI execution
            mockDockerClientForStudentBuild();

            // Student1 should be able to fetch and push while their individual working time is still ongoing
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), examProjectKey, student1RepoSlug);
                commitFile(git, "last-minute-answer.txt");
                testPushSuccessful(git, student1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Instructors should be able to fetch and push
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
                commitFile(git, "instructor-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_examStudentRepository_afterGracePeriodEnds() throws Exception {
            // Set exam and grace period to be ended
            ZonedDateTime now = ZonedDateTime.now();
            exam.setStartDate(now.minusHours(3));
            exam.setEndDate(now.minusMinutes(15)); // Exam ended 15 minutes ago
            exam.setGracePeriod(300); // 5 minute grace period (ended 10 minutes ago)
            examRepository.save(exam);

            // Update student exam - submitted
            studentExam1.setStartedAndStartDate(now.minusHours(2));
            studentExam1.setSubmitted(true);
            studentExamRepository.save(studentExam1);

            // Participation was created in setup by start-exercises
            String student1RepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-" + student1.getLogin();

            // Student1 should be able to fetch but NOT push after grace period ends
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, student1.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(student1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), examProjectKey, student1RepoSlug);
            }

            // Instructors should still be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, student1RepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
                commitFile(git, "instructor-final-feedback.txt");
                testPushSuccessful(git, instructor1.getLogin(), examProjectKey, student1RepoSlug);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_instructorExamTestRun() throws Exception {
            // Set exam to test exam mode with start date in the future
            ZonedDateTime now = ZonedDateTime.now();
            exam.setStartDate(now.plusHours(1));
            exam.setEndDate(now.plusHours(2));
            exam.setExamMode(ExamMode.PRACTICE);
            examRepository.save(exam);

            // Create an instructor exam test run, including its participation and repository.
            CreateTestRunDTO testRunConfiguration = new CreateTestRunDTO(exam.getId(), List.of(examProgrammingExercise.getId()), 3600);
            StudentExam instructorTestRunExam = request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/test-runs", testRunConfiguration,
                    StudentExam.class, HttpStatus.OK);

            // Start the test run via conduction endpoint.
            userUtilService.changeUser(instructor1.getLogin());
            request.get("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/test-runs/" + instructorTestRunExam.getId() + "/conduction", HttpStatus.OK,
                    StudentExam.class);

            // Wait for participation to be created
            await().until(
                    () -> programmingExerciseStudentParticipationRepository.findByExerciseIdAndStudentLogin(examProgrammingExercise.getId(), instructor1.getLogin()).isPresent());

            String instructorRepoSlug = examProjectKey.toLowerCase(Locale.ROOT) + "-" + instructor1.getLogin();

            // Mock Docker for build execution
            mockDockerClientForStudentBuild();

            // Students should NOT be able to access instructor's test run repository
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, instructorRepoSlug)) {
                testFetchReturnsForbidden(git, student1.getLogin(), examProjectKey, instructorRepoSlug);
                testPushReturnsForbidden(git, student1.getLogin(), examProjectKey, instructorRepoSlug);
            }

            // Tutors can neither fetch nor push: another student's repository is not readable for them once participants are anonymous (after the due date of a manually assessed
            // exercise, and in exams)
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, instructorRepoSlug)) {
                testFetchReturnsForbidden(git, tutor1.getLogin(), examProjectKey, instructorRepoSlug);
                testPushReturnsForbidden(git, tutor1.getLogin(), examProjectKey, instructorRepoSlug);
            }

            // Instructor (owner of test run) should be able to fetch and push
            try (Git git = cloneRepository(instructor1.getLogin(), examProjectKey, instructorRepoSlug)) {
                testFetchSuccessful(git, instructor1.getLogin(), examProjectKey, instructorRepoSlug);
                commitFile(git, "test-run-answer.txt");
                testPushSuccessful(git, instructor1.getLogin(), examProjectKey, instructorRepoSlug);
            }
        }
    }

    @Nested
    class ParticipationTokenTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teamExercise_withStudentGitToken() throws Exception {
            // Create team exercise via REST API
            mockDockerClientForExerciseCreation();
            ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);
            newExercise.setProjectType(ProjectType.PLAIN_GRADLE);
            newExercise.setAllowOfflineIde(true);
            newExercise.setChannelName("test-team-token");
            newExercise.setMode(ExerciseMode.TEAM);
            ProgrammingExercise exercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                    CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);

            String projectKey = exercise.getProjectKey();

            // Create team with student1 as member
            Team team = new Team();
            team.setName("TokenTeam");
            team.setShortName("tokenteam");
            team.setExercise(exercise);
            team.setStudents(Set.of(student1));
            teamRepository.save(team);

            String teamRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-tokenteam";

            // Team member (student1) starts the exercise via REST API
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            var participation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class,
                    HttpStatus.CREATED);

            // Create a participation VCS access token for student1
            localVCLocalCITestService.createStudentGitToken(student1, participation.id());
            var participationToken = localVCLocalCITestService.getStudentGitToken(student1, participation.id());
            String token = participationToken.getToken();

            // Disable LDAP fallback so success can only come from participation token auth
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            // Clone using the participation VCS token — exercises the team mode token auth path
            String tokenRepoUri = buildRepositoryUriWithToken(student1.getLogin(), token, projectKey, teamRepoSlug);
            Path clonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-team-token-clone-");
            clonedRepoPaths.add(clonePath);
            try (Git git = Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(tokenRepoUri).setDirectory(clonePath.toFile()).call()) {
                assertThat(git).isNotNull();

                // Verify fetch with the same token also works
                git.fetch().setRemote(tokenRepoUri).setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/origin/*")).call();

                // Verify push with the token works
                commitFile(git, "team-token-test-file.txt");
                var pushResults = git.push().setRemote(tokenRepoUri).call();
                var pushResult = pushResults.iterator().next();
                var remoteUpdate = pushResult.getRemoteUpdates().iterator().next();
                assertThat(remoteUpdate.getStatus()).as("Push with valid participation token should succeed").isEqualTo(RemoteRefUpdate.Status.OK);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teamExercisePracticeRepository_withStudentGitToken() throws Exception {
            ProgrammingExercise exercise = createTeamProgrammingExerciseOpenForPractice("test-team-practice-token", "practicetokenteam");
            String projectKey = exercise.getProjectKey();

            // student1 practices on their own, although they belong to a team
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            var practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);
            String practiceRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-practice-" + student1.getLogin();

            // the token of the practice participation is the one that authenticates for the practice repository, not the one of the team
            String token = localVCLocalCITestService.getStudentGitToken(student1, practiceParticipation.id()).getToken();

            // Disable LDAP fallback so success can only come from participation token auth
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            String tokenRepoUri = buildRepositoryUriWithToken(student1.getLogin(), token, projectKey, practiceRepoSlug);
            Path clonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-team-practice-token-clone-");
            clonedRepoPaths.add(clonePath);
            mockDockerClientForStudentBuild();
            try (Git git = Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(tokenRepoUri).setDirectory(clonePath.toFile()).call()) {
                assertThat(git).isNotNull();
                git.fetch().setRemote(tokenRepoUri).setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/origin/*")).call();

                commitFile(git, "team-practice-token-test-file.txt");
                var pushResults = git.push().setRemote(tokenRepoUri).call();
                var remoteUpdate = pushResults.iterator().next().getRemoteUpdates().iterator().next();
                assertThat(remoteUpdate.getStatus()).as("Push with the participation token of the practice participation should succeed").isEqualTo(RemoteRefUpdate.Status.OK);
            }
        }

        /**
         * The practice repository of a team exercise belongs to the student alone. The token of the team's graded participation, even of the same student, is scoped to the
         * team's repository and must not authenticate for the practice repository. Without the positive control in the same state, the rejection could also come from a
         * broken setup.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teamExercisePracticeRepository_tokenOfTheTeamParticipationIsRejected() throws Exception {
            ProgrammingExercise exercise = createTeamProgrammingExerciseOpenForPractice("test-team-prac-team-token", "practiceteamtoken");
            String projectKey = exercise.getProjectKey();
            Team team = teamRepository.findOneByExerciseIdAndUserId(exercise.getId(), student1.getId()).orElseThrow();
            var teamParticipation = participationUtilService.addTeamParticipationForProgrammingExercise(exercise, team);
            localVCLocalCITestService.createStudentGitToken(student1, teamParticipation.getId());
            String teamToken = localVCLocalCITestService.getStudentGitToken(student1, teamParticipation.getId()).getToken();

            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            var practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);
            String practiceRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-practice-" + student1.getLogin();
            String practiceToken = localVCLocalCITestService.getStudentGitToken(student1, practiceParticipation.id()).getToken();
            assertThat(teamToken).isNotEqualTo(practiceToken);

            // Disable LDAP fallback so success can only come from participation token auth
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            // positive control: the token of the practice participation opens the practice repository
            String practiceUri = buildRepositoryUriWithToken(student1.getLogin(), practiceToken, projectKey, practiceRepoSlug);
            Path practiceClonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-team-practice-own-token-clone-");
            clonedRepoPaths.add(practiceClonePath);
            mockDockerClientForStudentBuild();
            try (Git git = Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(practiceUri).setDirectory(practiceClonePath.toFile()).call()) {
                assertThat(git).isNotNull();
            }

            // the token of the team's participation does not
            String teamTokenUri = buildRepositoryUriWithToken(student1.getLogin(), teamToken, projectKey, practiceRepoSlug);
            Path rejectedClonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-team-practice-team-token-clone-");
            clonedRepoPaths.add(rejectedClonePath);
            assertThatThrownBy(
                    () -> Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(teamTokenUri).setDirectory(rejectedClonePath.toFile()).call())
                    .isInstanceOf(TransportException.class).hasMessageContaining(NOT_AUTHORIZED);
        }

        /**
         * The reverse direction: the token of the practice participation is scoped to the practice repository and must not authenticate for the repository of the team.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_teamExerciseTeamRepository_tokenOfThePracticeParticipationIsRejected() throws Exception {
            ProgrammingExercise exercise = createTeamProgrammingExerciseOpenForPractice("test-team-token-vs-team", "practiceteamrepo");
            String projectKey = exercise.getProjectKey();
            Team team = teamRepository.findOneByExerciseIdAndUserId(exercise.getId(), student1.getId()).orElseThrow();
            var teamParticipation = participationUtilService.addTeamParticipationForProgrammingExercise(exercise, team);
            localVCLocalCITestService.createStudentGitToken(student1, teamParticipation.getId());
            String teamToken = localVCLocalCITestService.getStudentGitToken(student1, teamParticipation.getId()).getToken();
            String teamRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + team.getShortName();

            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            var practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/practice", null,
                    StudentParticipationDTO.class, HttpStatus.CREATED);
            String practiceToken = localVCLocalCITestService.getStudentGitToken(student1, practiceParticipation.id()).getToken();

            // Disable LDAP fallback so success can only come from participation token auth
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            // positive control: the token of the team's participation opens the team repository
            String teamUri = buildRepositoryUriWithToken(student1.getLogin(), teamToken, projectKey, teamRepoSlug);
            Path teamClonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-team-repo-own-token-clone-");
            clonedRepoPaths.add(teamClonePath);
            mockDockerClientForStudentBuild();
            try (Git git = Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(teamUri).setDirectory(teamClonePath.toFile()).call()) {
                assertThat(git).isNotNull();
            }

            // the token of the practice participation does not
            String practiceTokenUri = buildRepositoryUriWithToken(student1.getLogin(), practiceToken, projectKey, teamRepoSlug);
            Path rejectedClonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-team-repo-practice-token-clone-");
            clonedRepoPaths.add(rejectedClonePath);
            assertThatThrownBy(
                    () -> Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(practiceTokenUri).setDirectory(rejectedClonePath.toFile()).call())
                    .isInstanceOf(TransportException.class).hasMessageContaining(NOT_AUTHORIZED);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testFetchPush_individualExercise_withStudentGitToken() throws Exception {
            // Create individual exercise
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-individual-token");

            String projectKey = exercise.getProjectKey();
            String studentRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-" + TEST_PREFIX + "student1";

            // Student1 starts participation
            userUtilService.changeUser(TEST_PREFIX + "student1");
            mockDockerClientForStudentBuild();
            var participation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class,
                    HttpStatus.CREATED);

            // Get the auto-created participation VCS access token for student1
            var participationToken = localVCLocalCITestService.getStudentGitToken(student1, participation.id());
            String token = participationToken.getToken();

            // Disable LDAP fallback so success can only come from participation token auth
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            // Clone using the token
            String tokenRepoUri = buildRepositoryUriWithToken(student1.getLogin(), token, projectKey, studentRepoSlug);
            Path clonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-individual-token-clone-");
            clonedRepoPaths.add(clonePath);
            try (Git git = Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(tokenRepoUri).setDirectory(clonePath.toFile()).call()) {
                assertThat(git).isNotNull();
                assertThat(git.getRepository().getBranch()).isNotNull();

                // Verify fetch also works with the token
                git.fetch().setRemote(tokenRepoUri).setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/origin/*")).call();

                // Commit and push with the token, then verify push succeeded
                commitFile(git, "token-test-file.txt");
                var pushResults = git.push().setRemote(tokenRepoUri).call();
                var pushResult = pushResults.iterator().next();
                var remoteUpdate = pushResult.getRemoteUpdates().iterator().next();
                assertThat(remoteUpdate.getStatus()).as("Push with valid participation token should succeed").isEqualTo(RemoteRefUpdate.Status.OK);
            }
        }
    }

    @Nested
    class RepositoryTokenTests {

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testCloneFetchPush_templateRepository_withStaffGitToken() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-template-repo-token");
            String projectKey = exercise.getProjectKey();
            String templateRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-exercise";
            String solutionRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-solution";

            // The instructor obtains a repository-scoped token for the template repository via the REST endpoint (the clone-dialog flow).
            String tokenUrl = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=TEMPLATE";
            String token = request.putWithResponseBody(tokenUrl, null, String.class, HttpStatus.OK);
            assertThat(token).startsWith("vcpat-").hasSize(50);
            // Requesting the token again must return the very same token (idempotent), so a re-opened clone dialog keeps working.
            assertThat(request.get(tokenUrl, HttpStatus.OK, String.class)).isEqualTo(token);

            // Disable the LDAP/password fallback so authentication can ONLY succeed via the repository-scoped token, not via the account password.
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            // Cloning the template repository with the repository-scoped token succeeds, and so do fetch and push (an instructor may write).
            String templateTokenUri = buildRepositoryUriWithToken(instructor1.getLogin(), token, projectKey, templateRepoSlug);
            Path clonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-template-token-clone-");
            clonedRepoPaths.add(clonePath);
            try (Git git = Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(templateTokenUri).setDirectory(clonePath.toFile()).call()) {
                assertThat(git).isNotNull();
                assertThat(git.getRepository().getBranch()).isNotNull();

                git.fetch().setRemote(templateTokenUri).setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/origin/*")).call();

                commitFile(git, "template-token-file.txt");
                var pushResults = git.push().setRemote(templateTokenUri).setRefSpecs(new RefSpec("HEAD:refs/heads/main")).call();
                var remoteUpdate = pushResults.iterator().next().getRemoteUpdates().iterator().next();
                assertThat(remoteUpdate.getStatus()).as("Push with a valid repository token should succeed for an instructor").isEqualTo(RemoteRefUpdate.Status.OK);
            }

            // Scope enforcement: a token issued for the template repository must NOT authenticate against a different repository (here the solution repository).
            String solutionWithTemplateTokenUri = buildRepositoryUriWithToken(instructor1.getLogin(), token, projectKey, solutionRepoSlug);
            Path solutionClonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-solution-wrong-token-clone-");
            clonedRepoPaths.add(solutionClonePath);
            assertThatThrownBy(() -> Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(solutionWithTemplateTokenUri)
                    .setDirectory(solutionClonePath.toFile()).call()).isInstanceOf(TransportException.class).hasMessageContaining(NOT_AUTHORIZED);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testStaffGitToken_authenticatesButStillEnforcesAuthorization() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-tests-repo-token");
            String projectKey = exercise.getProjectKey();
            String testsRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-tests";

            // A tutor obtains a repository-scoped token for the tests repository via the REST endpoint (allowed for at least a tutor).
            userUtilService.changeUser(TEST_PREFIX + "tutor1");
            String tokenUrl = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=TESTS";
            String tutorToken = request.putWithResponseBody(tokenUrl, null, String.class, HttpStatus.OK);
            assertThat(tutorToken).startsWith("vcpat-").hasSize(50);

            // Disable the LDAP/password fallback so authentication can ONLY succeed via the repository-scoped token.
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            String tutorTokenUri = buildRepositoryUriWithToken(tutor1.getLogin(), tutorToken, projectKey, testsRepoSlug);
            Path clonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-tests-tutor-token-clone-");
            clonedRepoPaths.add(clonePath);
            try (Git git = Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(tutorTokenUri).setDirectory(clonePath.toFile()).call()) {
                // The token authenticates the tutor, and a tutor is allowed to READ the tests repository.
                assertThat(git).isNotNull();
                git.fetch().setRemote(tutorTokenUri).setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/origin/*")).call();

                // ...but a tutor may NOT write: even though the token authenticated successfully, the authorization check rejects the push.
                // This is the core security property: the token only authenticates, it never widens the user's permissions.
                commitFile(git, "tutor-tests-file.txt");
                assertThatThrownBy(() -> git.push().setRemote(tutorTokenUri).setRefSpecs(new RefSpec("HEAD:refs/heads/main")).call()).isInstanceOf(TransportException.class)
                        .hasMessageContaining(FORBIDDEN);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testStaffGitToken_forgedTokenIsRejected() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-forged-token");
            String projectKey = exercise.getProjectKey();
            String templateRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-exercise";

            // A syntactically valid but never-issued token (correct prefix and length) must not authenticate anyone.
            String forgedToken = "vcpat-" + "x".repeat(44);

            // Disable the LDAP/password fallback so a clone can only succeed via a genuine repository-scoped token.
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            String forgedTokenUri = buildRepositoryUriWithToken(instructor1.getLogin(), forgedToken, projectKey, templateRepoSlug);
            Path clonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-forged-token-clone-");
            clonedRepoPaths.add(clonePath);
            assertThatThrownBy(() -> Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(forgedTokenUri).setDirectory(clonePath.toFile()).call())
                    .isInstanceOf(TransportException.class).hasMessageContaining(NOT_AUTHORIZED);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void testStaffGitToken_isBoundToOwningUser() throws Exception {
            ProgrammingExercise exercise = createProgrammingExerciseViaApi("test-token-owner-binding");
            String projectKey = exercise.getProjectKey();
            String templateRepoSlug = projectKey.toLowerCase(Locale.ROOT) + "-exercise";

            // The instructor obtains their own repository-scoped token for the template repository.
            String tokenUrl = "/api/programming/staff-git-token?exerciseId=" + exercise.getId() + "&repositoryType=TEMPLATE";
            String instructorToken = request.putWithResponseBody(tokenUrl, null, String.class, HttpStatus.OK);
            assertThat(instructorToken).startsWith("vcpat-").hasSize(50);

            // Disable the LDAP/password fallback so authentication can only succeed via a genuine token owned by the requesting user.
            doReturn(false).when(ldapTemplate).compare(anyString(), anyString(), any());

            // A DIFFERENT staff user (the editor) presenting the instructor's token must NOT be authenticated: the token is looked up by the
            // requesting user's id, so it only ever authenticates its owner.
            String stolenTokenUri = buildRepositoryUriWithToken(editor1.getLogin(), instructorToken, projectKey, templateRepoSlug);
            Path clonePath = tempFileUtilService.createTempDirectory(tempPath, "localvc-stolen-token-clone-");
            clonedRepoPaths.add(clonePath);
            assertThatThrownBy(() -> Git.cloneRepository().setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI).setURI(stolenTokenUri).setDirectory(clonePath.toFile()).call())
                    .isInstanceOf(TransportException.class).hasMessageContaining(NOT_AUTHORIZED);
        }
    }
}
