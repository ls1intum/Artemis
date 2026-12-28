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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSaveFilesAndCommit() throws Exception {
        programmingExerciseRepository.save(programmingExercise);
        // The commit triggers a build of the solution.
        programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(programmingExercise);
        programmingExerciseUtilService.saveBuildConfigIfMissing(programmingExercise);
        int commitsBefore = testRepo.bareRepositoryCommits().size();
        String baseUrl = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-repository";

        request.put(baseUrl + "/files?commit=true", getFileSubmissions(), HttpStatus.OK);

        assertThat(request.get(baseUrl, HttpStatus.OK, RepositoryStatusDTO.class).repositoryStatus()).isEqualTo(RepositoryStatusDTOType.CLEAN);
        var commits = testRepo.bareRepositoryCommits();
        assertThat(commits).hasSize(commitsBefore + 1);
        assertThat(commits.getFirst().getAuthorIdent().getName()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getName());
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

}
