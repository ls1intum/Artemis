package de.tum.cit.aet.artemis.localci.service;

import static de.tum.cit.aet.artemis.account.util.UserFactory.USER_PASSWORD;
import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Fail.fail;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.eclipse.jgit.api.FetchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.PushCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.transport.CredentialItem;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.URIish;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.service.ParticipantScoreScheduleService;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.GitTokenGenerationService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.StudentGitTokenService;
import de.tum.cit.aet.artemis.localvc.service.UserVcsAccessTokenService;
import de.tum.cit.aet.artemis.localvc.util.LocalVCRepositoryTestService;
import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.StudentGitToken;
import de.tum.cit.aet.artemis.programming.domain.UserVCSAccessToken;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseStudentParticipationTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestCaseTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingSubmissionTestRepository;

/**
 * This class contains helper methods for all tests of the local VC and local CI system..
 */
@Lazy
@Service
@Profile(SPRING_PROFILE_TEST)
public class LocalVCLocalCITestService {

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ProgrammingExerciseTestCaseTestRepository testCaseRepository;

    @Autowired
    private ProgrammingSubmissionTestRepository programmingSubmissionRepository;

    @Autowired
    private ProgrammingExerciseStudentParticipationTestRepository programmingExerciseStudentParticipationRepository;

    @Autowired
    private StudentGitTokenService studentGitTokenService;

    @Autowired
    private UserTestRepository userTestRepository;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private UserVcsAccessTokenService userVcsAccessTokenService;

    @Autowired
    private ParticipantScoreScheduleService participantScoreScheduleService;

    @Autowired
    private ResultTestRepository resultRepository;

    @Value("${artemis.version-control.url}")
    private URI localVCBaseUri;

    @Value("${artemis.version-control.local-vcs-repo-path}")
    private Path localVCBasePath;

    @Value("${artemis.temp-path}")
    private Path tempPath;

    @Autowired
    private LocalVCRepositoryTestService localVCRepositoryTestService;

    @Autowired
    private TempFileUtilService tempFileUtilService;

    @Value("${artemis.version-control.default-branch:main}")
    protected String defaultBranch;

    private static final int DEFAULT_AWAITILITY_TIMEOUT_IN_SECONDS = 10;

    private static final Logger log = LoggerFactory.getLogger(LocalVCLocalCITestService.class);

    // Cannot inject {local.server.port} here, because it is not available at the time this class is instantiated.
    private int port;

    public void setPort(int port) {
        this.port = port;
    }

    public String getDefaultBranch() {
        return defaultBranch;
    }

    public String getRepositorySlug(String projectKey, String repositoryTypeOrUserName) {
        return (projectKey + "-" + repositoryTypeOrUserName).toLowerCase(Locale.ROOT);
    }

    /**
     * Create a participation for a given user in a given programming exercise.
     *
     * @param programmingExercise the programming exercise.
     * @param userLogin           the user login.
     * @return the participation.
     */
    public ProgrammingExerciseStudentParticipation createParticipation(ProgrammingExercise programmingExercise, String userLogin) {
        String projectKey = programmingExercise.getProjectKey();
        String repositorySlug = getRepositorySlug(projectKey, userLogin);
        ProgrammingExerciseStudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, userLogin);
        participation.setRepositoryUri((localVCBaseUri + "/git/%s/%s.git").formatted(projectKey, repositorySlug));
        participation.setBranch(defaultBranch);
        programmingExerciseStudentParticipationRepository.save(participation);

        log.debug("Created participation with id: {}", participation.getId());
        return participation;
    }

    /**
     * Create the standard test cases for a programming exercise and save them in the database.
     *
     * @param programmingExercise the programming exercise for which the test cases should be created.
     */
    public void addTestCases(ProgrammingExercise programmingExercise) {
        // Clean up existing test cases
        testCaseRepository.deleteAll(testCaseRepository.findByExerciseId(programmingExercise.getId()));

        List<ProgrammingExerciseTestCase> testCases = new ArrayList<>();
        testCases.add(new ProgrammingExerciseTestCase().testName("testClass[SortStrategy]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testAttributes[Context]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testAttributes[Policy]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testClass[MergeSort]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testClass[BubbleSort]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testConstructors[Policy]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testMethods[Context]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testMethods[Policy]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testMethods[SortStrategy]").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testMergeSort()").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testUseBubbleSortForSmallList()").weight(1.0).active(true).exercise(programmingExercise)
                .visibility(Visibility.ALWAYS).bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testUseMergeSortForBigList()").weight(1.0).active(true).exercise(programmingExercise)
                .visibility(Visibility.ALWAYS).bonusMultiplier(1D).bonusPoints(0D));
        testCases.add(new ProgrammingExerciseTestCase().testName("testBubbleSort()").weight(1.0).active(true).exercise(programmingExercise).visibility(Visibility.ALWAYS)
                .bonusMultiplier(1D).bonusPoints(0D));

        testCaseRepository.saveAll(testCases);

        List<ProgrammingExerciseTestCase> tests = new ArrayList<>(testCaseRepository.findByExerciseId(programmingExercise.getId()));
        assertThat(tests).as("test case is initialized").hasSize(13);
    }

    /**
     * Returns a working copy of a LocalVC repository, creating the repository first if it does not exist yet.
     * <p>
     * The repository itself is created by {@link LocalVCRepositoryTestService}, which calls the same version control service the server uses. The working copy is a real
     * clone of it, so a test commits and pushes exactly the way a user does.
     *
     * @param projectKey     the project key of the exercise the repository belongs to
     * @param repositorySlug the slug of the repository, without the {@code .git} suffix
     * @return the bare repository together with a working copy cloned from it
     */
    public LocalVCTestRepository createRepositoryWithWorkingCopy(String projectKey, String repositorySlug) throws GitAPIException, IOException {
        createRepository(projectKey, repositorySlug);
        return cloneWorkingCopy(projectKey, repositorySlug);
    }

    /**
     * Creates a LocalVC repository without a working copy, for tests that only need the repository to exist.
     *
     * @param projectKey     the project key of the exercise the repository belongs to
     * @param repositorySlug the slug of the repository, without the {@code .git} suffix
     */
    public void createRepository(String projectKey, String repositorySlug) {
        localVCRepositoryTestService.ensureRepositoryExists(projectKey, repositorySlug);
    }

    /**
     * Clones an existing LocalVC repository into a fresh working copy.
     *
     * @param projectKey     the project key of the exercise the repository belongs to
     * @param repositorySlug the slug of the repository, without the {@code .git} suffix
     * @return the bare repository together with the new working copy
     */
    public LocalVCTestRepository cloneWorkingCopy(String projectKey, String repositorySlug) throws GitAPIException, IOException {
        Path bareRepositoryPath = localVCBasePath.resolve(projectKey).resolve(repositorySlug + ".git");
        Path workingCopyPath = tempFileUtilService.createTempDirectory(workingCopyBasePath(), repositorySlug + "-");
        Git workingCopy;
        try {
            workingCopy = Git.cloneRepository().setURI(bareRepositoryPath.toUri().toString()).setDirectory(workingCopyPath.toFile()).setBranch(defaultBranch)
                    .setTransportConfigCallback(_ -> {
                        // Clone also fetches, so configure the scratch repository before its first transport operation.
                        // Otherwise JGit can return with background GC still changing files while the test deletes it.
                        try (Git initializedWorkingCopy = Git.open(workingCopyPath.toFile())) {
                            var config = initializedWorkingCopy.getRepository().getConfig();
                            config.setBoolean("gc", null, "autoDetach", false);
                            config.save();
                        }
                        catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }).call();
        }
        catch (UncheckedIOException e) {
            throw e.getCause();
        }
        return new LocalVCTestRepository(projectKey, repositorySlug, bareRepositoryPath, Git.open(bareRepositoryPath.toFile()), workingCopyPath, workingCopy);
    }

    private Path workingCopyBasePath() throws IOException {
        // Working copies are scratch data and deliberately live outside the LocalVC folder structure, where they cannot be mistaken for a repository the server serves.
        Path base = tempPath.resolve("localvc-working-copies");
        Files.createDirectories(base);
        return base;
    }

    /**
     * Construct a repository URI that works with the local VC system.
     *
     * @param username       the username of the user that tries to access the repository using this URL.
     * @param projectKey     the project key of the repository.
     * @param repositorySlug the repository slug of the repository.
     * @return the URL as string to the repository.
     */
    public String buildLocalVCUri(String username, String projectKey, String repositorySlug) {
        return buildLocalVCUri(username, credentialsOf(username), projectKey, repositorySlug);
    }

    /**
     * The credential that lets a git client act as the user on every repository the user may reach, which is what the account password used to do.
     * <p>
     * Artemis does not accept an account password for Git any more, so a test authenticates with the personal access token of the account. Such a token cannot be created by
     * the product any more, so the test seeds it, once per user. A login that no account has gets the plain password, which is refused like an unknown user anyway.
     *
     * @param username the login of the user
     * @return the personal token of the user
     */
    public String credentialsOf(String username) {
        return userTestRepository.findOneByLogin(username).map(user -> {
            // A test that checked how an expired token is treated leaves one behind, so only a token that still works is reused
            return userVcsAccessTokenService.findUsableToken(user.getId()).map(UserVCSAccessToken::getToken).orElseGet(() -> {
                String token = GitTokenGenerationService.generateSecureGitToken();
                userUtilService.setUserVcsAccessTokenAndExpiryDateAndSave(user, token, ZonedDateTime.now().plusDays(30));
                return token;
            });
        }).orElse(USER_PASSWORD);
    }

    /**
     * Construct a repository URI that works with the local VC system.
     *
     * @param username       the username of the user that tries to access the repository using this URL.
     * @param password       the password of the user that tries to access the repository using this URL.
     * @param projectKey     the project key of the repository.
     * @param repositorySlug the repository slug of the repository.
     * @return the URL as string to the repository.
     */
    public String buildLocalVCUri(@Nullable String username, @Nullable String password, @NonNull String projectKey, @NonNull String repositorySlug) {
        String userInfo = null;

        if (StringUtils.hasText(username)) {
            userInfo = username;
            if (StringUtils.hasText(password)) {
                userInfo += ":" + password;
            }
        }
        return UriComponentsBuilder.fromUri(localVCBaseUri).port(port).userInfo(userInfo).pathSegment("git", projectKey.toUpperCase(Locale.ROOT), repositorySlug + ".git").build()
                .toUri().toString();
    }

    /**
     * Create a file in the local repository and commit it.
     *
     * @param localRepositoryFolder the path to the local repository.
     * @param localGit              the Git object for the local repository.
     * @return the commit hash.
     * @throws Exception if the file could not be created or committed.
     */
    public String commitFile(Path localRepositoryFolder, Git localGit) throws Exception {
        return commitFile(localRepositoryFolder, localGit, "new-file.txt");
    }

    /**
     * Create a file in the local repository and commit it.
     *
     * @param localRepositoryFolder the path to the local repository.
     * @param localGit              the Git object for the local repository.
     * @param fileName              the name of the file to be created.
     * @return the commit hash.
     * @throws IOException     if the file could not be created
     * @throws GitAPIException if the file could not be committed.
     */
    public String commitFile(Path localRepositoryFolder, Git localGit, String fileName) throws GitAPIException, IOException {
        Path testFilePath = localRepositoryFolder.resolve(fileName);
        Files.createFile(testFilePath);
        localGit.add().addFilepattern(".").call();
        RevCommit commit = GitService.commit(localGit).setMessage("Add " + fileName).call();
        return commit.getId().getName();
    }

    /**
     * Perform a fetch operation and fail if there was an exception.
     *
     * @param repositoryHandle the Git object for the repository.
     * @param username         the username of the user that tries to fetch from the repository.
     * @param projectKey       the project key of the repository.
     * @param repositorySlug   the repository slug of the repository.
     */
    public void testFetchSuccessful(Git repositoryHandle, String username, String projectKey, String repositorySlug) {
        testFetchSuccessful(repositoryHandle, username, credentialsOf(username), projectKey, repositorySlug);
    }

    /**
     * Perform a fetch operation and fail if there was an exception.
     *
     * @param repositoryHandle the Git object for the repository.
     * @param username         the username of the user that tries to fetch from the repository.
     * @param password         the password of the user that tries to fetch from the repository.
     * @param projectKey       the project key of the repository.
     * @param repositorySlug   the repository slug of the repository.
     */
    public void testFetchSuccessful(Git repositoryHandle, String username, String password, String projectKey, String repositorySlug) {
        try {
            performFetch(repositoryHandle, username, password, projectKey, repositorySlug);
        }
        catch (GitAPIException | URISyntaxException e) {
            fail("Fetching was not successful: " + e.getMessage());
        }
    }

    /**
     * Perform a fetch operation and fail if there was no exception.
     *
     * @param repositoryHandle the Git object for the repository.
     * @param username         the username of the user that tries to fetch from the repository.
     * @param projectKey       the project key of the repository.
     * @param repositorySlug   the repository slug of the repository.
     * @param expectedMessage  the expected message of the exception.
     */
    public void testFetchReturnsError(Git repositoryHandle, String username, String projectKey, String repositorySlug, String expectedMessage) {
        testFetchReturnsError(repositoryHandle, username, credentialsOf(username), projectKey, repositorySlug, expectedMessage);
    }

    /**
     * Perform a fetch operation and fail if there was no exception.
     *
     * @param repositoryHandle the Git object for the repository.
     * @param username         the username of the user that tries to fetch from the repository.
     * @param password         the password of the user that tries to fetch from the repository.
     * @param projectKey       the project key of the repository.
     * @param repositorySlug   the repository slug of the repository.
     * @param expectedMessage  the expected message of the exception.
     */
    public void testFetchReturnsError(Git repositoryHandle, String username, String password, String projectKey, String repositorySlug, String expectedMessage) {
        testFetchThrowsException(repositoryHandle, username, password, projectKey, repositorySlug, TransportException.class, expectedMessage);
    }

    /**
     * Perform a fetch operation and fail if there was no exception.
     *
     * @param repositoryHandle  the Git object for the repository.
     * @param username          the username of the user that tries to fetch from the repository.
     * @param password          the password of the user that tries to fetch from the repository.
     * @param projectKey        the project key of the repository.
     * @param repositorySlug    the repository slug of the repository.
     * @param expectedException the expected exception.
     * @param expectedMessage   the expected message of the exception.
     * @param <T>               the type of the expected exception.
     */
    public <T extends Exception> void testFetchThrowsException(Git repositoryHandle, String username, String password, String projectKey, String repositorySlug,
            Class<T> expectedException, String expectedMessage) {
        assertThatExceptionOfType(expectedException).isThrownBy(() -> performFetch(repositoryHandle, username, password, projectKey, repositorySlug))
                .withMessageContaining(expectedMessage);
    }

    /**
     * Answers no credential request, so that the credentials in the repository URI are the only ones a git command
     * here can authenticate with.
     * <p>
     * {@code BuildJobGitService.configureSsh} installs a JVM-wide default provider that accepts every request, and the
     * server shares this JVM with the tests. Without pinning a provider, a command that is correctly refused with 401
     * answers the challenge from that default and retries instead of failing, so a test asserting that a credential is
     * rejected watched the fetch succeed. Which class ran first decided whether the default was installed yet, which
     * is what made those failures come and go.
     */
    public static final CredentialsProvider ONLY_THE_CREDENTIALS_IN_THE_URI = new CredentialsProvider() {

        @Override
        public boolean isInteractive() {
            return false;
        }

        @Override
        public boolean supports(CredentialItem... items) {
            return false;
        }

        @Override
        public boolean get(URIish uri, CredentialItem... items) {
            return false;
        }
    };

    private void performFetch(Git repositoryHandle, String username, String password, String projectKey, String repositorySlug) throws GitAPIException, URISyntaxException {
        String repositoryUri = buildLocalVCUri(username, password, projectKey, repositorySlug);
        FetchCommand fetchCommand = repositoryHandle.fetch();
        // Set the remote URL.
        fetchCommand.setRemote(repositoryUri);
        fetchCommand.setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI);
        // Set the refspec to fetch all branches.
        fetchCommand.setRefSpecs(new RefSpec("+refs/heads/*:refs/remotes/origin/*"));
        // Execute the fetch.
        fetchCommand.call();
    }

    /**
     * Perform a push operation and fail if there was an exception.
     *
     * @param repositoryHandle the Git object for the repository.
     * @param username         the username of the user that tries to push to the repository.
     * @param projectKey       the project key of the repository.
     * @param repositorySlug   the repository slug of the repository.
     */
    public void testPushSuccessful(Git repositoryHandle, String username, String projectKey, String repositorySlug) {
        testPushSuccessful(repositoryHandle, username, credentialsOf(username), projectKey, repositorySlug);
    }

    /**
     * Perform a push operation and fail if there was an exception.
     *
     * @param repositoryHandle the Git object for the repository.
     * @param username         the username of the user that tries to push to the repository.
     * @param password         the password or token of the user
     * @param projectKey       the project key of the repository.
     * @param repositorySlug   the repository slug of the repository.
     */
    public void testPushSuccessful(Git repositoryHandle, String username, String password, String projectKey, String repositorySlug) {
        try {
            performPush(repositoryHandle, username, password, projectKey, repositorySlug);
        }
        catch (GitAPIException e) {
            fail("Pushing was not successful: " + e.getMessage());
        }
    }

    /**
     * Assert that the latest submission has the correct commit hash and the correct result.
     *
     * @param participationId                 of the participation to check the latest submission for.
     * @param expectedCommitHash              the commit hash of the commit that triggered the creation of the submission and is thus expected to be saved in the submission. Null
     *                                            if the commit hash should not be checked.
     * @param expectedSuccessfulTestCaseCount the expected number or passed test cases.
     * @param buildFailed                     whether the build should have failed or not.
     * @param isStaticCodeAnalysisEnabled     whether static code analysis is enabled for the exercise.
     * @param expectedCodeIssueCount          the expected number of code issues (only relevant if static code analysis is enabled).
     * @param timeoutInSeconds                the maximum time to wait for the result to be persisted. If null, the default timeout of 10s is used.
     */
    public void testLatestSubmission(Long participationId, String expectedCommitHash, int expectedSuccessfulTestCaseCount, boolean buildFailed, boolean isStaticCodeAnalysisEnabled,
            int expectedCodeIssueCount, Integer timeoutInSeconds) {
        // wait for result to be persisted
        Duration timeoutDuration = timeoutInSeconds != null ? Duration.ofSeconds(timeoutInSeconds) : Duration.ofSeconds(DEFAULT_AWAITILITY_TIMEOUT_IN_SECONDS);
        await().atMost(timeoutDuration).until(() -> {
            participantScoreScheduleService.executeScheduledTasks();
            await().until(participantScoreScheduleService::isIdle);
            return resultRepository.findFirstWithSubmissionsByParticipationIdOrderByCompletionDateDesc(participationId).isPresent();
        });
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        List<ProgrammingSubmission> submissions = programmingSubmissionRepository.findAllByParticipationIdWithResults(participationId);
        log.info("Expected commit hash: {}", expectedCommitHash);
        for (ProgrammingSubmission submission : submissions) {
            log.info("Submission with commit hash: {}", submission.getCommitHash());
        }
        await().until(() -> {
            // get the latest valid submission (with results) of the participation
            SecurityContextHolder.getContext().setAuthentication(auth);
            var submission = programmingSubmissionRepository.findFirstByParticipationIdWithResultsOrderBySubmissionDateDesc(participationId);
            return submission.orElseThrow().getLatestResult() != null;
        });
        // get the latest valid submission (with results) of the participation
        ProgrammingSubmission programmingSubmission = programmingSubmissionRepository.findFirstByParticipationIdWithResultsOrderBySubmissionDateDesc(participationId).orElseThrow();
        if (expectedCommitHash != null) {
            assertThat(programmingSubmission.getCommitHash()).isEqualTo(expectedCommitHash);
        }
        assertThat(programmingSubmission.isBuildFailed()).isEqualTo(buildFailed);
        Result result = programmingSubmission.getLatestResult();
        assertThat(result).isNotNull();
        int expectedTestCaseCount = buildFailed ? 0 : 13;
        assertThat(result.getTestCaseCount()).isEqualTo(expectedTestCaseCount);
        assertThat(result.getPassedTestCaseCount()).isEqualTo(expectedSuccessfulTestCaseCount);

        if (isStaticCodeAnalysisEnabled) {
            assertThat(result.getCodeIssueCount()).isEqualTo(expectedCodeIssueCount);
        }
    }

    public void testLatestSubmission(Long participationId, String expectedCommitHash, int expectedSuccessfulTestCaseCount, boolean buildFailed) {
        testLatestSubmission(participationId, expectedCommitHash, expectedSuccessfulTestCaseCount, buildFailed, false, 0, null);
    }

    public void testLatestSubmission(Long participationId, String expectedCommitHash, int expectedSuccessfulTestCaseCount, boolean buildFailed, int timeoutInSeconds) {
        testLatestSubmission(participationId, expectedCommitHash, expectedSuccessfulTestCaseCount, buildFailed, false, 0, timeoutInSeconds);
    }

    /**
     * Perform a push operation and fail if there was no exception.
     *
     * @param repositoryHandle the Git object for the repository.
     * @param username         the username of the user that tries to push to the repository.
     * @param projectKey       the project key of the repository.
     * @param repositorySlug   the repository slug of the repository.
     * @param expectedMessage  the expected message of the exception.
     */
    public void testPushReturnsError(Git repositoryHandle, String username, String projectKey, String repositorySlug, String expectedMessage) {
        testPushReturnsError(repositoryHandle, username, credentialsOf(username), projectKey, repositorySlug, expectedMessage);
    }

    /**
     * Perform a push operation and fail if there was no exception.
     *
     * @param repositoryHandle the Git object for the repository.
     * @param username         the username of the user that tries to push to the repository.
     * @param password         the password of the user that tries to push to the repository.
     * @param projectKey       the project key of the repository.
     * @param repositorySlug   the repository slug of the repository.
     * @param expectedMessage  the expected message of the exception.
     */
    public void testPushReturnsError(Git repositoryHandle, String username, String password, String projectKey, String repositorySlug, String expectedMessage) {
        assertThatExceptionOfType(TransportException.class).isThrownBy(() -> performPush(repositoryHandle, username, password, projectKey, repositorySlug))
                .withMessageContaining(expectedMessage);
    }

    private void performPush(Git repositoryHandle, String username, String password, String projectKey, String repositorySlug) throws GitAPIException {
        String repositoryUri = buildLocalVCUri(username, password, projectKey, repositorySlug);
        PushCommand pushCommand = repositoryHandle.push();
        // Set the remote URL.
        pushCommand.setRemote(repositoryUri);
        pushCommand.setCredentialsProvider(ONLY_THE_CREDENTIALS_IN_THE_URI);
        // Execute the push.
        pushCommand.call();
    }

    /**
     * Assert that the base repository folders were created correctly for a programming exercise.
     *
     * @param programmingExercise the programming exercise.
     * @param localVCBasePath     the base path for the local repositories taken from the artemis.version-control.local-vcs-repo-path environment variable.
     */
    public void verifyRepositoryFoldersExist(ProgrammingExercise programmingExercise, Path localVCBasePath) {
        LocalVCRepositoryUri templateRepositoryUri = new LocalVCRepositoryUri(programmingExercise.getTemplateRepositoryUri());
        assertThat(templateRepositoryUri.getLocalRepositoryPath(localVCBasePath)).exists();
        LocalVCRepositoryUri solutionRepositoryUri = new LocalVCRepositoryUri(programmingExercise.getSolutionRepositoryUri());
        assertThat(solutionRepositoryUri.getLocalRepositoryPath(localVCBasePath)).exists();
        LocalVCRepositoryUri testsRepositoryUri = new LocalVCRepositoryUri(programmingExercise.getTestRepositoryUri());
        assertThat(testsRepositoryUri.getLocalRepositoryPath(localVCBasePath)).exists();
    }

    /**
     * Gets the studentGitToken belonging to a user and a participation
     *
     * @param user                       The user
     * @param programmingParticipationId The participation's id
     *
     * @return the studentGitToken of the user for the given participationId
     */
    public StudentGitToken getStudentGitToken(User user, Long programmingParticipationId) {
        return studentGitTokenService.findByUserAndParticipationIdOrElseThrow(user, programmingParticipationId);
    }

    /**
     * Deletes the studentGitToken for a participation
     *
     * @param participationId The studentGitToken's participationId
     */
    public void deleteStudentGitToken(long participationId) {
        studentGitTokenService.deleteByParticipationId(participationId);
    }

    /**
     * Creates the studentGitToken for a user and a participation
     *
     * @param user            The user for which the token should get created
     * @param participationId The studentGitToken's participationId
     */
    public void createStudentGitToken(User user, long participationId) {
        studentGitTokenService.createStudentGitTokenForUserAndParticipationIdOrElseThrow(user, participationId);
    }

    /**
     * Deletes a programmingParticipation
     *
     * @param programmingParticipation The participation to delete
     */
    public void deleteParticipation(ProgrammingExerciseStudentParticipation programmingParticipation) {
        programmingExerciseStudentParticipationRepository.delete(programmingParticipation);
    }
}
