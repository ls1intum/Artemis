package de.tum.cit.aet.artemis.admin.dataexport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.data.auditing.AuditingHandler;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.admin.domain.DataExport;
import de.tum.cit.aet.artemis.admin.domain.DataExportState;
import de.tum.cit.aet.artemis.admin.dto.DataExportAdminDTO;
import de.tum.cit.aet.artemis.admin.dto.DataExportDTO;
import de.tum.cit.aet.artemis.admin.dto.RequestDataExportDTO;
import de.tum.cit.aet.artemis.admin.service.export.DataExportService;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.test_repository.DataExportTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

@ExtendWith(MockitoExtension.class)
class DataExportResourceIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "dataexport";

    private static final String TEST_DATA_EXPORT_BASE_FILE_PATH = "src/test/resources/test-data/data-export/data-export.zip";

    @Autowired
    private DataExportTestRepository dataExportRepository;

    @Autowired
    private DataExportService dataExportService;

    @Autowired
    private AuditingHandler auditingHandler;

    private final List<Path> createdTestFiles = new ArrayList<>();

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 1);
        userUtilService.addAdmin(TEST_PREFIX);
        createdTestFiles.clear();
        // Clean up any data exports from previous test runs for these specific users
        // This is more isolated than deleteAll() which would affect parallel test classes
        cleanupTestUserDataExports();
    }

    /**
     * Deletes data exports only for this test's users, avoiding interference with parallel tests
     */
    private void cleanupTestUserDataExports() {
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var exportsToDelete = dataExportRepository.findAll().stream().filter(export -> export.getUser().equals(student1) || export.getUser().equals(student2)).toList();
        dataExportRepository.deleteAll(exportsToDelete);
    }

    @AfterEach
    void tearDown() {
        // reset to the default
        auditingHandler.setDateTimeProvider(null);
        // Clean up any test files created during the test
        for (Path testFile : createdTestFiles) {
            try {
                Files.deleteIfExists(testFile);
            }
            catch (IOException e) {
                // Ignore cleanup errors
            }
        }
        createdTestFiles.clear();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDataExportDownloadSuccess() throws Exception {
        var userForExport = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        // create an export
        var dataExport = prepareDataExportForDownload();
        dataExport.setUser(userForExport);
        dataExport = dataExportRepository.save(dataExport);
        var dataExportFile = request.getFile("/api/core/data-exports/" + dataExport.getId(), HttpStatus.OK, new LinkedMultiValueMap<>());
        assertThat(dataExportFile).isNotNull();
        assertResponseContainsDownloadStartedCookie("/api/core/data-exports/" + dataExport.getId(), dataExport);
        assertExportNotMarkedAsDownloaded(dataExport);

        request.put("/api/core/data-exports/" + dataExport.getId() + "/mark-as-downloaded", null, HttpStatus.OK);

        assertExportMarkedAsDownloaded(dataExport);
    }

    /** The client waits until it can read this cookie before it stores that the export was downloaded. */
    private void assertResponseContainsDownloadStartedCookie(String url, DataExport dataExport) throws Exception {
        String name = "data-export-" + dataExport.getId() + "-download-started";
        request.performMvcRequest(get(url)).andExpect(status().isOk()).andExpect(cookie().value(name, "true")).andExpect(cookie().httpOnly(name, false))
                .andExpect(cookie().path(name, "/"));
    }

    private void assertExportMarkedAsDownloaded(DataExport dataExport) {
        var afterwards = dataExportRepository.findByIdElseThrow(dataExport.getId());
        assertThat(afterwards.getDataExportState()).isEqualTo(DataExportState.DOWNLOADED);
        assertThat(afterwards.getDownloadDate()).isNotNull();
    }

    private DataExport prepareDataExportForDownload() throws IOException {
        var dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.EMAIL_SENT);
        // An export is the export of somebody's data, and the row names whose.
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExport.setCreationFinishedDate(ZonedDateTime.now().minusDays(1));
        // Copy file to a unique location to support parallel test execution
        // Use UUID for guaranteed uniqueness across parallel executions
        var uniqueFileName = "data-export-" + UUID.randomUUID() + ".zip";
        var newFilePath = Path.of("target/test-data-exports", uniqueFileName);
        // Ensure parent directory exists
        Files.createDirectories(newFilePath.getParent());
        // Copy instead of move to allow multiple tests to use the same source file
        FileUtils.copyFile(Path.of(TEST_DATA_EXPORT_BASE_FILE_PATH).toFile(), newFilePath.toFile());
        // Track the file for cleanup
        createdTestFiles.add(newFilePath);
        dataExport.setFilePath(newFilePath.toString());
        return dataExportRepository.save(dataExport);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDataExportDoesntBelongToUser_forbidden() throws Exception {
        var user2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.EMAIL_SENT);
        dataExport.setUser(user2);
        dataExport = dataExportRepository.save(dataExport);
        request.get("/api/core/data-exports/" + dataExport.getId(), HttpStatus.FORBIDDEN, Resource.class);
        request.put("/api/core/data-exports/" + dataExport.getId() + "/mark-as-downloaded", null, HttpStatus.FORBIDDEN);

        assertExportNotMarkedAsDownloaded(dataExport);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDataExportDownload_fileDoesntExist_notFoundAndExportUntouched() throws Exception {
        var dataExport = initDataExportWithMissingFile();

        request.performMvcRequest(get("/api/core/data-exports/" + dataExport.getId())).andExpect(status().isNotFound())
                .andExpect(cookie().doesNotExist("data-export-" + dataExport.getId() + "-download-started"));
        request.put("/api/core/data-exports/" + dataExport.getId() + "/mark-as-downloaded", null, HttpStatus.NOT_FOUND);

        assertExportNotMarkedAsDownloaded(dataExport);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDataExportDownload_fileCannotBeOpened_internalServerError() throws Exception {
        var dataExport = prepareDataExportForDownload();
        var filePath = Path.of(dataExport.getFilePath());

        // The file passes the readability check but is gone when it is opened, which is possible between the two calls.
        try (MockedStatic<Files> files = mockStatic(Files.class, Mockito.CALLS_REAL_METHODS)) {
            files.when(() -> Files.newInputStream(eq(filePath))).thenThrow(new IOException("file vanished"));
            var response = new MockHttpServletResponse();
            assertThatThrownBy(() -> dataExportService.downloadDataExport(dataExport, response)).isInstanceOf(InternalServerErrorException.class);
            assertThat(response.getCookies()).isEmpty();
        }
    }

    private DataExport initDataExportWithMissingFile() {
        DataExport dataExport = new DataExport();
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExport.setFilePath("not-existent");
        dataExport.setDataExportState(DataExportState.EMAIL_SENT);
        return dataExportRepository.save(dataExport);
    }

    /** A download that found no file is not a download: the state and the date it would have set must still be the ones before. */
    private void assertExportNotMarkedAsDownloaded(DataExport dataExport) {
        var afterwards = dataExportRepository.findByIdElseThrow(dataExport.getId());
        assertThat(afterwards.getDataExportState()).isEqualTo(DataExportState.EMAIL_SENT);
        assertThat(afterwards.getDownloadDate()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = DataExportState.class, names = { "REQUESTED", "IN_CREATION", "DELETED", "DOWNLOADED_DELETED", "FAILED" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDataExport_notYetFullyCreatedOrDeleted_accessForbidden(DataExportState state) throws Exception {
        var userForExport = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        DataExport dataExport = new DataExport();
        dataExport.setUser(userForExport);
        dataExport.setFilePath("not-existent");
        dataExport.setDataExportState(state);
        dataExport = dataExportRepository.save(dataExport);
        request.get("/api/core/data-exports/" + dataExport.getId(), HttpStatus.FORBIDDEN, Resource.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDataExportIdNotExistent_notFound() throws Exception {
        request.get("/api/core/data-exports/999999", HttpStatus.NOT_FOUND, Resource.class);
    }

    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(value = DataExportState.class, names = { "REQUESTED", "IN_CREATION", "DELETED", "DOWNLOADED_DELETED", "FAILED" })
    @ParameterizedTest
    void testCanDownload_noDataExportInCorrectState_dataExportIdNull(DataExportState state) throws Exception {
        dataExportRepository.deleteAll();
        DataExport dataExport = new DataExport();
        dataExport.setDataExportState(state);
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExportRepository.save(dataExport);
        var dataExportToDownload = request.get("/api/core/data-exports/can-download", HttpStatus.OK, DataExportDTO.class);
        assertThat(dataExportToDownload.id()).isNull();
    }

    @ParameterizedTest
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(value = DataExportState.class, names = { "EMAIL_SENT", "DOWNLOADED" })
    void testCanDownload_dataExportInCorrectState_dataExportIdReturned(DataExportState state) throws Exception {
        dataExportRepository.deleteAll();
        DataExport dataExport = new DataExport();
        dataExport.setDataExportState(state);
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExport = dataExportRepository.save(dataExport);
        var dataExportToDownload = request.get("/api/core/data-exports/can-download", HttpStatus.OK, DataExportDTO.class);
        assertThat(dataExportToDownload.id()).isEqualTo(dataExport.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanDownload_multipleDataExportsInCorrectState_returnsLatest() throws Exception {
        dataExportRepository.deleteAll();
        initDataExport(DataExportState.DOWNLOADED);
        var expectedDataExport = initDataExport(DataExportState.EMAIL_SENT);
        var dataExportToDownload = request.get("/api/core/data-exports/can-download", HttpStatus.OK, DataExportDTO.class);
        assertThat(dataExportToDownload.id()).isEqualTo(expectedDataExport.getId());
        assertThat(dataExportToDownload.dataExportState()).isEqualTo(DataExportState.EMAIL_SENT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanDownload_noDataExport_dataExportIdNull() throws Exception {
        dataExportRepository.deleteAll();
        var dataExportToDownload = request.get("/api/core/data-exports/can-download", HttpStatus.OK, DataExportDTO.class);
        assertThat(dataExportToDownload.id()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanDownloadSpecificExport_dataExportNotExistent_notFound() throws Exception {
        request.get("/api/core/data-exports/999999/can-download", HttpStatus.NOT_FOUND, Boolean.class);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanDownloadSpecificExport_dataExportNotDownloadable_false() throws Exception {
        var dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.REQUESTED);
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExport = dataExportRepository.save(dataExport);
        var canDownload = request.get("/api/core/data-exports/" + dataExport.getId() + "/can-download", HttpStatus.OK, Boolean.class);
        assertThat(canDownload).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanRequestDataExportIfNeverRequested() throws Exception {
        dataExportRepository.deleteAll();
        var canRequest = request.get("/api/core/data-exports/can-request", HttpStatus.OK, Boolean.class);
        assertThat(canRequest).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanRequestDataExportIfLastOneFailed() throws Exception {
        dataExportRepository.deleteAll();
        DataExport dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.FAILED);
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExportRepository.save(dataExport);
        var canRequest = request.get("/api/core/data-exports/can-request", HttpStatus.OK, Boolean.class);
        assertThat(canRequest).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanDownloadSpecificExport_dataExportBelongsToOtherUser_forbidden() throws Exception {
        var user2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.EMAIL_SENT);
        dataExport.setUser(user2);
        dataExport = dataExportRepository.save(dataExport);
        request.get("/api/core/data-exports/" + dataExport.getId() + "/can-download", HttpStatus.FORBIDDEN, Boolean.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanRequest_ifNoDataExportInThePast14Days() throws Exception {
        dataExportRepository.deleteAll();
        DataExport dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.DOWNLOADED);
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        // this is needed to fake the date used for @CreatedDate of the AbstractAuditingEntity
        auditingHandler.setDateTimeProvider(() -> Optional.of(ZonedDateTime.now().minusDays(15)));
        dataExportRepository.save(dataExport);
        boolean canRequest = request.get("/api/core/data-exports/can-request", HttpStatus.OK, Boolean.class);
        assertThat(canRequest).isTrue();

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCannotRequest_ifDataExportInThePast14Days() throws Exception {
        dataExportRepository.deleteAll();
        DataExport dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.DOWNLOADED);
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        // created date is automatically set on save
        dataExportRepository.save(dataExport);
        boolean canRequest = request.get("/api/core/data-exports/can-request", HttpStatus.OK, Boolean.class);
        assertThat(canRequest).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testRequest_ifDataExportInThePast14Days_forbidden() throws Exception {
        dataExportRepository.deleteAll();
        DataExport dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.DOWNLOADED);
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExportRepository.save(dataExport);
        request.postWithResponseBody("/api/core/data-exports", null, RequestDataExportDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCanRequest_ifNoDataExport() throws Exception {
        dataExportRepository.deleteAll();
        boolean canRequest = request.get("/api/core/data-exports/can-request", HttpStatus.OK, Boolean.class);
        assertThat(canRequest).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testRequestingDataExportCreatesCorrectDataExportObject() throws Exception {
        dataExportRepository.deleteAll();
        var dataExport = request.postWithResponseBody("/api/core/data-exports", null, RequestDataExportDTO.class, HttpStatus.OK);
        assertThat(dataExport.dataExportState()).isEqualTo(DataExportState.REQUESTED);
        assertThat(dataExport.createdDate()).isNotNull();
    }

    @ParameterizedTest
    @EnumSource(value = DataExportState.class, names = { "EMAIL_SENT", "DOWNLOADED" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDeleteDataExportSchedulesDirectoryForDeletion_setsCorrectStateAndClearsFilePath(DataExportState state) {
        var dataExport = initDataExport(state);
        var originalFilePath = dataExport.getFilePath();
        doNothing().when(fileService).scheduleDirectoryPathForRecursiveDeletion(any(Path.class), anyInt());
        dataExportService.deleteDataExportAndSetDataExportState(dataExport);
        var dataExportFromDb = dataExportRepository.findByIdElseThrow(dataExport.getId());
        if (state == DataExportState.DOWNLOADED) {
            assertThat(dataExportFromDb.getDataExportState()).isEqualTo(DataExportState.DOWNLOADED_DELETED);
        }
        else {
            assertThat(dataExportFromDb.getDataExportState()).isEqualTo(DataExportState.DELETED);
        }
        // Verify filePath is set to null after deletion
        assertThat(dataExportFromDb.getFilePath()).isNull();
        verify(fileService).schedulePathForDeletion(Path.of(originalFilePath), 2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRequestForAnotherUserInstructor_forbidden() throws Exception {
        request.post("/api/admin/data-exports/" + TEST_PREFIX + "student1", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testRequestForAnotherUserAsAdmin_success() throws Exception {
        var usernameToRequest = TEST_PREFIX + "student1";
        dataExportRepository.deleteAll();
        var response = request.postWithResponseBody("/api/admin/data-exports/" + usernameToRequest, null, RequestDataExportDTO.class, HttpStatus.OK);
        assertThat(response.dataExportState()).isEqualTo(DataExportState.REQUESTED);
        assertThat(response.createdDate()).isNotNull();
        var dataExportFromDb = dataExportRepository.findByIdElseThrow(response.id());
        assertThat(dataExportFromDb.getUser().getLogin()).isEqualTo(usernameToRequest);
        assertThat(dataExportFromDb.getDataExportState()).isEqualTo(DataExportState.REQUESTED);
        assertThat(dataExportFromDb.getCreatedBy()).isEqualTo(TEST_PREFIX + "admin");
    }

    private DataExport initDataExport(DataExportState state) {
        DataExport dataExport = new DataExport();
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExport.setDataExportState(state);
        dataExport.setFilePath("path");
        dataExport = dataExportRepository.save(dataExport);
        return dataExport;
    }

    // ==================== Admin Data Export Tests ====================

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testGetAllDataExportsAsAdmin_success() throws Exception {
        dataExportRepository.deleteAll();
        // Create exports for different users
        initDataExport(DataExportState.REQUESTED);
        var dataExport2 = new DataExport();
        dataExport2.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        dataExport2.setDataExportState(DataExportState.EMAIL_SENT);
        dataExport2.setFilePath("path2");
        dataExport2.setCreationFinishedDate(ZonedDateTime.now());
        dataExportRepository.save(dataExport2);

        var response = request.getList("/api/admin/data-exports", HttpStatus.OK, DataExportAdminDTO.class);
        assertThat(response).hasSize(2);
        // Verify ordering (newest first)
        assertThat(response.get(0).dataExportState()).isEqualTo(DataExportState.EMAIL_SENT);
        assertThat(response.get(1).dataExportState()).isEqualTo(DataExportState.REQUESTED);
        // Verify user info is included
        assertThat(response.get(0).userLogin()).isEqualTo(TEST_PREFIX + "student2");
        assertThat(response.get(1).userLogin()).isEqualTo(TEST_PREFIX + "student1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllDataExportsAsStudent_forbidden() throws Exception {
        request.getList("/api/admin/data-exports", HttpStatus.FORBIDDEN, DataExportAdminDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllDataExportsAsInstructor_forbidden() throws Exception {
        request.getList("/api/admin/data-exports", HttpStatus.FORBIDDEN, DataExportAdminDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testRequestDataExportWithSchedule_success() throws Exception {
        dataExportRepository.deleteAll();
        var usernameToRequest = TEST_PREFIX + "student1";
        var params = new LinkedMultiValueMap<String, String>();
        params.add("executeNow", "false");

        var response = request.postWithResponseBody("/api/admin/data-exports/" + usernameToRequest, null, RequestDataExportDTO.class, params, HttpStatus.OK);
        assertThat(response.dataExportState()).isEqualTo(DataExportState.REQUESTED);

        var dataExportFromDb = dataExportRepository.findByIdElseThrow(response.id());
        assertThat(dataExportFromDb.getUser().getLogin()).isEqualTo(usernameToRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testRequestDataExportExecuteNow_exportIsProcessedImmediately() throws Exception {
        var usernameToRequest = TEST_PREFIX + "student1";
        var params = new LinkedMultiValueMap<String, String>();
        params.add("executeNow", "true");

        var response = request.postWithResponseBody("/api/admin/data-exports/" + usernameToRequest, null, RequestDataExportDTO.class, params, HttpStatus.OK);

        assertThat(response.id()).isNotNull();
        var dataExportFromDb = dataExportRepository.findByIdElseThrow(response.id());
        assertThat(dataExportFromDb.getUser().getLogin()).isEqualTo(usernameToRequest);
        // the export was executed right away instead of being left for the scheduled job
        assertThat(dataExportFromDb.getDataExportState()).isNotEqualTo(DataExportState.REQUESTED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testDownloadDataExportAsAdmin_success() throws Exception {
        var dataExport = prepareDataExportForDownload();
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExport = dataExportRepository.save(dataExport);

        var dataExportFile = request.getFile("/api/admin/data-exports/" + dataExport.getId() + "/download", HttpStatus.OK, new LinkedMultiValueMap<>());
        assertThat(dataExportFile).isNotNull();
        assertResponseContainsDownloadStartedCookie("/api/admin/data-exports/" + dataExport.getId() + "/download", dataExport);
        assertExportNotMarkedAsDownloaded(dataExport);

        request.put("/api/admin/data-exports/" + dataExport.getId() + "/mark-as-downloaded", null, HttpStatus.OK);

        assertExportMarkedAsDownloaded(dataExport);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testDownloadDataExportAsAdmin_notFound() throws Exception {
        request.get("/api/admin/data-exports/999999/download", HttpStatus.NOT_FOUND, Resource.class);
        request.put("/api/admin/data-exports/999999/mark-as-downloaded", null, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testDownloadDataExportAsAdmin_fileDoesntExist_notFoundAndExportUntouched() throws Exception {
        var dataExport = initDataExportWithMissingFile();

        request.get("/api/admin/data-exports/" + dataExport.getId() + "/download", HttpStatus.NOT_FOUND, Resource.class);
        request.put("/api/admin/data-exports/" + dataExport.getId() + "/mark-as-downloaded", null, HttpStatus.NOT_FOUND);

        assertExportNotMarkedAsDownloaded(dataExport);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testDownloadDataExportAsAdmin_filePathNull_forbidden() throws Exception {
        var dataExport = new DataExport();
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExport.setDataExportState(DataExportState.EMAIL_SENT);
        dataExport.setFilePath(null); // File path is null (already deleted)
        dataExport = dataExportRepository.save(dataExport);

        request.get("/api/admin/data-exports/" + dataExport.getId() + "/download", HttpStatus.FORBIDDEN, Resource.class);
        request.put("/api/admin/data-exports/" + dataExport.getId() + "/mark-as-downloaded", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testDownloadDataExportAsAdmin_notInDownloadableState_forbidden() throws Exception {
        var dataExport = new DataExport();
        dataExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        dataExport.setDataExportState(DataExportState.REQUESTED);
        dataExport.setFilePath("path");
        dataExport = dataExportRepository.save(dataExport);

        request.get("/api/admin/data-exports/" + dataExport.getId() + "/download", HttpStatus.FORBIDDEN, Resource.class);
        request.put("/api/admin/data-exports/" + dataExport.getId() + "/mark-as-downloaded", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDownloadDataExportAsStudent_forbidden() throws Exception {
        var dataExport = initDataExport(DataExportState.EMAIL_SENT);
        request.get("/api/admin/data-exports/" + dataExport.getId() + "/download", HttpStatus.FORBIDDEN, Resource.class);
        request.put("/api/admin/data-exports/" + dataExport.getId() + "/mark-as-downloaded", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testCancelDataExportAsAdmin_deletesOnlyPendingExports() throws Exception {
        var pendingExport = initDataExport(DataExportState.REQUESTED);
        var finishedExport = initDataExport(DataExportState.EMAIL_SENT);

        request.delete("/api/admin/data-exports/" + pendingExport.getId(), HttpStatus.OK);
        request.delete("/api/admin/data-exports/" + finishedExport.getId(), HttpStatus.BAD_REQUEST);
        request.delete("/api/admin/data-exports/" + pendingExport.getId(), HttpStatus.NOT_FOUND);

        assertThat(dataExportRepository.existsById(pendingExport.getId())).isFalse();
        assertThat(dataExportRepository.existsById(finishedExport.getId())).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void testAdminDataExportDTO_downloadableField() throws Exception {
        dataExportRepository.deleteAll();
        // Create a downloadable export (has file path and correct state)
        var downloadableExport = new DataExport();
        downloadableExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        downloadableExport.setDataExportState(DataExportState.EMAIL_SENT);
        downloadableExport.setFilePath("path");
        downloadableExport.setCreationFinishedDate(ZonedDateTime.now());
        dataExportRepository.save(downloadableExport);

        // Create a non-downloadable export (file path is null)
        var nonDownloadableExport = new DataExport();
        nonDownloadableExport.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        nonDownloadableExport.setDataExportState(DataExportState.DELETED);
        nonDownloadableExport.setFilePath(null);
        dataExportRepository.save(nonDownloadableExport);

        var response = request.getList("/api/admin/data-exports", HttpStatus.OK, DataExportAdminDTO.class);
        assertThat(response).hasSize(2);

        var downloadable = response.stream().filter(e -> e.userLogin().equals(TEST_PREFIX + "student1")).findFirst().orElseThrow();
        var notDownloadable = response.stream().filter(e -> e.userLogin().equals(TEST_PREFIX + "student2")).findFirst().orElseThrow();

        assertThat(downloadable.downloadable()).isTrue();
        assertThat(notDownloadable.downloadable()).isFalse();
    }
}
