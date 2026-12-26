package de.tum.cit.aet.artemis.exam;

import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.EXAM_ROOM_OVERVIEW_RESPONSE;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.assertValid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.databind.JsonNode;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDeletionSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomLayoutStrategyDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomUploadInformationDTO;
import de.tum.cit.aet.artemis.exam.service.ExamRoomService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamRoomTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamRoomZipFiles;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class ExamRoomIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "examroomintegration";

    @Autowired
    private ExamRoomTestRepository examRoomRepository;

    @Autowired
    private ExamRoomService examRoomService;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    private Course course1;

    private Exam exam1;

    private static final String STUDENT_LOGIN = TEST_PREFIX + "student1";

    private static final String TUTOR_LOGIN = TEST_PREFIX + "tutor1";

    private static final String EDITOR_LOGIN = TEST_PREFIX + "editor1";

    private static final String INSTRUCTOR_LOGIN = TEST_PREFIX + "instructor1";

    private static ExpectedRoom singleExpectedRoom;

    private static ExpectedRoom[] fourExpectedRooms;

    private static ExpectedRoom singleNoLayoutsExpectedRoom;

    private record ExpectedRoom(String roomNumber, String alternativeRoomNumber, String name, String alternativeName, String building) {

        public ExpectedRoom(String roomNumber, String alternativeRoomNumber, String name, String alternativeName, String building) {
            this.roomNumber = roomNumber;
            this.alternativeRoomNumber = roomNumber.equals(alternativeRoomNumber) ? null : alternativeRoomNumber;
            this.name = name;
            this.alternativeName = name.equals(alternativeName) ? null : alternativeName;
            this.building = building;
        }
    }

    @BeforeAll
    static void beforeAll() {
        singleExpectedRoom = new ExpectedRoom("5602.EG.001", "00.02.001", "Friedrich L. Bauer Hörsaal", "HS1", "MI");
        singleNoLayoutsExpectedRoom = new ExpectedRoom("0506.EG.601", "0601", "Theresianum", "0601", "Z6");

        var expectedRoom1 = new ExpectedRoom("0101.01.135", "N1135@0101", "Seminarraum", "N1135", "N1");
        var expectedRoom2 = new ExpectedRoom("0101.02.179", "N1179@0101", "Wilhelm-Nusselt-Hörsaal", "N1179", "N1");
        var expectedRoom3 = new ExpectedRoom("0101.Z1.090", "0101.Z1.090", "N1090", "N1090", "N1");
        var expectedRoom4 = new ExpectedRoom("5602.EG.001", "00.02.001", "Friedrich L. Bauer Hörsaal", "HS1", "MI");
        fourExpectedRooms = new ExpectedRoom[] { expectedRoom1, expectedRoom2, expectedRoom3, expectedRoom4 };
    }

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam1 = examUtilService.addExam(course1);
    }

    private String overviewUrl() {
        return "/api/exam/rooms/overview?courseId=" + course1.getId() + "&examId=" + exam1.getId();
    }

    @AfterEach
    void tearDown() {
        examRoomRepository.deleteAll();
    }

    /* Tests for the POST /exam/rooms/admin/upload endpoint */

    @Test
    @WithMockUser(username = STUDENT_LOGIN, roles = "USER")
    void testUploadExamRoomDataAsStudent() throws Exception {
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileSingleExamRoom, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testUploadExamRoomDataAsTutor() throws Exception {
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileSingleExamRoom, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testUploadExamRoomDataAsEditor() throws Exception {
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileSingleExamRoom, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testUploadExamRoomDataAsInstructor() throws Exception {
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileSingleExamRoom, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadExamRoomDataAsAdmin() throws Exception {
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileSingleExamRoom, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadEmptyRoomFile() throws Exception {
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.emptyZipFile, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadSingleRoom() throws Exception {
        var uploadInformation = request.postMultipartFileOnlyWithResponseBody("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileSingleExamRoom,
                ExamRoomUploadInformationDTO.class, HttpStatus.OK);

        validateUploadOverviewAndCheckIfDbContainsRooms(uploadInformation, ExamRoomZipFiles.zipFileSingleExamRoom.getOriginalFilename(), 1, 528, singleExpectedRoom);

        validateDbStoredElementCounts(1, 528, 4);
    }

    private void validateUploadOverviewAndCheckIfDbContainsRooms(ExamRoomUploadInformationDTO uploadInformationDTO, String originalFilename, int expectedNumberOfRooms,
            int expectedNumberOfSeats, ExpectedRoom... expectedRooms) {
        // first verify the returned upload information is correct
        assertThat(uploadInformationDTO.uploadedFileName()).isEqualTo(originalFilename);
        assertThat(uploadInformationDTO.numberOfUploadedRooms()).isEqualTo(expectedNumberOfRooms);
        assertThat(uploadInformationDTO.numberOfUploadedSeats()).isEqualTo(expectedNumberOfSeats);
        assertThat(uploadInformationDTO.uploadedRoomNames()).hasSize(expectedNumberOfRooms);

        var allRoomNames = Arrays.stream(expectedRooms).map(ExpectedRoom::name).toList();
        assertThat(uploadInformationDTO.uploadedRoomNames()).containsExactlyInAnyOrderElementsOf(allRoomNames);

        // now verify the exam rooms were stored (correctly)
        Map<String, List<ExamRoom>> allExamRoomsGroupedByRoomNumber = examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies().stream()
                .collect(Collectors.groupingBy(ExamRoom::getRoomNumber));
        assertThat(allExamRoomsGroupedByRoomNumber.keySet()).hasSize(expectedRooms.length);

        for (var expectedRoom : expectedRooms) {
            var mappedExamRooms = allExamRoomsGroupedByRoomNumber.get(expectedRoom.roomNumber());
            assertThat(mappedExamRooms).isNotNull();
            assertThat(mappedExamRooms).hasSize(1);

            var examRoom = mappedExamRooms.getFirst();
            assertThat(examRoom.getName()).isEqualTo(expectedRoom.name());
            assertThat(examRoom.getAlternativeName()).isEqualTo(expectedRoom.alternativeName());
            assertThat(examRoom.getBuilding()).isEqualTo(expectedRoom.building());
            assertThat(examRoom.getRoomNumber()).isEqualTo(expectedRoom.roomNumber());
            assertThat(examRoom.getAlternativeRoomNumber()).isEqualTo(expectedRoom.alternativeRoomNumber());
        }
    }

    private void validateDbStoredElementCounts(int expectedNumberOfRooms, int expectedNumberOfSeats, int expectedNumberOfLayoutStrategies) {
        var allExamRooms = examRoomRepository.findAllExamRoomsWithEagerLayoutStrategies();
        int totalRooms = allExamRooms.size();
        assertThat(totalRooms).isEqualTo(expectedNumberOfRooms);

        int totalSeats = allExamRooms.stream().mapToInt(examRoom -> examRoom.getSeats().size()).sum();
        assertThat(totalSeats).isEqualTo(expectedNumberOfSeats);

        int totalLayoutStrategies = allExamRooms.stream().mapToInt(examRoom -> examRoom.getLayoutStrategies().size()).sum();
        assertThat(totalLayoutStrategies).isEqualTo(expectedNumberOfLayoutStrategies);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadFourRooms() throws Exception {
        var uploadInformation = request.postMultipartFileOnlyWithResponseBody("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileFourExamRooms,
                ExamRoomUploadInformationDTO.class, HttpStatus.OK);

        validateUploadOverviewAndCheckIfDbContainsRooms(uploadInformation, ExamRoomZipFiles.zipFileFourExamRooms.getOriginalFilename(), 4, 994, fourExpectedRooms);
        validateDbStoredElementCounts(4, 994, 15);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadFourRoomsMultipleTimes() throws Exception {
        // upload the same file multiple times, should not create duplicates
        for (int i = 0; i < 3; i++) {
            var uploadInformation = request.postMultipartFileOnlyWithResponseBody("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileFourExamRooms,
                    ExamRoomUploadInformationDTO.class, HttpStatus.OK);

            validateUploadOverviewAndCheckIfDbContainsRooms(uploadInformation, ExamRoomZipFiles.zipFileFourExamRooms.getOriginalFilename(), 4, 994, fourExpectedRooms);
        }

        validateDbStoredElementCounts(4 * 3, 994 * 3, 15 * 3);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadSingleRoomNoLayouts() throws Exception {
        var uploadInformation = request.postMultipartFileOnlyWithResponseBody("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileSingleRoomNoLayouts,
                ExamRoomUploadInformationDTO.class, HttpStatus.OK);

        validateUploadOverviewAndCheckIfDbContainsRooms(uploadInformation, ExamRoomZipFiles.zipFileSingleRoomNoLayouts.getOriginalFilename(), 1, 101, singleNoLayoutsExpectedRoom);

        validateDbStoredElementCounts(1, 101, 0);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadIllegalExamRooms() throws Exception {
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileIllegalExamRooms, HttpStatus.BAD_REQUEST);
    }

    /* Tests for the GET /exam/rooms/overview endpoint */

    @Test
    @WithMockUser(username = STUDENT_LOGIN, roles = "USER")
    void testGetExamRoomOverviewAsStudent() throws Exception {
        request.get(overviewUrl(), HttpStatus.FORBIDDEN, Void.class);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewAsTutor() throws Exception {
        request.get(overviewUrl(), HttpStatus.FORBIDDEN, Void.class);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewAsEditor() throws Exception {
        request.get(overviewUrl(), HttpStatus.FORBIDDEN, Void.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewAsInstructor() throws Exception {
        request.get(overviewUrl(), HttpStatus.OK, Void.class);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testGetExamRoomOverviewAsAdmin() throws Exception {
        request.get(overviewUrl(), HttpStatus.OK, Void.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewExamOfAnotherCourse() throws Exception {
        Course otherCourse = courseUtilService.addEmptyCourse();
        Exam otherExam = examUtilService.addExam(otherCourse);

        request.get("/api/exam/rooms/overview?courseId=" + course1.getId() + "&examId=" + otherExam.getId(), HttpStatus.CONFLICT, Void.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewInstructorOfAnotherCourseForbidden() throws Exception {
        Course otherCourse = courseUtilService.addEmptyCourse();
        Exam otherExam = examUtilService.addExam(otherCourse);

        request.get("/api/exam/rooms/overview?courseId=" + otherCourse.getId() + "&examId=" + otherExam.getId(), HttpStatus.FORBIDDEN, Void.class);
    }

    /* Tests for the GET /exam/rooms/admin/overview endpoint */

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetAdminExamRoomOverviewAsInstructor() throws Exception {
        request.get("/api/exam/rooms/admin/overview", HttpStatus.FORBIDDEN, Void.class);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testGetAdminExamRoomOverviewAsAdmin() throws Exception {
        request.get("/api/exam/rooms/admin/overview", HttpStatus.OK, Void.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewEmpty() throws Exception {
        var roomOverview = request.get(overviewUrl(), HttpStatus.OK, ExamRoomOverviewDTO.class);

        validateExamRoomOverview(roomOverview);
    }

    /**
     * The overview leaves out empty collections, so the specification must not require them: the overview without rooms and a room without layout strategies.
     */
    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testExamRoomOverviewWithoutCollectionsMatchesSpecification() throws Exception {
        JsonNode emptyOverview = request.get(overviewUrl(), HttpStatus.OK, JsonNode.class);
        assertThat(emptyOverview.has("newestUniqueExamRooms")).as("the empty overview leaves out the rooms").isFalse();
        assertValid(EXAM_ROOM_OVERVIEW_RESPONSE, emptyOverview);

        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleRoomNoLayouts);
        JsonNode overviewWithRoomWithoutLayouts = request.get(overviewUrl(), HttpStatus.OK, JsonNode.class);
        assertThat(overviewWithRoomWithoutLayouts.path("newestUniqueExamRooms").valueStream()).as("a room without layout strategies leaves them out")
                .anyMatch(room -> !room.has("layoutStrategies"));
        assertValid(EXAM_ROOM_OVERVIEW_RESPONSE, overviewWithRoomWithoutLayouts);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewFourRooms() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);

        var roomOverview = request.get(overviewUrl(), HttpStatus.OK, ExamRoomOverviewDTO.class);

        validateExamRoomOverview(roomOverview, ExamRoomZipFiles.fourExamRoomNames);
    }

    private void validateExamRoomOverview(ExamRoomOverviewDTO roomOverview, String... expectedNewRoomNames) {
        if (roomOverview.newestUniqueExamRooms() == null || roomOverview.newestUniqueExamRooms().isEmpty()) {
            assertThat(expectedNewRoomNames).isEmpty();
            return;
        }

        List<String> newestRoomNames = roomOverview.newestUniqueExamRooms().stream().map(ExamRoomDTO::name).toList();
        assertThat(newestRoomNames).contains(expectedNewRoomNames);  // we want to test the subset containment
        // because `newestRoomNames` could contain older rooms we didn't upload in the latest run

        List<ExamRoomDTO> newestUniqueExamRoomsFromDb = examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies().stream().map(er -> new ExamRoomDTO(
                er.getRoomNumber(), er.getName(), er.getBuilding(), er.getSeats().size(),
                // Because of the INCLUDE.NON_EMPTY on the admin overview, we need to map to null on empty lists to match the returned DTO
                er.getLayoutStrategies().isEmpty() ? null
                        : er.getLayoutStrategies().stream().map(ls -> new ExamRoomLayoutStrategyDTO(ls.getName(), ls.getType(), ls.getCapacity())).collect(Collectors.toSet())))
                .toList();

        assertThat(roomOverview.newestUniqueExamRooms()).containsExactlyInAnyOrderElementsOf(newestUniqueExamRoomsFromDb);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewFourRoomsMultipleTimes() throws Exception {
        for (int i = 0; i < 3; i++) {
            examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);
        }

        var roomOverview = request.get(overviewUrl(), HttpStatus.OK, ExamRoomOverviewDTO.class);
        validateExamRoomOverview(roomOverview, ExamRoomZipFiles.fourExamRoomNames);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewSingleRoomNoLayouts() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleRoomNoLayouts);

        var roomOverview = request.get(overviewUrl(), HttpStatus.OK, ExamRoomOverviewDTO.class);
        validateExamRoomOverview(roomOverview, ExamRoomZipFiles.singleExamRoomNoLayoutsName);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewSingleRoomRepeatedlyUploaded() throws Exception {
        final int ITERATIONS = 3;
        for (int i = 0; i < ITERATIONS; i++) {
            examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);
        }

        var roomOverview = request.get(overviewUrl(), HttpStatus.OK, ExamRoomOverviewDTO.class);
        validateExamRoomOverview(roomOverview, ExamRoomZipFiles.singleExamRoomName);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadSingleRoomRepeatedDuplicatesRejected() throws Exception {
        // The zip file contains the same room duplicated in nested directories, which should trigger a BadRequest
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileSingleExamRoomRepeated, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewSingleRoomIntoExistingData() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileRealisticScenario);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);

        var roomOverview = request.get(overviewUrl(), HttpStatus.OK, ExamRoomOverviewDTO.class);
        validateExamRoomOverview(roomOverview, ExamRoomZipFiles.singleExamRoomName);
    }

    /* Tests for the DELETE /exam/rooms/outdated-and-unused endpoint */

    @Test
    @WithMockUser(username = STUDENT_LOGIN, roles = "USER")
    void testDeleteOutdatedAndUnusedExamRoomsAsStudent() throws Exception {
        request.delete("/api/exam/rooms/admin/outdated-and-unused", HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testDeleteOutdatedAndUnusedExamRoomsAsTutor() throws Exception {
        request.delete("/api/exam/rooms/admin/outdated-and-unused", HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testDeleteOutdatedAndUnusedExamRoomsAsEditor() throws Exception {
        request.delete("/api/exam/rooms/admin/outdated-and-unused", HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testDeleteOutdatedAndUnusedExamRoomsAsInstructor() throws Exception {
        request.delete("/api/exam/rooms/admin/outdated-and-unused", HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteOutdatedAndUnusedExamRoomsAsAdmin() throws Exception {
        request.delete("/api/exam/rooms/admin/outdated-and-unused", HttpStatus.OK);
    }

    private void validateDeletionSummary(ExamRoomDeletionSummaryDTO deletionSummary, int expectedNumberOfDeletedRooms) {
        assertThat(deletionSummary).isNotNull();
        assertThat(deletionSummary.numberOfDeletedExamRooms()).isEqualTo(expectedNumberOfDeletedRooms);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteOutdatedAndUnusedExamRoomsEmpty() throws Exception {
        var deletionSummary = request.delete("/api/exam/rooms/admin/outdated-and-unused", new LinkedMultiValueMap<>(), null, ExamRoomDeletionSummaryDTO.class, HttpStatus.OK);

        validateDeletionSummary(deletionSummary, 0);
        validateDbStoredElementCounts(0, 0, 0);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteOutdatedAndUnusedRealisticRoomDataNothingToDelete() throws Exception {
        request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileRealisticScenario, HttpStatus.OK);
        assertThat(examRoomRepository.count()).isPositive();

        var deletionSummary = request.delete("/api/exam/rooms/admin/outdated-and-unused", new LinkedMultiValueMap<>(), null, ExamRoomDeletionSummaryDTO.class, HttpStatus.OK);
        validateDeletionSummary(deletionSummary, 0);
        validateDbStoredElementCounts(59, 14_589, 212);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteOutdatedAndUnusedTonsOfExamRoomData() throws Exception {
        final int ITERATIONS = 10;
        for (int i = 0; i < ITERATIONS; i++) {
            request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileRealisticScenario, HttpStatus.OK);
        }

        assertThat(examRoomRepository.count()).isPositive();

        queryInterceptor.startQueryCount();
        var deletionSummary = request.delete("/api/exam/rooms/admin/outdated-and-unused", new LinkedMultiValueMap<>(), null, ExamRoomDeletionSummaryDTO.class, HttpStatus.OK);
        var statements = queryInterceptor.getStatements();
        assertThat(statements).filteredOn(sql -> sql.startsWith("delete ")).hasSize(2);
        assertThat(statements).filteredOn(sql -> sql.startsWith("select ") && !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(2);
        validateDeletionSummary(deletionSummary, 59 * (ITERATIONS - 1));
        validateDbStoredElementCounts(59, 14_589, 212);
    }

    @Autowired
    private MultipartProperties multipartProperties;

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void oversizedRoomZipIsRejectedBeforeCreatingRooms() throws Exception {
        long maxBytes = multipartProperties.getMaxFileSize().toBytes();
        assertThat(maxBytes).isPositive();
        byte[] paddedZip = Arrays.copyOf(ExamRoomZipFiles.zipFileSingleExamRoom.getBytes(), Math.toIntExact(maxBytes + 1));
        var file = new MockMultipartFile("file", "oversized.zip", "application/zip", paddedZip);
        validateDbStoredElementCounts(0, 0, 0);
        request.performMvcRequest(multipart("/api/exam/rooms/admin/upload").file(file)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("room.fileTooLarge")).andExpect(jsonPath("$.entityName").value("examRoom"))
                .andExpect(jsonPath("$.params.maxSize").value(multipartProperties.getMaxFileSize().toString()));
        validateDbStoredElementCounts(0, 0, 0);
    }

}
