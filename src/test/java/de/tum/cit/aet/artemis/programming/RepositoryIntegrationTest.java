package de.tum.cit.aet.artemis.programming;

import static de.tum.cit.aet.artemis.core.util.RequestUtilService.parameters;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ListBranchCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.merge.MergeStrategy;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.core.type.TypeReference;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.TestConstants;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.service.RepositoryArchive;
import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.programming.domain.FileType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.build.BuildLogEntry;
import de.tum.cit.aet.artemis.programming.dto.FileMove;
import de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTO;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;
import de.tum.cit.aet.artemis.programming.service.RepositoryService;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.programming.web.repository.FileSubmission;

class RepositoryIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final org.slf4j.Logger log = LoggerFactory.getLogger(RepositoryIntegrationTest.class);

    @LocalServerPort
    private int port;

    @Autowired
    private TempFileUtilService tempFileUtilService;

    private static final String TEST_PREFIX = "repositoryintegration";

    private final String participationsBaseUrl = "/api/programming/participations/";

    private final String filesContentBaseUrl = "/api/programming/repository-files-content?commitId=";

    private ProgrammingExercise programmingExercise;

    private final String currentLocalFileName = "currentFileName";

    private final String currentLocalFileContent = "testContent";

    private final byte[] currentLocalBinaryFileContent = { (byte) 0b10101010, (byte) 0b11001100, (byte) 0b11110000 };

    private final String textFileWithBinaryExtensionName = "gradlew.sh";

    private final String textFileWithBinaryExtensionContent = "#!/bin/sh\necho hello\n";

    private final String testRepositoryOnlyContent = "// content that only exists in the test repository";

    private final String currentLocalFolderName = "currentFolderName";

    private LocalVCTestRepository studentRepository;

    private LocalVCTestRepository templateRepository;

    private LocalVCTestRepository solutionRepository;

    private LocalVCTestRepository testsRepository;

    private final List<BuildLogEntry> logs = new ArrayList<>();

    private final BuildLogEntry buildLogEntry = new BuildLogEntry(ZonedDateTime.now(), "Checkout to revision e65aa77cc0380aeb9567ccceb78aca416d86085b has failed.");

    private final BuildLogEntry largeBuildLogEntry = new BuildLogEntry(ZonedDateTime.now(),
            "[ERROR] Failed to execute goal org.apache.maven.plugins:maven-checkstyle-plugin:3.1.1:checkstyle (default-cli)"
                    + "on project testPluginSCA-Tests: An error has occurred in Checkstyle report generation. Failed during checkstyle"
                    + "configuration: Exception was thrown while processing C:\\Users\\Stefan\\jenkins-home\\xml-data\\build-dir\\STCTES"
                    + "TPLUGINSCA-SOLUTION-JOB1\\assignment\\src\\www\\testPluginSCA\\BubbleSort.java: MismatchedTokenException occurred"
                    + "while parsing file C:\\Users\\Stefan\\home\\xml-data\\build-dir\\STCTESTPLUGINSCA-SOLUTION-JOB1\\assignment\\"
                    + "src\\www\\testPluginSCA\\BubbleSort.java. expecting EOF, found '}' -> [Help 1]");

    private ProgrammingExerciseStudentParticipation participation;

    private Path studentFilePath;

    private String projectKey;

    private String studentLogin;

    private Course course;

    @BeforeEach
    void setup() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        programmingExercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        programmingExercise = programmingExerciseRepository.findWithEagerStudentParticipationsById(programmingExercise.getId()).orElseThrow();

        // LocalVC helper needs the running server port for URI construction
        localVCLocalCITestService.setPort(port);

        programmingExercise.setReleaseDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);

        projectKey = programmingExercise.getProjectKey().toUpperCase(Locale.ROOT);
        deleteExistingProject(projectKey);
        studentLogin = TEST_PREFIX + "student1";

        initializeInstructorRepositories();
        initializeStudentParticipation();

        logs.add(buildLogEntry);
        logs.add(largeBuildLogEntry);

        // Following setup is to check log messages see: https://stackoverflow.com/a/51812144
        // Get Logback Logger
        Logger logger = (Logger) LoggerFactory.getLogger(ProgrammingExerciseParticipationService.class);

        // Create and start a ListAppender
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();

        // Add the appender to the logger, the addAppender is outdated now
        logger.addAppender(listAppender);
    }

    @AfterEach
    void tearDown() throws IOException {
        RepositoryExportTestUtil.cleanupTrackedRepositories();
        if (studentRepository != null) {
            studentRepository.deleteWorkingCopy();
        }
        if (templateRepository != null) {
            templateRepository.deleteWorkingCopy();
        }
        if (solutionRepository != null) {
            solutionRepository.deleteWorkingCopy();
        }
        if (testsRepository != null) {
            testsRepository.deleteWorkingCopy();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "local/server-integration-test/repos", "local/server-integration-test/repos-download" })
    void tearDownPreservesUnrelatedCheckoutDirectories(String sharedParent) throws IOException {
        Path checkout = tempFileUtilService.createTempDirectory(Path.of(sharedParent), "unrelated-checkout-");
        Path activePack = checkout.resolve(".git/objects/pack/in-progress.pack");
        try {
            FileUtils.writeStringToFile(activePack.toFile(), "another test's active clone", StandardCharsets.UTF_8);

            tearDown();

            assertThat(activePack).exists();
            assertThat(studentRepository.workingCopyPath()).doesNotExist();
        }
        finally {
            FileUtils.deleteDirectory(checkout.toFile());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFiles() throws Exception {
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).isNotEmpty();

        synchronizeWithRemote(studentRepository);

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFilesWithFileAndDirectoryFilter() throws Exception {
        // This case tests the FileAndDirectoryFilter inner class in GitRepositoryExportService
        // by calling the getFiles endpoint which internally uses the filter
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).isNotEmpty();

        validateFilesExcludeGitAndFolders(files, false);

        synchronizeWithRemote(studentRepository);

        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithContentAndFileAndDirectoryFilter() throws Exception {
        // This case tests the FileAndDirectoryFilter inner class in GitRepositoryExportService
        // by calling the files-content endpoint which internally uses the filter
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-content", HttpStatus.OK, String.class, String.class);
        assertThat(files).isNotEmpty();

        validateFilesExcludeGitAndFolders(files, true);

        synchronizeWithRemote(studentRepository);

        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }
        assertThat(files).containsEntry(currentLocalFileName, currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFileBeforeExamExerciseStartForbidden() throws Exception {
        programmingExercise = createProgrammingExerciseForExam();
        programmingExercise.setReleaseDate(ZonedDateTime.now().plusHours(1));
        programmingExercise.setStartDate(ZonedDateTime.now().plusHours(1));
        programmingExerciseRepository.save(programmingExercise);
        Exam exam = programmingExercise.getExerciseGroup().getExam();
        examRepository.save(exam);

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        request.get(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.FORBIDDEN, byte[].class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFileExerciseStartForbidden() throws Exception {
        programmingExercise.setReleaseDate(ZonedDateTime.now().plusHours(1));
        programmingExercise.setStartDate(ZonedDateTime.now().plusHours(1));
        programmingExerciseRepository.save(programmingExercise);

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        request.get(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.FORBIDDEN, byte[].class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithContent() throws Exception {
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-content", HttpStatus.OK, String.class, String.class);
        assertThat(files).isNotEmpty();

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }
        assertThat(files).containsEntry(currentLocalFileName, currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithContentSkipsUndecodableFilesWithoutWarning() throws Exception {
        // The seeded repository contains a .jar whose bytes are not valid UTF-8. It can never be part of the response,
        // because the content is returned as a String, so it is skipped. That is an entirely expected outcome and must
        // not be reported as a problem: a Gradle wrapper jar alone used to produce a steady stream of log entries.
        Logger repositoryServiceLogger = (Logger) LoggerFactory.getLogger(RepositoryService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        repositoryServiceLogger.addAppender(appender);
        try {
            var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-content", HttpStatus.OK, String.class, String.class);

            assertThat(files).isNotEmpty();
            // case-insensitive, because the extension classifier and the decoding both are
            assertThat(files.keySet()).noneMatch(file -> file.toLowerCase(Locale.ROOT).endsWith(".jar"));
            assertThat(files).containsEntry(currentLocalFileName, currentLocalFileContent);
            assertThat(appender.list).as("skipping content that is not valid UTF-8 must not be logged as a problem")
                    .noneMatch(event -> event.getLevel().isGreaterOrEqual(Level.WARN) && event.getFormattedMessage().contains("could not be read"));
        }
        finally {
            repositoryServiceLogger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithContentKeepsTextFilesWithBinaryExtensions() throws Exception {
        // The extension classifier also lists formats that are plain text (.sh, .bat, .ll, .wast, .hex). Those must
        // still be returned when the caller did not ask for binaries to be omitted, otherwise the code editor would
        // silently lose them.
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-content", HttpStatus.OK, String.class, String.class);

        assertThat(files).containsEntry(textFileWithBinaryExtensionName, textFileWithBinaryExtensionContent);
        // and it is still omitted when the caller asks for binaries to be left out
        var withoutBinaries = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-content?omitBinaries=true", HttpStatus.OK, String.class,
                String.class);
        assertThat(withoutBinaries).doesNotContainKey(textFileWithBinaryExtensionName);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithOmitBinaries() throws Exception {
        var queryParams = "?omitBinaries=true";
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-content" + queryParams, HttpStatus.OK, String.class, String.class);
        assertThat(files).isNotEmpty();

        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }

        assertThat(files.keySet()).noneMatch(file -> file.endsWith(".jar"));

        assertThat(files).containsEntry(currentLocalFileName, currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFilesAtCommitInstructorNotInCourseForbidden() throws Exception {
        prepareRepository();
        String commitHash = getCommitHash(studentRepository.workingCopy());
        User instructor1 = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        userUtilService.unenrollUserFromCourse(instructor1, course);
        request.getMap(filesContentBaseUrl + commitHash + "&participationId=" + participation.getId(), HttpStatus.FORBIDDEN, String.class, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesAtCommitTutorNotInCourseForbidden() throws Exception {
        prepareRepository();
        String commitHash = getCommitHash(studentRepository.workingCopy());
        User tutor1 = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        userUtilService.unenrollUserFromCourse(tutor1, course);
        request.getMap(filesContentBaseUrl + commitHash + "&participationId=" + participation.getId(), HttpStatus.FORBIDDEN, String.class, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetFilesAtCommitEditorNotInCourseForbidden() throws Exception {
        prepareRepository();
        String commitHash = getCommitHash(studentRepository.workingCopy());
        User editor1 = userUtilService.getUserByLogin(TEST_PREFIX + "editor1");
        userUtilService.unenrollUserFromCourse(editor1, course);
        request.getMap(filesContentBaseUrl + commitHash + "&participationId=" + participation.getId(), HttpStatus.FORBIDDEN, String.class, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetFilesAtCommitOtherStudentForbidden() throws Exception {
        prepareRepository();
        String commitHash = getCommitHash(studentRepository.workingCopy());
        // the participation belongs to student1, so another student of the course must not read its files
        request.getMap(filesContentBaseUrl + commitHash + "&participationId=" + participation.getId(), HttpStatus.FORBIDDEN, String.class, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetFilesWithInfoAboutChange_otherStudentForbidden() throws Exception {
        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-change", HttpStatus.FORBIDDEN, String.class, Boolean.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFilesWithInfoAboutChange_ownerForbidden() throws Exception {
        // the comparison reads the template repository, which is only for staff, so not even the owner of the participation may request it
        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-change", HttpStatus.FORBIDDEN, String.class, Boolean.class);
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFilesWithContentAtCommit() throws Exception {
        prepareRepository();
        String commitHash = getCommitHash(studentRepository.workingCopy());
        var files = request.getMap(filesContentBaseUrl + commitHash + "&participationId=" + participation.getId(), HttpStatus.OK, String.class, String.class);
        assertThat(files).isNotEmpty();

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }
        assertThat(files).containsEntry(currentLocalFileName, currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFilesWithContentAtCommitParticipationNotFound() throws Exception {
        request.getMap(filesContentBaseUrl + "abc&participationId=" + UUID.randomUUID().getLeastSignificantBits(), HttpStatus.NOT_FOUND, String.class, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFilesAtCommitWithoutParticipationIdBadRequest() throws Exception {
        request.getMap(filesContentBaseUrl + "HEAD", HttpStatus.BAD_REQUEST, String.class, String.class);
    }

    /**
     * Selecting a repository via {@code repositoryType} is an editor-level operation. A plain student may read only their own participation repository, so every repository
     * type must be rejected with 403.
     */
    @ParameterizedTest
    @EnumSource(RepositoryType.class)
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFilesAtCommitWithRepositoryTypeRequiresEditorForStudent(RepositoryType repositoryType) throws Exception {
        prepareRepository();
        String commitHash = getCommitHash(studentRepository.workingCopy());
        request.getMap(filesContentBaseUrl + commitHash + "&participationId=" + participation.getId() + "&repositoryType=" + repositoryType.name(), HttpStatus.FORBIDDEN,
                String.class, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesAtCommitWithRepositoryTypeRequiresEditorForTutor() throws Exception {
        prepareRepository();
        String commitHash = getCommitHash(studentRepository.workingCopy());
        request.getMap(filesContentBaseUrl + commitHash + "&participationId=" + participation.getId() + "&repositoryType=TESTS", HttpStatus.FORBIDDEN, String.class, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetFilesAtCommitWithRepositoryTypeAllowedForEditor() throws Exception {
        String markerFileName = commitFileOnlyInTestRepository();

        var files = request.getMap(
                "/api/programming/programming-exercises/" + programmingExercise.getId() + "/repository-files-content/TESTS?commitId=HEAD&participationId=" + participation.getId(),
                HttpStatus.OK, String.class, String.class);

        assertThat(files).containsEntry(markerFileName, testRepositoryOnlyContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFilesAtCommitWithRepositoryTypeAllowedForInstructor() throws Exception {
        String markerFileName = commitFileOnlyInTestRepository();

        var files = request.getMap(
                "/api/programming/programming-exercises/" + programmingExercise.getId() + "/repository-files-content/TESTS?commitId=HEAD&participationId=" + participation.getId(),
                HttpStatus.OK, String.class, String.class);

        assertThat(files).containsEntry(markerFileName, testRepositoryOnlyContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorRepositoryContentRetainsSourceParticipationAndExerciseBindings() throws Exception {
        var otherCourse = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        var otherExercise = ExerciseUtilService.getFirstExerciseWithType(otherCourse, ProgrammingExercise.class);
        String source = "?commitId=HEAD&participationId=" + participation.getId();
        request.getMap("/api/programming/programming-exercises/" + otherExercise.getId() + "/repository-files-content/TESTS" + source, HttpStatus.FORBIDDEN, String.class,
                String.class);
        String url = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/repository-files-content/";
        request.getMap(url + "USER" + source, HttpStatus.BAD_REQUEST, String.class, String.class);
        request.getMap(url + "TESTS?commitId=HEAD", HttpStatus.BAD_REQUEST, String.class, String.class);
        request.getMap(filesContentBaseUrl + "HEAD&participationId=" + participation.getId() + "&repositoryType=TESTS", HttpStatus.FORBIDDEN, String.class, String.class);
    }

    /**
     * Commits a file that exists only in the test repository. Its presence in a response therefore proves the response was served from the test repository and not from the
     * participation repository, which the setup seeds with the same default content.
     *
     * @return the name of the committed file
     */
    private String commitFileOnlyInTestRepository() throws Exception {
        String markerFileName = "TestRepositoryMarker.java";
        FileUtils.writeStringToFile(testsRepository.workingCopyPath().resolve(markerFileName).toFile(), testRepositoryOnlyContent, StandardCharsets.UTF_8);
        testsRepository.workingCopy().add().addFilepattern(".").call();
        GitService.commit(testsRepository.workingCopy()).setMessage("add test repository marker").call();
        testsRepository.workingCopy().push().setRemote("origin").call();
        return markerFileName;
    }

    private void prepareRepository() throws GitAPIException, IOException {
        // files are already created in beforeEach
        // first commit
        studentRepository.workingCopy().add().addFilepattern(".").call();
        GitService.commit(studentRepository.workingCopy()).setMessage("my commit 1").call();
        // second commit
        Files.createFile(Path.of(studentRepository.workingCopyPath().toFile() + "/dummy.txt"));
        studentRepository.workingCopy().add().addFilepattern(".").call();
        GitService.commit(studentRepository.workingCopy()).setMessage("my commit 2").call();
    }

    @NonNull
    private String getCommitHash(Git repo) throws GitAPIException {
        AtomicReference<String> commitHash = new AtomicReference<>();
        repo.log().call().forEach(revCommit -> {
            if ("my commit 1".equals(revCommit.getFullMessage())) {
                commitHash.set(revCommit.getId().getName());
            }
        });
        return commitHash.get();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithContent_shouldNotThrowException() throws Exception {
        MockedStatic<Files> mockedFiles = mockStatic(Files.class, CALLS_REAL_METHODS);
        mockedFiles.when(() -> Files.readString(any(Path.class), eq(StandardCharsets.UTF_8))).thenThrow(IOException.class);

        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-content", HttpStatus.OK, String.class, String.class);
        assertThat(files).isEmpty();
        mockedFiles.close();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithInfoAboutChange_noChange() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-change", HttpStatus.OK, String.class, Boolean.class);
        assertThat(files).isNotEmpty();

        synchronizeWithRemote(studentRepository);

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
            assertThat(files.get(key)).isFalse();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithInfoAboutChange_withChange() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=false", getFileSubmissions("newContent123"), HttpStatus.OK);
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-change", HttpStatus.OK, String.class, Boolean.class);
        assertThat(files).isNotEmpty();

        synchronizeWithRemote(studentRepository);

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
            if (currentLocalFileName.equals(key)) {
                assertThat(files.get(key)).isTrue();
            }
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithInfoAboutChange_withNewFile() throws Exception {
        var newSubmission = new FileSubmission();
        String newFileName = "newFile";
        newSubmission.setFileName(newFileName);
        newSubmission.setFileContent(currentLocalFileContent + "test1");
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=false", List.of(newSubmission), HttpStatus.OK);
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-change", HttpStatus.OK, String.class, Boolean.class);
        assertThat(files).isNotEmpty();

        synchronizeWithRemote(studentRepository);

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
            if (newFileName.equals(key)) {
                assertThat(files.get(key)).isTrue();
            }

        }
    }

    /**
     * The scenario of issue 10008: the student saves an edit in the online editor without committing it, so the server-side working copy carries uncommitted changes, and then
     * pushes another commit from a local clone. The assessment must show the pushed commit, not the working copy.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesAtCommitOfParticipation_ignoresUnsubmittedOnlineEditorChanges() throws Exception {
        String submittedContent = "submitted from the local clone";
        String unsubmittedContent = "saved in the online editor but never submitted";
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=false", getFileSubmissions(unsubmittedContent), HttpStatus.OK);
        String submittedCommit = pushCommitFromLocalClone(submittedContent);
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        var file = request.get(commitUrl(submittedCommit, "/file"), HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(file, StandardCharsets.UTF_8)).isEqualTo(submittedContent);

        var files = request.getMap(commitUrl(submittedCommit, "/files"), HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsEntry(currentLocalFileName, FileType.FILE).containsEntry(currentLocalFolderName, FileType.FOLDER).containsEntry(currentLocalFolderName + "/.keep",
                FileType.FILE);
        validateFilesExcludeGitAndFolders(files, false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesAtCommitOfParticipation_olderCommitIsNotReplacedByNewerOne() throws Exception {
        String firstContent = "first submitted content";
        String firstCommit = pushCommitFromLocalClone(firstContent);
        pushCommitFromLocalClone("second submitted content");

        var file = request.get(commitUrl(firstCommit, "/file"), HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(file, StandardCharsets.UTF_8)).isEqualTo(firstContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesAtCommitOfParticipation_onlyContainsFilesOfTheCommit() throws Exception {
        String firstCommit = pushCommitFromLocalClone("content");
        String newFileName = "addedLater.txt";
        FileUtils.writeStringToFile(studentRepository.workingCopyPath().resolve(newFileName).toFile(), "later", StandardCharsets.UTF_8);
        studentRepository.workingCopy().add().addFilepattern(".").call();
        GitService.commit(studentRepository.workingCopy()).setMessage("add file").call();
        studentRepository.workingCopy().push().setRemote("origin").call();

        var filesOfFirstCommit = request.getMap(commitUrl(firstCommit, "/files"), HttpStatus.OK, String.class, FileType.class);
        assertThat(filesOfFirstCommit).containsKey(currentLocalFileName).doesNotContainKey(newFileName);
        request.get(commitUrl(firstCommit, "/file"), HttpStatus.NOT_FOUND, byte[].class, fileParams(newFileName));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesWithInformationAboutChangeAtCommit_ignoresUnsubmittedOnlineEditorChanges() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "student1");
        // an unsubmitted edit of an otherwise unchanged file must not be reported as a change of the submission
        FileSubmission unsubmittedEdit = new FileSubmission();
        unsubmittedEdit.setFileName(textFileWithBinaryExtensionName);
        unsubmittedEdit.setFileContent("edited in the online editor only");
        request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=false", List.of(unsubmittedEdit), HttpStatus.OK);
        String submittedCommit = pushCommitFromLocalClone("submitted from the local clone");
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        var files = request.getMap(commitUrl(submittedCommit, "/files-change"), HttpStatus.OK, String.class, Boolean.class);
        assertThat(files).containsEntry(currentLocalFileName, true).containsEntry(textFileWithBinaryExtensionName, false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesAtCommitOfParticipation_invalidCommitIsBadRequest() throws Exception {
        request.getMap(commitUrl("HEAD", "/files"), HttpStatus.BAD_REQUEST, String.class, FileType.class);
        request.getMap(commitUrl("abc", "/files"), HttpStatus.BAD_REQUEST, String.class, FileType.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesAtCommitOfParticipation_unknownCommitIsNotFound() throws Exception {
        request.getMap(commitUrl("0123456789abcdef0123456789abcdef01234567", "/files"), HttpStatus.NOT_FOUND, String.class, FileType.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetFilesAtCommitOfParticipation_otherStudentForbidden() throws Exception {
        String commit = pushCommitFromLocalClone("content");
        request.getMap(commitUrl(commit, "/files"), HttpStatus.FORBIDDEN, String.class, FileType.class);
        request.get(commitUrl(commit, "/file"), HttpStatus.FORBIDDEN, byte[].class, fileParams(currentLocalFileName));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFilesWithInformationAboutChangeAtCommit_studentForbidden() throws Exception {
        String commit = pushCommitFromLocalClone("content");
        request.getMap(commitUrl(commit, "/files-change"), HttpStatus.FORBIDDEN, String.class, Boolean.class);
    }

    /**
     * The submitted commit leaves the file untouched that the student edited in the online editor without submitting. The working copy then keeps the unsubmitted edit on top of
     * the pulled commit and reports "unsubmitted changes", while the submission has the original content.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFilesAtCommitOfParticipation_doesNotShowUnsubmittedEditOfUntouchedFile() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=false", getFileSubmissions("saved in the online editor but never submitted"),
                HttpStatus.OK);
        FileUtils.writeStringToFile(studentRepository.workingCopyPath().resolve(textFileWithBinaryExtensionName).toFile(), "changed in the local clone", StandardCharsets.UTF_8);
        studentRepository.workingCopy().add().addFilepattern(".").call();
        String submittedCommit = GitService.commit(studentRepository.workingCopy()).setMessage("local commit").call().getId().getName();
        studentRepository.workingCopy().push().setRemote("origin").call();
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        var file = request.get(commitUrl(submittedCommit, "/file"), HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(file, StandardCharsets.UTF_8)).isEqualTo(currentLocalFileContent);
        var files = request.getMap(commitUrl(submittedCommit, "/files-change"), HttpStatus.OK, String.class, Boolean.class);
        assertThat(files).containsEntry(currentLocalFileName, false).containsEntry(textFileWithBinaryExtensionName, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void manualAssessmentDeadlineClosesLiveRepositoryButKeepsAnonymousSubmittedCode() throws Exception {
        String commit = pushCommitFromLocalClone("submitted code");
        var submission = new ProgrammingSubmission();
        submission.setParticipation(participation);
        submission.setCommitHash(commit);
        participationUtilService.addSubmission(participation, submission);
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        programmingExercise.setDueDate(ZonedDateTime.now().minusDays(1));
        programmingExerciseRepository.save(programmingExercise);

        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.FORBIDDEN, String.class, FileType.class);
        request.get(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.FORBIDDEN, byte[].class, fileParams(currentLocalFileName));
        request.get("/api/programming/programming-exercise-participations/" + participation.getId() + "/commit-history", HttpStatus.FORBIDDEN, String.class);
        var file = request.get(commitUrl(commit, "/file"), HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(file, StandardCharsets.UTF_8)).isEqualTo("submitted code");
        var files = request.getMap(commitUrl(commit, "/files"), HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsKey(currentLocalFileName);
        request.getMap(commitUrl(commit, "/files-change"), HttpStatus.OK, String.class, Boolean.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCannotReadAnUnsubmittedCommitAfterTheDeadline(boolean submittedForAnotherParticipation) throws Exception {
        String commit = pushCommitFromLocalClone("not submitted for this participation");
        if (submittedForAnotherParticipation) {
            var otherParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student2");
            var submission = new ProgrammingSubmission();
            submission.setParticipation(otherParticipation);
            submission.setCommitHash(commit);
            participationUtilService.addSubmission(otherParticipation, submission);
        }
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);

        request.getMap(commitUrl(commit, "/files"), HttpStatus.FORBIDDEN, String.class, FileType.class);
        request.get(commitUrl(commit, "/file"), HttpStatus.FORBIDDEN, byte[].class, fileParams(currentLocalFileName));
        request.getMap(commitUrl(commit, "/files-change"), HttpStatus.FORBIDDEN, String.class, Boolean.class);
        String selectedFilesUrl = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/files-content-commit-details/selected?commitId=" + commit
                + "&participationId=" + participation.getId();
        request.postWithResponseBody(selectedFilesUrl, Set.of(currentLocalFileName), Map.class, HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCannotUsePlagiarismEndpointsToBypassAnonymousAssessment(boolean exam) throws Exception {
        if (exam) {
            programmingExercise = createProgrammingExerciseForExam();
        }
        else {
            programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
            programmingExercise.setDueDate(ZonedDateTime.now().minusDays(1));
            programmingExerciseRepository.save(programmingExercise);
        }
        String submittedCommit = pushCommitFromLocalClone("anonymous submitted code");
        var submission = new ProgrammingSubmission();
        submission.setParticipation(participation);
        submission.setCommitHash(submittedCommit);
        participationUtilService.addSubmission(participation, submission);
        String unsubmittedCommit = pushCommitFromLocalClone("private later code");

        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.FORBIDDEN, String.class, FileType.class);
        request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.FORBIDDEN, byte[].class, fileParams(currentLocalFileName));
        var submittedFiles = request.getMap(commitUrl(submittedCommit, "/files"), HttpStatus.OK, String.class, FileType.class);
        assertThat(submittedFiles).containsKey(currentLocalFileName);
        var submittedCode = request.get(commitUrl(submittedCommit, "/file"), HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(submittedCode, StandardCharsets.UTF_8)).isEqualTo("anonymous submitted code");
        request.get(commitUrl(unsubmittedCommit, "/file"), HttpStatus.FORBIDDEN, byte[].class, fileParams(currentLocalFileName));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void tutorCanUseLivePlagiarismEndpointsDuringSupportWindow() throws Exception {
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        programmingExercise.setDueDate(ZonedDateTime.now().plusDays(1));
        programmingExerciseRepository.save(programmingExercise);
        String liveCode = "code available for tutor support";
        pushCommitFromLocalClone(liveCode);

        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsKey(currentLocalFileName);
        var code = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(code, StandardCharsets.UTF_8)).isEqualTo(liveCode);
    }

    private String commitUrl(String commitId, String suffix) {
        return participationsBaseUrl + participation.getId() + "/repository/commits/" + commitId + suffix;
    }

    private LinkedMultiValueMap<String, String> fileParams(String fileName) {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", fileName);
        return params;
    }

    /**
     * Changes the tracked file in the clone a student has on their own machine, commits and pushes it.
     *
     * @return the hash of the pushed commit
     */
    private String pushCommitFromLocalClone(String fileContent) throws Exception {
        FileUtils.writeStringToFile(studentRepository.workingCopyPath().resolve(currentLocalFileName).toFile(), fileContent, StandardCharsets.UTF_8);
        studentRepository.workingCopy().add().addFilepattern(".").call();
        String commitHash = GitService.commit(studentRepository.workingCopy()).setMessage("local commit").call().getId().getName();
        studentRepository.workingCopy().push().setRemote("origin").call();
        return commitHash;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFiles_solutionParticipation() throws Exception {
        var files = request.getMap(participationsBaseUrl + programmingExercise.getSolutionParticipation().getId() + "/repository/files", HttpStatus.OK, String.class,
                FileType.class);

        synchronizeWithRemote(solutionRepository);

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(solutionRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFile() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.OK, byte[].class, params);
        assertThat(file).isNotEmpty();
        assertThat(new String(file)).isEqualTo(currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetFilesAsDifferentStudentForbidden() throws Exception {
        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.FORBIDDEN, String.class, FileType.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetFileAsDifferentStudentForbidden() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        request.get(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.FORBIDDEN, byte[].class, params);
    }

    private void addPlagiarismCaseToProgrammingExercise(String studentLoginWithoutPost, String studentLoginWithPost) throws Exception {
        addPlagiarismCaseToProgrammingExercise(studentLoginWithoutPost, studentLoginWithPost, pushCommitFromLocalClone(currentLocalFileContent));
    }

    private void addPlagiarismCaseToProgrammingExercise(String studentLoginWithoutPost, String studentLoginWithPost, String comparedCommitHash) {
        addPlagiarismCase(programmingExercise, studentLoginWithoutPost, studentLoginWithPost, comparedCommitHash);
    }

    private void addPlagiarismCase(Exercise exerciseOfCase, String studentLoginWithoutPost, String studentLoginWithPost, String comparedCommitHash) {
        var textPlagiarismResult = textExerciseUtilService.createPlagiarismResultForExercise(exerciseOfCase);
        var plagiarismComparison = new PlagiarismComparison();
        plagiarismComparison.setPlagiarismResult(textPlagiarismResult);
        plagiarismComparison.setStatus(PlagiarismStatus.CONFIRMED);

        var plagiarismSubmissionA = new PlagiarismSubmission();
        plagiarismSubmissionA.setStudentLogin(studentLoginWithoutPost);
        plagiarismSubmissionA.setSubmissionId(participation.getId());
        plagiarismSubmissionA.setCommitHash(comparedCommitHash);

        var plagiarismSubmissionB = new PlagiarismSubmission();
        plagiarismSubmissionB.setStudentLogin(studentLoginWithPost);
        plagiarismSubmissionB.setSubmissionId(participation.getId() + 1);

        plagiarismComparison.setSubmissionA(plagiarismSubmissionA);
        plagiarismComparison.setSubmissionB(plagiarismSubmissionB);

        PlagiarismCase plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(exerciseOfCase);
        plagiarismCase = plagiarismCaseRepository.save(plagiarismCase);

        Post post = new Post();
        post.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        post.setTitle("Title Plagiarism Case Post");
        post.setContent("Content Plagiarism Case Post");
        post.setVisibleForStudents(true);
        post.setPlagiarismCase(plagiarismCase);
        postRepository.save(post);

        plagiarismSubmissionB.setPlagiarismCase(plagiarismCase);
        plagiarismComparisonRepository.save(plagiarismComparison);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetFilesAsDifferentStudentWithRelevantPlagiarismCase() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);

        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2");

        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).isNotEmpty();

        synchronizeWithRemote(studentRepository);

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testPlagiarismViewWhileOwnIndividualDueDateIsOpen_notAllowed() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);
        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2");
        // the due date of student 1 is over, but student 2 still may submit because of an individual due date
        var ownParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student2");
        ownParticipation.setIndividualDueDate(ZonedDateTime.now().plusDays(1));
        ownParticipation = programmingExerciseStudentParticipationRepository.save(ownParticipation);

        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.FORBIDDEN, String.class, FileType.class);
        request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.FORBIDDEN, byte[].class, fileParams(currentLocalFileName));

        ownParticipation.setIndividualDueDate(ZonedDateTime.now().minusMinutes(1));
        programmingExerciseStudentParticipationRepository.save(ownParticipation);
        request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetFileAsDifferentStudentWithRelevantPlagiarismCase() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);

        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2");

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, params);
        assertThat(file).isNotEmpty();
        assertThat(new String(file)).isEqualTo(currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testPlagiarismViewShowsComparedCommitForStudent() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);
        String comparedContent = "content at the time of the comparison";
        String comparedCommit = pushCommitFromLocalClone(comparedContent);
        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2", comparedCommit);
        pushCommitFromLocalClone("content pushed after the comparison");

        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(file, StandardCharsets.UTF_8)).isEqualTo(comparedContent);
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsKey(currentLocalFileName);

        // staff keeps reading the live repository
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var liveFile = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class,
                fileParams(currentLocalFileName));
        assertThat(new String(liveFile, StandardCharsets.UTF_8)).isEqualTo("content pushed after the comparison");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testPlagiarismViewIgnoresNotifiedCaseOfOtherExerciseWithSameComparedId() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);
        // a notified comparison of a text exercise whose compared id equals the id of this participation must not grant access
        var textExercise = textExerciseUtilService.createSampleTextExercise(programmingExercise.getCourseViaExerciseGroupOrCourseMember());
        addPlagiarismCase(textExercise, TEST_PREFIX + "student1", TEST_PREFIX + "student2", "abc123");

        request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.FORBIDDEN, byte[].class, fileParams(currentLocalFileName));
        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.FORBIDDEN, String.class, FileType.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testPlagiarismViewUsesCommitOfTheNewestCheck() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);
        String olderContent = "content of the older check";
        String newerContent = "content of the newer check";
        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2", pushCommitFromLocalClone(olderContent));
        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2", pushCommitFromLocalClone(newerContent));

        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(file, StandardCharsets.UTF_8)).isEqualTo(newerContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testPlagiarismViewWithoutStoredCommitUsesLatestSubmissionBeforeTheCheck() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);
        String submittedContent = "content submitted before the check";
        String submittedCommit = pushCommitFromLocalClone(submittedContent);
        programmingExerciseUtilService.createProgrammingSubmission(participation, false, submittedCommit);
        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2", null);
        pushCommitFromLocalClone("content pushed after the check");

        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
        assertThat(new String(file, StandardCharsets.UTF_8)).isEqualTo(submittedContent);
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsKey(currentLocalFileName);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testPlagiarismViewWithoutAnyCommitBeforeTheCheckIsRefusedForStudent() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);
        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2", null);
        // a submission that came in after the check must not be shown
        programmingExerciseUtilService.createProgrammingSubmission(participation, false, pushCommitFromLocalClone("content submitted after the check"));

        request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.FORBIDDEN, byte[].class, fileParams(currentLocalFileName));
        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.FORBIDDEN, String.class, FileType.class);

        // staff keeps reading the live repository
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, fileParams(currentLocalFileName));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testCannotGetFileAsDifferentStudentWithRelevantPlagiarismCaseBeforeExerciseDueDate() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().plusHours(1));
        programmingExerciseRepository.save(programmingExercise);

        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2");

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.FORBIDDEN, byte[].class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCanGetFileAsInstructorWithRelevantPlagiarismCaseBeforeExerciseDueDate() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().plusHours(1));
        programmingExerciseRepository.save(programmingExercise);

        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2");

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, params);
        assertThat(file).isNotEmpty();
        assertThat(new String(file)).isEqualTo(currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFileAsInstructorWithRelevantPlagiarismCaseAfterExam() throws Exception {
        programmingExercise = createProgrammingExerciseForExam();
        Exam exam = programmingExercise.getExerciseGroup().getExam();

        // The calculated exam end date (startDate of exam + workingTime of studentExam (7200 seconds))
        // should be in the past for this test.
        exam.setStartDate(ZonedDateTime.now().minusHours(4));
        exam.setEndDate(ZonedDateTime.now().minusHours(1));
        examRepository.save(exam);

        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student2", TEST_PREFIX + "student1");

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, params);
        assertThat(file).isNotEmpty();
        assertThat(new String(file)).isEqualTo(currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFileWithRelevantPlagiarismCaseAfterExam() throws Exception {
        programmingExercise = createProgrammingExerciseForExam();
        Exam exam = programmingExercise.getExerciseGroup().getExam();

        // The calculated exam end date (startDate of exam + workingTime of studentExam (7200 seconds))
        // should be in the past for this test.
        exam.setStartDate(ZonedDateTime.now().minusHours(4));
        exam.setEndDate(ZonedDateTime.now().minusHours(1));
        examRepository.save(exam);

        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student2", TEST_PREFIX + "student1");

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file-plagiarism-view", HttpStatus.OK, byte[].class, params);
        assertThat(file).isNotEmpty();
        assertThat(new String(file)).isEqualTo(currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFilesWithRelevantPlagiarismCaseAfterExam_forbidden() throws Exception {
        programmingExercise = createProgrammingExerciseForExam();
        Exam exam = programmingExercise.getExerciseGroup().getExam();

        // The calculated exam end date (startDate of exam + workingTime of studentExam (7200 seconds))
        // should be in the past for this test.
        exam.setStartDate(ZonedDateTime.now().minusHours(3));
        exam.setEndDate(ZonedDateTime.now().minusHours(1));
        examRepository.save(exam);

        // student1 is NOT notified yet.
        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student1", TEST_PREFIX + "student2");

        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.FORBIDDEN, String.class, FileType.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFilesWithRelevantPlagiarismCaseAfterExam() throws Exception {
        programmingExercise = createProgrammingExerciseForExam();
        Exam exam = programmingExercise.getExerciseGroup().getExam();

        // The calculated exam end date (startDate of exam + workingTime of studentExam (7200 seconds))
        // should be in the past for this test.
        exam.setStartDate(ZonedDateTime.now().minusHours(4));
        exam.setEndDate(ZonedDateTime.now().minusHours(1));
        examRepository.save(exam);

        // student1 is notified.
        addPlagiarismCaseToProgrammingExercise(TEST_PREFIX + "student2", TEST_PREFIX + "student1");

        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files-plagiarism-view", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).isNotEmpty();

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + key)).exists();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFile_shouldThrowException() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", "does-not-exist.txt");
        var file = request.get(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.NOT_FOUND, byte[].class, params);
        assertThat(file).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateFile() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", "newFile");
        request.postWithoutResponseBody(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.OK, params);
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsKey("newFile");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateFolder() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("folder", "newFolder");
        request.postWithoutResponseBody(participationsBaseUrl + participation.getId() + "/repository/folder", HttpStatus.OK, params);
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsEntry("newFolder", FileType.FOLDER);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testRenameFile() throws Exception {
        String newLocalFileName = "newFileName";
        FileMove fileMove = new FileMove(currentLocalFileName, newLocalFileName);
        request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/rename-file", fileMove, HttpStatus.OK, null);
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).doesNotContainKey(currentLocalFileName).containsKey(newLocalFileName);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testRenameFolder() throws Exception {
        String newLocalFolderName = "newFolderName";
        FileMove fileMove = new FileMove(currentLocalFolderName, newLocalFolderName);
        request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/rename-file", fileMove, HttpStatus.OK, null);
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).doesNotContainKey(currentLocalFolderName).containsEntry(newLocalFolderName, FileType.FOLDER);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateFile_withInvalidName_isRejected() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFolderName + "/.git");
        request.postWithoutResponseBody(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.BAD_REQUEST, params);
        // The file listing leaves such entries out, so the working copy itself is checked.
        assertThat(checkoutPathOf(participation).resolve(currentLocalFolderName).resolve(".git")).doesNotExist();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateFolder_withInvalidName_isRejected() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("folder", currentLocalFolderName + "/.git");
        request.postWithoutResponseBody(participationsBaseUrl + participation.getId() + "/repository/folder", HttpStatus.BAD_REQUEST, params);
        assertThat(checkoutPathOf(participation).resolve(currentLocalFolderName).resolve(".git")).doesNotExist();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testRenameFile_toInvalidName_isRejected() throws Exception {
        String nestedFile = currentLocalFolderName + "/content.txt";
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", nestedFile);
        request.postWithoutResponseBody(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.OK, params);

        FileMove fileMove = new FileMove(nestedFile, ".git");
        request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/rename-file", fileMove, HttpStatus.BAD_REQUEST, null);

        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsKey(nestedFile);
        assertThat(checkoutPathOf(participation).resolve(currentLocalFolderName).resolve(".git")).doesNotExist();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "studentscm", roles = "USER")
    void testGetFiles_forParticipationWithAnotherLogin_usesItsOwnFolder() throws Exception {
        String login = TEST_PREFIX + "studentscm";
        userUtilService.addStudentToCourse(login, course);
        var slug = (programmingExercise.getProjectKey() + "-" + login).toLowerCase(Locale.ROOT);
        createRepositoryForSlug(slug);
        var otherParticipation = participationUtilService.addStudentParticipationForProgrammingExerciseForLocalRepo(programmingExercise, login, URI.create(buildLocalVcUri(slug)));

        var files = request.getMap(participationsBaseUrl + otherParticipation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);

        assertThat(files).containsKey(currentLocalFileName);
        Path checkoutPath = checkoutPathOf(otherParticipation);
        assertThat(checkoutPath).hasFileName(slug);
        assertThat(checkoutPath.resolve(".git")).isDirectory();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDeleteFile() throws Exception {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        request.delete(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.OK, params);
        var files = request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).doesNotContainKey(currentLocalFileName);
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCommitChanges() throws Exception {
        var receivedStatusBeforeCommit = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
        assertThat(receivedStatusBeforeCommit.repositoryStatus()).hasToString("UNCOMMITTED_CHANGES");
        request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/commit", null, HttpStatus.OK, null);
        var receivedStatusAfterCommit = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
        assertThat(receivedStatusAfterCommit.repositoryStatus()).hasToString("CLEAN");
        var testRepoCommits = studentRepository.workingCopyCommits();
        assertThat(testRepoCommits).hasSize(1);
        assertThat(userUtilService.getUserByLogin(TEST_PREFIX + "student1").getName()).isEqualTo(testRepoCommits.getFirst().getAuthorIdent().getName());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSaveFilesRejectsArchivedParticipation(boolean commit) throws Exception {
        try (var checkout = gitService.getOrCheckoutRepository(participation.getVcsRepositoryUri(), true, false)) {
            var file = checkout.getWorkTree().toPath().resolve(currentLocalFileName);
            var originalContent = Files.readString(file);
            var originalHead = checkout.resolve("HEAD");
            assertThat(RepositoryArchive.archive(studentRepository.bareRepositoryPath())).isTrue();

            request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=" + commit, getFileSubmissions("updatedFileContent"), HttpStatus.FORBIDDEN);

            assertThat(Files.readString(file)).isEqualTo(originalContent);
            assertThat(checkout.resolve("HEAD")).isEqualTo(originalHead);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSaveFiles() throws Exception {
        assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + currentLocalFileName)).exists();
        request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=false", getFileSubmissions("updatedFileContent"), HttpStatus.OK);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var updatedFile = request.get(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.OK, byte[].class, params);
        assertThat(new String(updatedFile, StandardCharsets.UTF_8)).isEqualTo("updatedFileContent");
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSaveFilesAndCommit() throws Exception {
        assertThat(Path.of(studentRepository.workingCopyPath().toFile() + "/" + currentLocalFileName)).exists();

        var receivedStatusBeforeCommit = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
        assertThat(receivedStatusBeforeCommit.repositoryStatus()).hasToString("UNCOMMITTED_CHANGES");

        request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=true", getFileSubmissions("updatedFileContent"), HttpStatus.OK);

        var receivedStatusAfterCommit = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
        assertThat(receivedStatusAfterCommit.repositoryStatus()).hasToString("CLEAN");

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var updatedFile = request.get(participationsBaseUrl + participation.getId() + "/repository/file", HttpStatus.OK, byte[].class, params);
        assertThat(new String(updatedFile, StandardCharsets.UTF_8)).isEqualTo("updatedFileContent");

        var testRepoCommits = studentRepository.workingCopyCommits();
        assertThat(testRepoCommits).hasSize(1);
        assertThat(userUtilService.getUserByLogin(TEST_PREFIX + "student1").getName()).isEqualTo(testRepoCommits.getFirst().getAuthorIdent().getName());
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSaveFilesAfterDueDateAsInstructor() throws Exception {
        // Instructors should be able to push to their personal assignment repository after the due date of the exercise has passed.
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExerciseRepository.save(programmingExercise);

        ProgrammingExerciseStudentParticipation instructorAssignmentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "instructor1");
        request.put(participationsBaseUrl + instructorAssignmentParticipation.getId() + "/repository/files?commit=true", List.of(), HttpStatus.OK);
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testUpdateParticipationFiles_cannotAccessParticipation() throws Exception {
        // student2 should not have access to student1's participation.
        request.put(participationsBaseUrl + participation.getId() + "/repository/files", List.of(), HttpStatus.FORBIDDEN);
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testPullChanges() throws Exception {
        String fileName = "remoteFile";

        // Create a commit for the local and the remote repository
        request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/commit", null, HttpStatus.OK, null);
        LocalVCRepositoryUri repositoryUri = new LocalVCRepositoryUri(participation.getRepositoryUri());
        Path remoteClonePath = tempFileUtilService.createTempDirectory("repositoryintegration-remote-clone");
        try (Repository remoteRepository = gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, remoteClonePath, true, true);
                Git remoteGit = Git.wrap(remoteRepository)) {

            // Create file in the remote repository clone
            Path filePath = remoteRepository.getWorkTree().toPath().resolve(fileName);
            Files.createFile(filePath);

            // Check if the file exists in the remote repository clone and that it doesn't yet exist in the local repository
            assertThat(filePath).exists();
            assertThat(studentRepository.workingCopyPath().resolve(fileName)).doesNotExist();

            // Stage all changes, make a second commit and push it to origin from the remote clone
            remoteGit.add().setUpdate(true).addFilepattern(".").call();
            remoteGit.add().addFilepattern(".").call();
            GitService.commit(remoteGit).setMessage("TestCommit").setAllowEmpty(true).setCommitter("testname", "test@email").call();
            remoteGit.push().setRemote("origin").call();

            // Checks if the current commit is not equal on the local and the remote repository
            assertThat(studentRepository.workingCopyCommits().getFirst()).isNotEqualTo(studentRepository.bareRepositoryCommits().getFirst());

            // Execute the Rest call
            request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/pull", null, HttpStatus.OK, null);

            // Check if the current commit is the same on the local and the remote repository and if the file exists on the local repository
            assertThat(studentRepository.workingCopyCommits().getFirst()).isEqualTo(studentRepository.bareRepositoryCommits().getFirst());
            assertThat(studentRepository.workingCopyPath().resolve(fileName)).exists();
        }
        finally {
            FileUtils.deleteQuietly(remoteClonePath.toFile());
        }
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testResetToLastCommit() throws Exception {
        String fileName = "testFile";
        LocalVCRepositoryUri repositoryUri = new LocalVCRepositoryUri(participation.getRepositoryUri());
        Path remoteClonePath = tempFileUtilService.createTempDirectory("repositoryintegration-reset-remote");
        try (Repository remoteRepository = gitService.getOrCheckoutRepositoryWithLocalPath(repositoryUri, remoteClonePath, true, true);
                Git remoteGit = Git.wrap(remoteRepository)) {

            // Check status of git before the commit
            var receivedStatusBeforeCommit = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
            assertThat(receivedStatusBeforeCommit.repositoryStatus()).hasToString("UNCOMMITTED_CHANGES");

            // Create a commit for the local and the remote repository
            request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/commit", null, HttpStatus.OK, null);

            // Check status of git after the commit
            var receivedStatusAfterCommit = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
            assertThat(receivedStatusAfterCommit.repositoryStatus()).hasToString("CLEAN");

            // Create file in the local repository and commit it
            Path localFilePath = studentRepository.workingCopyPath().resolve(fileName);
            var localFile = Files.createFile(localFilePath).toFile();
            // write content to the created file
            FileUtils.write(localFile, "local", Charset.defaultCharset());
            studentRepository.workingCopy().add().setUpdate(true).addFilepattern(".").call();
            studentRepository.workingCopy().add().addFilepattern(".").call();
            GitService.commit(studentRepository.workingCopy()).setMessage("local").call();

            // Create file in the remote repository clone and commit it
            Path remoteFilePath = remoteRepository.getWorkTree().toPath().resolve(fileName);
            var remoteFile = Files.createFile(remoteFilePath).toFile();
            // write content to the created file
            FileUtils.write(remoteFile, "remote", Charset.defaultCharset());
            remoteGit.add().setUpdate(true).addFilepattern(".").call();
            remoteGit.add().addFilepattern(".").call();
            GitService.commit(remoteGit).setMessage("remote").call();
            remoteGit.push().setRemote("origin").call();

            // Merge the two and a conflict will occur
            studentRepository.workingCopy().fetch().setRemote("origin").call();
            List<Ref> refs = studentRepository.workingCopy().branchList().setListMode(ListBranchCommand.ListMode.REMOTE).call();
            var result = studentRepository.workingCopy().merge().include(refs.getFirst().getObjectId()).setStrategy(MergeStrategy.RESOLVE).call();
            var status = studentRepository.workingCopy().status().call();
            assertThat(status.getConflicting()).isNotEmpty();
            assertThat(result.getMergeStatus()).isEqualTo(MergeResult.MergeStatus.CONFLICTING);

            // Execute the reset Rest call
            request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/reset", null, HttpStatus.OK, null);

            // Check the git status after the reset
            status = studentRepository.workingCopy().status().call();
            assertThat(status.getConflicting()).isEmpty();
            assertThat(studentRepository.workingCopyCommits().getFirst()).isEqualTo(studentRepository.bareRepositoryCommits().getFirst());
            var receivedStatusAfterReset = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
            assertThat(receivedStatusAfterReset.repositoryStatus()).hasToString("CLEAN");
        }
        finally {
            FileUtils.deleteQuietly(remoteClonePath.toFile());
        }
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStatus() throws Exception {
        var receivedStatusBeforeCommit = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);

        // The current status is "uncommited changes", since we added files and folders, but we didn't commit yet
        assertThat(receivedStatusBeforeCommit.repositoryStatus()).hasToString("UNCOMMITTED_CHANGES");

        // Perform a commit to check if the status changes
        request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/commit", null, HttpStatus.OK, null);

        // Check if the status of git is "clean" after the commit
        var receivedStatusAfterCommit = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
        assertThat(receivedStatusAfterCommit.repositoryStatus()).hasToString("CLEAN");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogsNoSubmission() throws Exception {
        var receivedLogs = request.get(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, List.class);
        assertThat(receivedLogs).isNotNull().isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogsWithSubmissionBuildSuccessful() throws Exception {
        programmingExerciseUtilService.createProgrammingSubmission(participation, false);
        var buildLogs = request.get(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, List.class);
        assertThat(buildLogs).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogsWithManualResult() throws Exception {
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true);
        participationUtilService.addResultToSubmission(submission, AssessmentType.SEMI_AUTOMATIC);
        var storedLogs = buildLogEntryService.saveBuildLogs(logs, submission, submission.getLatestResult());
        var receivedLogs = request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, BuildLogEntry.class);
        assertThat(receivedLogs).hasSize(2);
        assertLogsContent(receivedLogs, storedLogs);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogs() throws Exception {
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true);
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC);
        var storedLogs = buildLogEntryService.saveBuildLogs(logs, submission, submission.getLatestResult());
        var receivedLogs = request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, BuildLogEntry.class);
        assertThat(receivedLogs).hasSize(2);
        assertLogsContent(receivedLogs, storedLogs);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogsForMultipleResultsOfOneSubmission() throws Exception {
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true);
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC);
        var firstResult = submission.getLatestResult();
        var firstLog = new BuildLogEntry(ZonedDateTime.now(), "first failed result");
        firstLog.setContainerName("first_private_checks");
        buildLogEntryService.saveBuildLogs(List.of(firstLog), submission, firstResult);

        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC);
        var secondResult = submission.getLatestResult();
        var secondLogs = List.of(new BuildLogEntry(ZonedDateTime.now().plusSeconds(1), "second failed result"));
        buildLogEntryService.saveBuildLogs(secondLogs, submission, secondResult);

        String firstResponse = request.get(participationsBaseUrl + participation.getId() + "/buildlogs?resultId=" + firstResult.getId(), HttpStatus.OK, String.class);
        assertThat(firstResponse).doesNotContain("containerName", "first_private_checks");
        List<BuildLogEntry> firstReceivedLogs = objectMapper.readValue(firstResponse, new TypeReference<>() {
        });
        var secondReceivedLogs = request.getList(participationsBaseUrl + participation.getId() + "/buildlogs?resultId=" + secondResult.getId(), HttpStatus.OK, BuildLogEntry.class);
        var latestReceivedLogs = request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, BuildLogEntry.class);

        assertThat(firstReceivedLogs).extracting(BuildLogEntry::getLog).containsExactly("first failed result");
        assertThat(secondReceivedLogs).extracting(BuildLogEntry::getLog).containsExactly("second failed result");
        assertThat(latestReceivedLogs).extracting(BuildLogEntry::getLog).containsExactly("second failed result");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogsHideContainerNamesFromStudents() throws Exception {
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true);
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC);
        var result = submission.getLatestResult();
        var entry = new BuildLogEntry(ZonedDateTime.now(), "compilation failed");
        entry.setContainerName("private_checks");
        buildLogEntryService.saveBuildLogs(List.of(entry), submission, result);

        var url = participationsBaseUrl + participation.getId() + "/buildlogs";
        for (String endpoint : List.of(url, url + "?resultId=" + result.getId())) {
            String response = request.get(endpoint, HttpStatus.OK, String.class);
            assertThat(response).contains("compilation failed").doesNotContain("containerName", "private_checks");
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testBuildLogsKeepContainerNamesForStaff() throws Exception {
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true);
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC);
        var entry = new BuildLogEntry(ZonedDateTime.now(), "compilation failed");
        entry.setContainerName("private_checks");
        buildLogEntryService.saveBuildLogs(List.of(entry), submission, submission.getLatestResult());

        String response = request.get(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, String.class);
        assertThat(response).contains("compilation failed", "containerName", "private_checks");
    }

    /**
     * The build-log route is annotated {@code @AllowedTools(ToolTokenType.SCORPIO)} and read by the out-of-repo
     * IntelliJ plugin, so its payload must stay a superset of the entity payload it replaced — {@code id} included.
     * The raw key set is asserted because deserializing into the entity would hide a dropped key.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogs_keepsTheScorpioKeySet() throws Exception {
        var submission = programmingExerciseUtilService.createProgrammingSubmission(participation, true);
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC);
        buildLogEntryService.saveBuildLogs(logs, submission, submission.getLatestResult());

        String response = request.get(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, String.class);
        List<Map<String, Object>> body = objectMapper.readValue(response, new TypeReference<>() {
        });

        assertThat(body).isNotEmpty();
        assertThat(body).allSatisfy(entry -> assertThat(entry).containsOnlyKeys("id", "time", "log"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetBuildLogs_cannotAccessParticipation() throws Exception {
        // student2 should not have access to student1's participation.
        request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.FORBIDDEN, BuildLogEntry.class);
    }

    /**
     * Asserts against what the store actually wrote rather than against the fixtures: a stored entry is truncated, and a multi-line one is written as several entries, so the
     * fixtures are no longer what a read returns.
     */
    private void assertLogsContent(List<BuildLogEntry> receivedLogs, List<BuildLogEntry> expectedLogs) {
        for (int i = 0; i < receivedLogs.size(); i++) {
            assertThat(receivedLogs.get(i).getLog()).isEqualTo(expectedLogs.get(i).getLog());
            // When serializing and deserializing the logs, the time of each BuildLogEntry is converted to UTC.
            // Convert the time in the logs set up above to UTC and round it to milliseconds for comparison.
            ZonedDateTime expectedTime = ZonedDateTime.ofInstant(expectedLogs.get(i).getTime().truncatedTo(ChronoUnit.MILLIS).toInstant(), ZoneId.of("UTC"));
            ZonedDateTime actualTime = receivedLogs.get(i).getTime().truncatedTo(ChronoUnit.MILLIS);
            assertThat(actualTime).isCloseTo(expectedTime, within(1, ChronoUnit.MILLIS));
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogsFromDatabase() throws Exception {
        var submission = new ProgrammingSubmission();
        submission.setSubmissionDate(ZonedDateTime.now().minusMinutes(4));
        submission.setSubmitted(true);
        submission.setCommitHash(TestConstants.COMMIT_HASH_STRING);
        submission.setType(SubmissionType.MANUAL);
        submission.setBuildFailed(true);

        List<BuildLogEntry> buildLogEntries = new ArrayList<>();
        buildLogEntries.add(new BuildLogEntry(ZonedDateTime.now(), "LogEntry1", submission));
        buildLogEntries.add(new BuildLogEntry(ZonedDateTime.now(), "LogEntry2", submission));
        buildLogEntries.add(new BuildLogEntry(ZonedDateTime.now(), "LogEntry3", submission));
        submission.setBuildLogEntries(new java.util.LinkedHashSet<>(buildLogEntries));
        programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, submission, TEST_PREFIX + "student1");

        var receivedLogs = request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, BuildLogEntry.class);
        assertThat(receivedLogs).hasSize(3).isEqualTo(buildLogEntries);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogsFromDatabaseForSpecificResults() throws Exception {
        // FIRST SUBMISSION
        var submission1 = new ProgrammingSubmission();
        submission1.setSubmissionDate(ZonedDateTime.now().minusMinutes(4));
        submission1.setSubmitted(true);
        submission1.setCommitHash("A");
        submission1.setType(SubmissionType.MANUAL);
        submission1.setBuildFailed(true);

        var submission1Logs = new ArrayList<BuildLogEntry>();
        submission1Logs.add(new BuildLogEntry(ZonedDateTime.now(), "Submission 1 - Log 1", submission1));
        submission1Logs.add(new BuildLogEntry(ZonedDateTime.now(), "Submission 1 - Log 2", submission1));

        submission1.setBuildLogEntries(new java.util.LinkedHashSet<>(submission1Logs));
        programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, submission1, TEST_PREFIX + "student1");
        var result1 = participationUtilService.addResultToSubmission(submission1, AssessmentType.AUTOMATIC).getFirstResult();

        // SECOND SUBMISSION
        var submission2 = new ProgrammingSubmission();
        submission2.setSubmissionDate(ZonedDateTime.now().minusMinutes(2));
        submission2.setSubmitted(true);
        submission2.setCommitHash("B");
        submission2.setType(SubmissionType.MANUAL);
        submission2.setBuildFailed(true);

        var submission2Logs = new ArrayList<BuildLogEntry>();
        submission2Logs.add(new BuildLogEntry(ZonedDateTime.now(), "Submission 2 - Log 1", submission2));
        submission2Logs.add(new BuildLogEntry(ZonedDateTime.now(), "Submission 2 - Log 2", submission2));

        submission2.setBuildLogEntries(new java.util.LinkedHashSet<>(submission2Logs));
        programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, submission2, TEST_PREFIX + "student1");
        var result2 = participationUtilService.addResultToSubmission(submission2, AssessmentType.AUTOMATIC).getFirstResult();

        // Specify to use result1
        var receivedLogs1 = request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, BuildLogEntry.class,
                parameters(Map.of("resultId", result1.getId())));
        assertThat(receivedLogs1).isEqualTo(submission1Logs);

        // Specify to use result2
        var receivedLogs2 = request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, BuildLogEntry.class,
                parameters(Map.of("resultId", result2.getId())));
        assertThat(receivedLogs2).isEqualTo(submission2Logs);

        // Without parameters, the latest submission must be used
        var receivedLogsLatest = request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.OK, BuildLogEntry.class);
        assertThat(receivedLogsLatest).isEqualTo(submission2Logs);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBuildLogsFromDatabaseForSpecificResults_otherParticipation() throws Exception {
        var result = participationUtilService.addProgrammingParticipationWithResultForExercise(programmingExercise, TEST_PREFIX + "tutor1");
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(result, (StudentParticipation) result.getSubmission().getParticipation(), "xyz");

        request.getList(participationsBaseUrl + participation.getId() + "/buildlogs", HttpStatus.FORBIDDEN, BuildLogEntry.class, parameters(Map.of("resultId", result.getId())));
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCommitChangesAllowedForPracticeModeAfterDueDate() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(null);
        programmingExercise.setAssessmentType(AssessmentType.MANUAL);
        programmingExerciseRepository.save(programmingExercise);

        participation.setPracticeMode(true);
        studentParticipationRepository.save(participation);

        testCommitChanges();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSaveFilesInPracticeMode_afterCourseEnd_isForbiddenForTheOwnerAndInstructors() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(null);
        programmingExerciseRepository.save(programmingExercise);
        participation.setPracticeMode(true);
        studentParticipationRepository.save(participation);
        String url = participationsBaseUrl + participation.getId() + "/repository/files?commit=false";

        request.put(url, getFileSubmissions("beforeCourseEnd"), HttpStatus.OK);

        course.setEndDate(ZonedDateTime.now().minusMinutes(1));
        courseRepository.save(course);

        request.put(url, getFileSubmissions("afterCourseEnd"), HttpStatus.FORBIDDEN);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.put(url, getFileSubmissions("afterCourseEnd"), HttpStatus.FORBIDDEN);
        request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/reset", null, HttpStatus.FORBIDDEN, null);

        // Reading is still possible, and the repository opens again as soon as the course end is extended
        request.getMap(participationsBaseUrl + participation.getId() + "/repository/files", HttpStatus.OK, String.class, FileType.class);
        course.setEndDate(ZonedDateTime.now().plusDays(1));
        courseRepository.save(course);
        request.put(url, getFileSubmissions("afterExtension"), HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSaveFilesOfTheGradedParticipation_afterCourseEnd_isNotAffected() throws Exception {
        course.setEndDate(ZonedDateTime.now().minusMinutes(1));
        courseRepository.save(course);

        request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=false", getFileSubmissions("gradedWork"), HttpStatus.OK);
    }

    private void assertUnchangedRepositoryStatusForForbiddenReset(boolean ensureUncommittedChanges) throws Exception {
        if (ensureUncommittedChanges) {
            userUtilService.changeUser(TEST_PREFIX + "student1");
            request.put(participationsBaseUrl + participation.getId() + "/repository/files?commit=false", getFileSubmissions("updatedFileContent"), HttpStatus.OK);
            userUtilService.changeUser(TEST_PREFIX + "tutor1");
        }

        var receivedStatusBeforeReset = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
        request.postWithoutLocation(participationsBaseUrl + participation.getId() + "/repository/reset", null, HttpStatus.FORBIDDEN, null);
        var receivedStatusAfterReset = request.get(participationsBaseUrl + participation.getId() + "/repository", HttpStatus.OK, RepositoryStatusDTO.class);
        assertThat(receivedStatusAfterReset.repositoryStatus()).hasToString(receivedStatusBeforeReset.repositoryStatus().name());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testResetNotAllowedBeforeDueDate() throws Exception {
        programmingExercise.setReleaseDate(ZonedDateTime.now().minusHours(2));
        programmingExercise.setDueDate(ZonedDateTime.now().plusHours(1));
        programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(null);
        programmingExercise.setAssessmentType(AssessmentType.AUTOMATIC);
        programmingExerciseRepository.save(programmingExercise);

        assertUnchangedRepositoryStatusForForbiddenReset(true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testResetNotAllowedForExamBeforeDueDate() throws Exception {
        programmingExercise = createProgrammingExerciseForExam();
        // A tutor is not allowed to reset the repository during the exam time
        assertUnchangedRepositoryStatusForForbiddenReset(false);
    }

    private ProgrammingExercise createProgrammingExerciseForExam() {
        // Create an exam programming exercise
        var programmingExercise = programmingExerciseUtilService.addEnrolledCourseExamExerciseGroupWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        programmingExerciseRepository.save(programmingExercise);
        participation.setExercise(programmingExercise);
        studentParticipationRepository.save(participation);
        // Create an exam which has already started
        Exam exam = examRepository.findByIdElseThrow(programmingExercise.getExerciseGroup().getExam().getId());
        exam.setStartDate(ZonedDateTime.now().minusHours(1));
        examRepository.save(exam);
        var studentExam = examUtilService.addStudentExam(exam);
        studentExam.setWorkingTime(7200); // 2 hours
        studentExam.setUser(participation.getStudent().orElseThrow());
        studentExam.addExercise(programmingExercise);
        studentExamRepository.save(studentExam);
        return programmingExercise;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFindStudentParticipation() {
        var response = studentParticipationRepository.findById(participation.getId());
        assertThat(response).isPresent();
        assertThat(response.get().getId()).isEqualTo(participation.getId());
    }

    private void initializeInstructorRepositories() throws Exception {
        programmingExercise = programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(programmingExercise);
        programmingExercise = programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(programmingExercise);
        programmingExercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(programmingExercise.getId());

        var templateSlug = programmingExercise.generateRepositoryName(RepositoryType.TEMPLATE);
        templateRepository = createRepositoryForSlug(templateSlug);
        updateTemplateParticipationUri(templateSlug);

        var solutionSlug = programmingExercise.generateRepositoryName(RepositoryType.SOLUTION);
        solutionRepository = createRepositoryForSlug(solutionSlug);
        updateSolutionParticipationUri(solutionSlug);

        var testsSlug = programmingExercise.generateRepositoryName(RepositoryType.TESTS);
        testsRepository = createRepositoryForSlug(testsSlug);
        programmingExercise.setTestRepositoryUri(buildLocalVcUri(testsSlug));
        programmingExerciseRepository.save(programmingExercise);
    }

    private void initializeStudentParticipation() throws Exception {
        var studentSlug = (programmingExercise.getProjectKey() + "-" + studentLogin).toLowerCase(Locale.ROOT);
        studentRepository = createRepositoryForSlug(studentSlug);
        studentFilePath = studentRepository.workingCopyPath().resolve(currentLocalFileName);
        participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, studentLogin);
        // Update participation URI to use the correct port
        participation.setRepositoryUri(buildLocalVcUri(studentSlug));
        studentParticipationRepository.save(participation);
    }

    private LocalVCTestRepository createRepositoryForSlug(String repositorySlug) throws Exception {
        var repo = RepositoryExportTestUtil.trackRepository(localVCLocalCITestService.createRepositoryWithWorkingCopy(projectKey, repositorySlug));
        seedRepositoryWithDefaultContent(repo);
        return repo;
    }

    private void seedRepositoryWithDefaultContent(LocalVCTestRepository repository) throws Exception {
        Path workingDir = repository.workingCopyPath();
        Files.createDirectories(workingDir);

        FileUtils.writeStringToFile(workingDir.resolve(currentLocalFileName).toFile(), currentLocalFileContent, StandardCharsets.UTF_8);
        FileUtils.writeByteArrayToFile(workingDir.resolve(currentLocalFileName + ".jar").toFile(), currentLocalBinaryFileContent);
        // .sh is on the binary extension list but is plain text, so it must survive when binaries are not omitted
        FileUtils.writeStringToFile(workingDir.resolve(textFileWithBinaryExtensionName).toFile(), textFileWithBinaryExtensionContent, StandardCharsets.UTF_8);
        Path folderPath = workingDir.resolve(currentLocalFolderName);
        Files.createDirectories(folderPath);
        FileUtils.writeStringToFile(folderPath.resolve(".keep").toFile(), "", java.nio.charset.StandardCharsets.UTF_8);

        repository.workingCopy().add().addFilepattern(".").call();
        GitService.commit(repository.workingCopy()).setMessage("Initial commit for " + currentLocalFileName).call();
        repository.workingCopy().push().setRemote("origin").call();
    }

    private void updateTemplateParticipationUri(String repositorySlug) {
        var templateParticipation = programmingExercise.getTemplateParticipation();
        templateParticipation.setRepositoryUri(buildLocalVcUri(repositorySlug));
        templateProgrammingExerciseParticipationRepository.save(templateParticipation);
    }

    private void updateSolutionParticipationUri(String repositorySlug) {
        var solutionParticipation = programmingExercise.getSolutionParticipation();
        solutionParticipation.setRepositoryUri(buildLocalVcUri(repositorySlug));
        solutionProgrammingExerciseParticipationRepository.save(solutionParticipation);
    }

    private String buildLocalVcUri(String repositorySlug) {
        return localVCLocalCITestService.buildLocalVCUri(null, null, projectKey, repositorySlug);
    }

    private void synchronizeWithRemote(LocalVCTestRepository repository) throws Exception {
        repository.workingCopy().fetch().setRemote("origin").call();
        repository.workingCopy().reset().setMode(ResetCommand.ResetType.HARD).setRef("origin/" + defaultBranch).call();
    }

    private void deleteExistingProject(String normalizedProjectKey) {
        try {
            versionControlService.deleteProject(normalizedProjectKey);
        }
        catch (Exception ex) {
            log.warn("Failed to delete LocalVC project {} before test execution", normalizedProjectKey, ex);
        }
    }

    private Path checkoutPathOf(ProgrammingExerciseStudentParticipation studentParticipation) {
        return gitService.getDefaultLocalCheckOutPathOfRepo(studentParticipation.getVcsRepositoryUri());
    }

    private List<FileSubmission> getFileSubmissions(String fileContent) {
        List<FileSubmission> fileSubmissions = new ArrayList<>();
        FileSubmission fileSubmission = new FileSubmission();
        fileSubmission.setFileName(currentLocalFileName);
        fileSubmission.setFileContent(fileContent);
        fileSubmissions.add(fileSubmission);
        return fileSubmissions;
    }

    private void validateFilesExcludeGitAndFolders(Map<String, ?> files, boolean excludeFolders) {
        // Ensure we only exclude the actual .git directory (not files like .gitignore)
        assertThat(files.keySet()).noneMatch(path -> path.equals(".git") || path.startsWith(".git/") || path.startsWith(".git\\") || path.contains("/.git/")
                || path.contains("\\.git\\") || path.endsWith("/.git") || path.endsWith("\\.git"));

        if (excludeFolders) {
            assertThat(files.keySet()).doesNotContain(currentLocalFolderName);
        }
    }
}
