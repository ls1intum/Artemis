package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.ListBranchCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.merge.MergeStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.programming.domain.FileType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.dto.FileMove;
import de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTO;
import de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTOType;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.programming.web.repository.FileSubmission;

class TestRepositoryResourceIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "testrepositoryresourceint";

    private ProgrammingExercise programmingExercise;

    private final String currentLocalFileName = "currentFileName";

    private final String currentLocalFileContent = "testContent";

    private final String currentLocalFolderName = "currentFolderName";

    private LocalVCTestRepository testRepo;

    @BeforeEach
    void setup() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);

        // Seed a LocalVC-compatible repository for the TESTS repo
        var testsSlug = programmingExercise.getProjectKey().toLowerCase(Locale.ROOT) + "-" + RepositoryType.TESTS.getName();
        testRepo = RepositoryExportTestUtil.seedBareRepository(localVCLocalCITestService, programmingExercise.getProjectKey(), testsSlug, null);

        // add file to the repository folder
        Path filePath = Path.of(testRepo.workingCopyPath().toFile() + "/" + currentLocalFileName);
        var file = Files.createFile(filePath).toFile();
        // write content to the created file
        FileUtils.write(file, currentLocalFileContent, Charset.defaultCharset());

        // add folder to the repository folder and ensure it is tracked by Git
        filePath = Path.of(testRepo.workingCopyPath().toFile() + "/" + currentLocalFolderName);
        Files.createDirectory(filePath);
        Path keepFile = filePath.resolve(".keep");
        FileUtils.writeStringToFile(keepFile.toFile(), "tracked folder", java.nio.charset.StandardCharsets.UTF_8);

        RepositoryExportTestUtil.wireRepositoryToExercise(localVCLocalCITestService, programmingExercise, RepositoryType.TESTS, testsSlug);

        // Commit and push initial state so LocalVC-backed controller clones see the content
        testRepo.workingCopy().add().addFilepattern(".").call();
        GitService.commit(testRepo.workingCopy()).setMessage("seed initial content").call();
        testRepo.workingCopy().push().setRemote("origin").call();
    }

    @AfterEach
    void tearDown() throws IOException {
        RepositoryExportTestUtil.cleanupTrackedRepositories();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFiles() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        var files = request.getMap("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).isNotEmpty();

        // Check if all files exist
        for (String key : files.keySet()) {
            assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + key)).exists();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFilesAsStudent_accessForbidden() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        request.getMap("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files", HttpStatus.FORBIDDEN, String.class, FileType.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetFilesAsStudent_forbiddenBeforeTheExerciseIsLoaded() throws Exception {
        // a missing exercise would answer 404, so the 403 shows that the role in the exercise is checked before the exercise is loaded
        request.getMap("/api/programming/programming-exercises/-1/test-repository/files", HttpStatus.FORBIDDEN, String.class, FileType.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetFile() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var file = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, byte[].class, params);
        assertThat(file).isNotEmpty();
        assertThat(new String(file)).isEqualTo(currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateFile() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/newFile")).doesNotExist();
        params.add("file", "newFile");
        request.postWithoutResponseBody("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, params);
        var getParams = new LinkedMultiValueMap<String, String>();
        getParams.add("file", "newFile");
        request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, byte[].class, getParams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateFile_alreadyExists() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", "newFile");

        request.postWithoutResponseBody("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, params);
        request.postWithoutResponseBody("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.BAD_REQUEST, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateFile_invalidRepository() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", ".git/config");

        request.postWithoutResponseBody("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.BAD_REQUEST, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateFolder() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/newFolder")).doesNotExist();
        params.add("folder", "newFolder");
        request.postWithoutResponseBody("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/folder", HttpStatus.OK, params);
        var files = request.getMap("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).containsEntry("newFolder", FileType.FOLDER);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRenameFile() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        assertThat((Path.of(testRepo.workingCopyPath().toFile() + "/" + currentLocalFileName))).exists();
        String newLocalFileName = "newFileName";
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + newLocalFileName)).doesNotExist();
        FileMove fileMove = new FileMove(currentLocalFileName, newLocalFileName);
        request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/rename-file", fileMove, HttpStatus.OK, null);
        var filesAfter = request.getMap("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files", HttpStatus.OK, String.class,
                FileType.class);
        assertThat(filesAfter).doesNotContainKey(currentLocalFileName).containsKey(newLocalFileName);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRenameFile_alreadyExists() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", "existingFile");
        request.postWithoutResponseBody("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, params);

        FileMove fileMove = new FileMove(currentLocalFileName, "existingFile");

        request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/rename-file", fileMove, HttpStatus.BAD_REQUEST,
                null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRenameFile_invalidExistingFile() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        FileMove fileMove = new FileMove("../malicious", "newName");

        request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/rename-file", fileMove, HttpStatus.BAD_REQUEST,
                null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRenameFolder() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + currentLocalFolderName)).exists();
        String newLocalFolderName = "newFolderName";
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + newLocalFolderName)).doesNotExist();
        FileMove fileMove = new FileMove(currentLocalFolderName, newLocalFolderName);
        request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/rename-file", fileMove, HttpStatus.OK, null);
        var filesAfterFolder = request.getMap("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files", HttpStatus.OK, String.class,
                FileType.class);
        assertThat(filesAfterFolder).doesNotContainKey(currentLocalFolderName).containsEntry(newLocalFolderName, FileType.FOLDER);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteFile() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + currentLocalFileName)).exists();
        params.add("file", currentLocalFileName);
        request.delete("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, params);
        request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.NOT_FOUND, byte[].class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteFile_nonExistingPath() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", "doesNotExist.txt");

        request.delete("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.BAD_REQUEST, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteFile_invalidFile() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", "../malicious");

        request.delete("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.BAD_REQUEST, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteFolder() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFolderName);

        request.delete("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, params);
        var files = request.getMap("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files", HttpStatus.OK, String.class, FileType.class);
        assertThat(files).doesNotContainKey(currentLocalFolderName);
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCommitChanges() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        var receivedStatusBeforeCommit = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                RepositoryStatusDTO.class);
        assertThat(receivedStatusBeforeCommit.repositoryStatus()).hasToString("UNCOMMITTED_CHANGES");
        request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/commit", null, HttpStatus.OK, null);
        var receivedStatusAfterCommit = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                RepositoryStatusDTO.class);
        assertThat(receivedStatusAfterCommit.repositoryStatus()).hasToString("CLEAN");
        var testRepoCommits = testRepo.workingCopyCommits();
        assertThat(testRepoCommits).hasSize(1);
        assertThat(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getName()).isEqualTo(testRepoCommits.getFirst().getAuthorIdent().getName());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testWriteOperations_afterCourseEnd_areForbiddenButReadingWorks() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        Course course = programmingExercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        String baseUrl = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository";
        var params = new LinkedMultiValueMap<String, String>();
        params.add("file", "fileAfterCourseEnd");

        course.setEndDate(ZonedDateTime.now().minusMinutes(1));
        courseRepository.save(course);

        request.postWithoutResponseBody(baseUrl + "/file", HttpStatus.FORBIDDEN, params);
        request.put(baseUrl + "/files?commit=false", getFileSubmissions(), HttpStatus.FORBIDDEN);
        request.postWithoutLocation(baseUrl + "/commit", null, HttpStatus.FORBIDDEN, null);
        request.postWithoutLocation(baseUrl + "/reset", null, HttpStatus.FORBIDDEN, null);
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/fileAfterCourseEnd")).doesNotExist();

        // Reading is not affected by the course end
        assertThat(request.getMap(baseUrl + "/files", HttpStatus.OK, String.class, FileType.class)).isNotEmpty();

        // Extending the course end opens the repository again
        course.setEndDate(ZonedDateTime.now().plusDays(1));
        courseRepository.save(course);
        request.postWithoutResponseBody(baseUrl + "/file", HttpStatus.OK, params);
    }

    private List<FileSubmission> getFileSubmissions() {
        List<FileSubmission> fileSubmissions = new ArrayList<>();
        FileSubmission fileSubmission = new FileSubmission();
        fileSubmission.setFileName(currentLocalFileName);
        fileSubmission.setFileContent("updatedFileContent");
        fileSubmissions.add(fileSubmission);
        return fileSubmissions;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSaveFiles() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + currentLocalFileName)).exists();
        request.put("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files?commit=false", getFileSubmissions(), HttpStatus.OK);
        var params = new LinkedMultiValueMap<String, String>();
        params.add("file", currentLocalFileName);
        var updated = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, byte[].class, params);
        assertThat(new String(updated)).isEqualTo("updatedFileContent");
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSaveFilesAndCommit() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + currentLocalFileName)).exists();

        var receivedStatusBeforeCommit = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                RepositoryStatusDTO.class);
        assertThat(receivedStatusBeforeCommit.repositoryStatus()).hasToString("UNCOMMITTED_CHANGES");

        request.put("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files?commit=true", getFileSubmissions(), HttpStatus.OK);

        var receivedStatusAfterCommit = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                RepositoryStatusDTO.class);
        assertThat(receivedStatusAfterCommit.repositoryStatus()).hasToString("CLEAN");

        Path filePath = Path.of(testRepo.workingCopyPath().toFile() + "/" + currentLocalFileName);
        assertThat(filePath).hasContent("updatedFileContent");

        var testRepoCommits = testRepo.workingCopyCommits();
        assertThat(testRepoCommits).hasSize(1);
        assertThat(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getName()).isEqualTo(testRepoCommits.getFirst().getAuthorIdent().getName());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testCreateFile_asEditor() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/newFile")).doesNotExist();
        params.add("file", "newFile");
        request.postWithoutResponseBody("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, params);
        var getParams = new LinkedMultiValueMap<String, String>();
        getParams.add("file", "newFile");
        request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, byte[].class, getParams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetFile_asTutor() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("file", currentLocalFileName);
        var file = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file", HttpStatus.OK, byte[].class, params);
        assertThat(new String(file)).isEqualTo(currentLocalFileContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSingleFileEndpointsRequireEditorRole() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        var base = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository";
        LinkedMultiValueMap<String, String> fileParams = new LinkedMultiValueMap<>();
        fileParams.add("file", "newFile");
        LinkedMultiValueMap<String, String> folderParams = new LinkedMultiValueMap<>();
        folderParams.add("folder", "newFolder");
        LinkedMultiValueMap<String, String> existingFileParams = new LinkedMultiValueMap<>();
        existingFileParams.add("file", currentLocalFileName);

        request.postWithoutResponseBody(base + "/file", HttpStatus.FORBIDDEN, fileParams);
        request.postWithoutResponseBody(base + "/folder", HttpStatus.FORBIDDEN, folderParams);
        request.postWithoutLocation(base + "/rename-file", new FileMove(currentLocalFileName, "renamedFile"), HttpStatus.FORBIDDEN, null);
        request.delete(base + "/file", HttpStatus.FORBIDDEN, existingFileParams);
        request.postWithoutResponseBody(base + "/commit", HttpStatus.FORBIDDEN, new LinkedMultiValueMap<>());
        request.postWithoutResponseBody(base + "/reset", HttpStatus.FORBIDDEN, new LinkedMultiValueMap<>());

        // read access for tutors remains available
        request.getMap(base + "/files", HttpStatus.OK, String.class, FileType.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSaveFiles_accessForbidden() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        // student1 should not have access to instructor1's tests repository even if they assume an INSTRUCTOR role.
        request.put("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files?commit=true", List.of(), HttpStatus.FORBIDDEN);
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPullChanges() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        String fileName = "remoteFile";

        // Create a commit for the local and the remote repository
        request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/commit", null, HttpStatus.OK, null);
        try (var remoteRepository = gitService.getExistingCheckedOutRepositoryByLocalPath(testRepo.bareRepositoryPath(), null)) {

            // Create file in the remote repository
            Path filePath = Path.of(testRepo.bareRepositoryPath().toFile() + "/" + fileName);
            Files.createFile(filePath);

            // Check if the file exists in the remote repository and that it doesn't yet exist in the local repository
            assertThat(Path.of(testRepo.bareRepositoryPath().toFile() + "/" + fileName)).exists();
            assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + fileName)).doesNotExist();

            // Stage all changes and make a second commit in the remote repository
            gitService.stageAllChanges(remoteRepository);
            GitService.commit(testRepo.bareRepository()).setMessage("TestCommit").setAllowEmpty(true).setCommitter("testname", "test@email").call();

            // Checks if the current commit is not equal on the local and the remote repository
            assertThat(testRepo.workingCopyCommits().getFirst()).isNotEqualTo(testRepo.bareRepositoryCommits().getFirst());

            // Execute the Rest call
            request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/pull", null, HttpStatus.OK, null);

            // Check if the current commit is the same on the local and the remote repository and if the file exists on the local repository
            assertThat(testRepo.workingCopyCommits().getFirst()).isEqualTo(testRepo.bareRepositoryCommits().getFirst());
            assertThat(Path.of(testRepo.workingCopyPath().toFile() + "/" + fileName)).exists();
        }
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testResetToLastCommit() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        String fileName = "testFile";
        try (var localRepo = gitService.getExistingCheckedOutRepositoryByLocalPath(testRepo.workingCopyPath(), null);
                var remoteRepo = gitService.getExistingCheckedOutRepositoryByLocalPath(testRepo.bareRepositoryPath(), null)) {

            // Check status of git before the commit
            var receivedStatusBeforeCommit = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                    RepositoryStatusDTO.class);
            assertThat(receivedStatusBeforeCommit.repositoryStatus()).hasToString("UNCOMMITTED_CHANGES");

            // Create a commit for the local and the remote repository
            request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/commit", null, HttpStatus.OK, null);

            // Check status of git after the commit
            var receivedStatusAfterCommit = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                    RepositoryStatusDTO.class);
            assertThat(receivedStatusAfterCommit.repositoryStatus()).hasToString("CLEAN");

            // Create file in the local repository and commit it
            Path localFilePath = Path.of(testRepo.workingCopyPath().toFile() + "/" + fileName);
            var localFile = Files.createFile(localFilePath).toFile();
            // write content to the created file
            FileUtils.write(localFile, "local", Charset.defaultCharset());
            gitService.stageAllChanges(localRepo);
            GitService.commit(testRepo.workingCopy()).setMessage("local").call();

            // Create file in the remote repository and commit it
            Path remoteFilePath = Path.of(testRepo.bareRepositoryPath().toFile() + "/" + fileName);
            var remoteFile = Files.createFile(remoteFilePath).toFile();
            // write content to the created file
            FileUtils.write(remoteFile, "remote", Charset.defaultCharset());
            gitService.stageAllChanges(remoteRepo);
            GitService.commit(testRepo.bareRepository()).setMessage("remote").call();

            // Merge the two and a conflict will occur
            testRepo.workingCopy().fetch().setRemote("origin").call();
            List<Ref> refs = testRepo.workingCopy().branchList().setListMode(ListBranchCommand.ListMode.REMOTE).call();
            var result = testRepo.workingCopy().merge().include(refs.getFirst().getObjectId()).setStrategy(MergeStrategy.RESOLVE).call();
            var status = testRepo.workingCopy().status().call();
            assertThat(status.getConflicting()).isNotEmpty();
            assertThat(result.getMergeStatus()).isEqualTo(MergeResult.MergeStatus.CONFLICTING);

            // Execute the reset Rest call
            request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/reset", null, HttpStatus.OK, null);

            // Check the git status after the reset
            status = testRepo.workingCopy().status().call();
            assertThat(status.getConflicting()).isEmpty();
            assertThat(testRepo.workingCopyCommits().getFirst()).isEqualTo(testRepo.bareRepositoryCommits().getFirst());
            var receivedStatusAfterReset = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                    RepositoryStatusDTO.class);
            assertThat(receivedStatusAfterReset.repositoryStatus()).hasToString("CLEAN");
        }
    }

    @Disabled
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStatus() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        var receivedStatusBeforeCommit = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                RepositoryStatusDTO.class);

        // The current status is "uncommited changes", since we added files and folders, but we didn't commit yet
        assertThat(receivedStatusBeforeCommit.repositoryStatus()).hasToString("UNCOMMITTED_CHANGES");

        // Perform a commit to check if the status changes
        request.postWithoutLocation("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/commit", null, HttpStatus.OK, null);

        // Check if the status of git is "clean" after the commit
        var receivedStatusAfterCommit = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK,
                RepositoryStatusDTO.class);
        assertThat(receivedStatusAfterCommit.repositoryStatus()).hasToString("CLEAN");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStatus_cannotAccessRepository() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        // student1 should not have access to instructor1's tests repository even if they assume the role of an INSTRUCTOR.
        request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.FORBIDDEN, RepositoryStatusDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRepositoryState() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        // Create uncommitted changes via API (no commit)
        request.put("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/files?commit=false", getFileSubmissions(), HttpStatus.OK);
        var status = request.get("/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository", HttpStatus.OK, RepositoryStatusDTO.class);
        assertThat(status.repositoryStatus()).isEqualTo(RepositoryStatusDTOType.UNCOMMITTED_CHANGES);
        // TODO: also test other states
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void commitPullAndResetUseRealTestRepositoryState() throws Exception {
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        programmingExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);
        var repositories = RepositoryExportTestUtil.createAndWireBaseRepositoriesWithHandles(localVCLocalCITestService, programmingExercise);
        testRepo = repositories.testsRepository();
        FileUtils.writeStringToFile((testRepo.workingCopyPath().resolve(currentLocalFileName)).toFile(), currentLocalFileContent, java.nio.charset.StandardCharsets.UTF_8);
        testRepo.workingCopy().add().addFilepattern(currentLocalFileName).call();
        GitService.commit(testRepo.workingCopy()).setMessage("Seed test file").call();
        testRepo.workingCopy().push().setRemote("origin").call();
        programmingExerciseRepository.saveAndFlush(programmingExercise);
        String base = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository";
        request.put(base + "/files?commit=false", getFileSubmissions(), HttpStatus.OK);
        request.postWithoutLocation(base + "/commit", null, HttpStatus.OK, null);
        request.postWithoutLocation(base + "/pull", null, HttpStatus.OK, null);
        var status = request.get(base, HttpStatus.OK, RepositoryStatusDTO.class);
        assertThat(status.repositoryStatus()).hasToString("CLEAN");
        Path file;
        try (var local = gitService.getOrCheckoutRepository(programmingExercise.getVcsTestRepositoryUri(), true, true)) {
            file = local.getLocalPath().resolve(currentLocalFileName);
            assertThat(Files.readString(file)).isEqualTo("updatedFileContent");
            FileUtils.writeStringToFile((file).toFile(), "uncommitted change", java.nio.charset.StandardCharsets.UTF_8);
        }
        request.postWithoutLocation(base + "/reset", null, HttpStatus.OK, null);
        assertThat(Files.readString(file)).isEqualTo("updatedFileContent");
        assertThat(request.get(base, HttpStatus.OK, RepositoryStatusDTO.class).repositoryStatus()).hasToString("CLEAN");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateFilesReportsCheckoutConflictWithoutOverwritingLocalChanges() throws Exception {
        programmingExerciseRepository.saveAndFlush(programmingExercise);
        Path localFile;
        try (var local = gitService.getOrCheckoutRepository(programmingExercise.getVcsTestRepositoryUri(), true, true)) {
            localFile = local.getLocalPath().resolve(currentLocalFileName);
            FileUtils.writeStringToFile((localFile).toFile(), "Uncommitted local work", java.nio.charset.StandardCharsets.UTF_8);
        }
        FileUtils.writeStringToFile((testRepo.workingCopyPath().resolve(currentLocalFileName)).toFile(), "New remote content", java.nio.charset.StandardCharsets.UTF_8);
        testRepo.workingCopy().add().addFilepattern(currentLocalFileName).call();
        var remoteCommit = GitService.commit(testRepo.workingCopy()).setMessage("Update remote test file").call();
        testRepo.workingCopy().push().setRemote("origin").call();
        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/programming/programming-exercises/{id}/test-repository/files", programmingExercise.getId()).param("commit", "false")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(request.getObjectMapper().writeValueAsBytes(getFileSubmissions())))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isConflict());
        assertThat(Files.readString(localFile)).isEqualTo("Uncommitted local work");
        assertThat(testRepo.bareRepositoryCommits().getFirst().getId()).isEqualTo(remoteCommit.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateRawFilePreservesEscapedContentAndEnforcesSizeLimit() throws Exception {
        programmingExerciseRepository.saveAndFlush(programmingExercise);
        String url = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository/file";
        String escapedContent = "\u0001".repeat(4 * 1024 * 1024);
        assertThat(request.getObjectMapper().writeValueAsBytes(escapedContent).length).isGreaterThan(20 * 1024 * 1024);
        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url).param("file", currentLocalFileName)
                .contentType(org.springframework.http.MediaType.TEXT_PLAIN).content(escapedContent.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        Path localFile;
        try (var local = gitService.getOrCheckoutRepository(programmingExercise.getVcsTestRepositoryUri(), true, true)) {
            localFile = local.getLocalPath().resolve(currentLocalFileName);
            assertThat(Files.readString(localFile)).isEqualTo(escapedContent);
        }
        byte[] oversizedContent = new byte[(int) de.tum.cit.aet.artemis.localvc.service.LocalVCReceivePackLimits.MAX_BLOB_SIZE_BYTES + 1];
        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url).param("file", currentLocalFileName)
                .contentType(org.springframework.http.MediaType.TEXT_PLAIN).content(oversizedContent))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is(413));
        assertThat(Files.readString(localFile)).isEqualTo(escapedContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void updateRawTestFileRejectsStudent() throws Exception {
        programmingExerciseRepository.saveAndFlush(programmingExercise);
        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/programming/programming-exercises/{id}/test-repository/file", programmingExercise.getId()).param("file", currentLocalFileName)
                .contentType(org.springframework.http.MediaType.TEXT_PLAIN).content("not authorized"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
    }

}
