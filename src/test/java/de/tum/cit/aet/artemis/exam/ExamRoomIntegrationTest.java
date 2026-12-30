package de.tum.cit.aet.artemis.exam;

import static de.tum.cit.aet.artemis.core.util.OpenApiSpecification.assertValid;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.EXAM_ROOM_OVERVIEW_RESPONSE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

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
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoomExamAssignment;
import de.tum.cit.aet.artemis.exam.domain.room.LayoutStrategy;
import de.tum.cit.aet.artemis.exam.domain.room.SeatCondition;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDeletionSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomFileErrorDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomImportPreviewDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomLayoutStrategyDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomUploadInformationDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamSeatDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomExamAssignmentRepository;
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

    @Autowired
    private ExamRoomExamAssignmentRepository examRoomExamAssignmentRepository;

    @Autowired
    private JsonMapper objectMapper;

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
        // upload the same file multiple times: each upload adds a newer version of every room and keeps the older ones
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

        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleRoomNoLayouts));
        JsonNode overviewWithRoomWithoutLayouts = request.get(overviewUrl(), HttpStatus.OK, JsonNode.class);
        assertThat(overviewWithRoomWithoutLayouts.path("newestUniqueExamRooms").valueStream()).as("a room without layout strategies leaves them out")
                .anyMatch(room -> !room.has("layoutStrategies"));
        assertValid(EXAM_ROOM_OVERVIEW_RESPONSE, overviewWithRoomWithoutLayouts);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewFourRooms() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileFourExamRooms));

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
                er.getRoomNumber(), er.getAlternativeRoomNumber(), er.getName(), er.getAlternativeName(), er.getBuilding(), er.getSeats().size(),
                // Because of the INCLUDE.NON_EMPTY on the admin overview, we need to map to null on empty lists to match the returned DTO
                er.getLayoutStrategies().isEmpty() ? null
                        : er.getLayoutStrategies().stream().map(ls -> new ExamRoomLayoutStrategyDTO(ls.getName(), ls.getType(), ls.getCapacity())).collect(Collectors.toSet()),
                0)).toList();

        assertThat(roomOverview.newestUniqueExamRooms()).containsExactlyInAnyOrderElementsOf(newestUniqueExamRoomsFromDb);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewFourRoomsMultipleTimes() throws Exception {
        for (int i = 0; i < 3; i++) {
            examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileFourExamRooms));
        }

        var roomOverview = request.get(overviewUrl(), HttpStatus.OK, ExamRoomOverviewDTO.class);
        validateExamRoomOverview(roomOverview, ExamRoomZipFiles.fourExamRoomNames);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewSingleRoomNoLayouts() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleRoomNoLayouts));

        var roomOverview = request.get(overviewUrl(), HttpStatus.OK, ExamRoomOverviewDTO.class);
        validateExamRoomOverview(roomOverview, ExamRoomZipFiles.singleExamRoomNoLayoutsName);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomOverviewSingleRoomRepeatedlyUploaded() throws Exception {
        final int ITERATIONS = 3;
        for (int i = 0; i < ITERATIONS; i++) {
            examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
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
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileRealisticScenario));
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));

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
    void testUploadRealisticRoomDataRepeatedlyKeepsOldVersionsUntilDeleted() throws Exception {
        final int ITERATIONS = 3;
        for (int i = 0; i < ITERATIONS; i++) {
            request.postMultipartFileOnly("/api/exam/rooms/admin/upload", ExamRoomZipFiles.zipFileRealisticScenario, HttpStatus.OK);
        }

        // Every upload adds a version of each room; the overview lists only the newest and counts the older ones
        validateDbStoredElementCounts(ITERATIONS * 59, ITERATIONS * 14_589, ITERATIONS * 212);
        var overview = request.get("/api/exam/rooms/admin/overview", HttpStatus.OK, ExamRoomOverviewDTO.class);
        assertThat(overview.newestUniqueExamRooms()).hasSize(59);
        assertThat(overview.numberOfOutdatedAndUnusedVersions()).isEqualTo((ITERATIONS - 1) * 59);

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
        var file = new MockMultipartFile("files", "oversized.zip", "application/zip", paddedZip);
        validateDbStoredElementCounts(0, 0, 0);
        request.performMvcRequest(multipart("/api/exam/rooms/admin/upload").file(file)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("room.fileTooLarge")).andExpect(jsonPath("$.entityName").value("examRoom"))
                .andExpect(jsonPath("$.params.maxSize").value(multipartProperties.getMaxFileSize().toString()));
        validateDbStoredElementCounts(0, 0, 0);
    }

    /* Tests for importing single JSON files and for the format checks */

    private static final String UPLOAD_URL = "/api/exam/rooms/admin/upload";

    private static final String PREVIEW_URL = "/api/exam/rooms/admin/upload/preview";

    /** A small valid room: two rows of two seats, the first seat defective, with one layout of each type. */
    private static final String SMALL_ROOM_JSON = """
            {
                "number": "0.01",
                "name": "Small Room",
                "shortname": "SR",
                "building": "B1",
                "rows": [
                    { "label": "A", "seats": [
                        { "label": "1", "flag": "D", "position": { "x": 0.0, "y": 0.0 } },
                        { "label": "2", "flag": "", "position": { "x": 2.0, "y": 0.0 } } ] },
                    { "label": "B", "seats": [
                        { "label": "1", "flag": "W", "position": { "x": 0.0, "y": 2.0 } },
                        { "label": "2", "position": { "x": 2.0, "y": 2.0 } } ] }
                ],
                "layouts": {
                    "default": { "auto_layout": { "first_row": 1, "xspace": 1, "yspace": 1 } },
                    "fixed": { "useable_seats": [ { "row_index": 1, "seat_index": 1, "aisle_adjacent": false } ] }
                }
            }
            """;

    private ExamRoomUploadInformationDTO uploadFiles(HttpStatus expectedStatus, MockMultipartFile... files) throws Exception {
        var builder = multipart(UPLOAD_URL);
        for (MockMultipartFile file : files) {
            builder.file(file);
        }
        var result = request.performMvcRequest(builder).andExpect(status().is(expectedStatus.value())).andReturn();
        return expectedStatus.is2xxSuccessful() ? objectMapper.readValue(result.getResponse().getContentAsString(), ExamRoomUploadInformationDTO.class) : null;
    }

    private void expectUploadRejected(MockMultipartFile file, String errorKey) throws Exception {
        request.performMvcRequest(multipart(UPLOAD_URL).file(file)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value(errorKey));
        assertThat(examRoomRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadSingleJsonFile() throws Exception {
        var uploadInformation = uploadFiles(HttpStatus.OK, ExamRoomZipFiles.singleExamRoomJsonFile());

        validateUploadOverviewAndCheckIfDbContainsRooms(uploadInformation, "5602.EG.001.json", 1, 528, singleExpectedRoom);
        validateDbStoredElementCounts(1, 528, 4);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadJsonAndZipFilesTogether() throws Exception {
        var uploadInformation = uploadFiles(HttpStatus.OK, ExamRoomZipFiles.singleExamRoomJsonFile(), ExamRoomZipFiles.zipFileSingleRoomNoLayouts);

        assertThat(uploadInformation.numberOfUploadedRooms()).isEqualTo(2);
        assertThat(uploadInformation.numberOfReplacedRooms()).isZero();
        validateDbStoredElementCounts(2, 528 + 101, 4);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadSmallRoom() throws Exception {
        uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("0.01.001.json", SMALL_ROOM_JSON));

        ExamRoom room = examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies().iterator().next();
        assertThat(room.getRoomNumber()).isEqualTo("0.01.001");
        assertThat(room.getAlternativeRoomNumber()).isEqualTo("0.01");
        assertThat(room.getAlternativeName()).isEqualTo("SR");
        // A seat without a flag is usable
        assertThat(room.getSeats()).containsExactly(new ExamSeatDTO("A, 1", SeatCondition.DEFECT, 0, 0), new ExamSeatDTO("A, 2", SeatCondition.USABLE, 2, 0),
                new ExamSeatDTO("B, 1", SeatCondition.WHEELCHAIR, 0, 2), new ExamSeatDTO("B, 2", SeatCondition.USABLE, 2, 2));
        assertThat(room.getLayoutStrategies()).extracting(LayoutStrategy::getName, LayoutStrategy::getCapacity).containsExactlyInAnyOrder(tuple("default", 2), tuple("fixed", 1));
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadReplacesRoomWhoseRoomNumberDiffersOnlyInCase() throws Exception {
        uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("HS1.json", SMALL_ROOM_JSON));

        var uploadInformation = uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("hs1.json", SMALL_ROOM_JSON.replace("Small Room", "Renamed Room")));

        assertThat(uploadInformation.numberOfReplacedRooms()).isOne();
        assertThat(examRoomRepository.count()).isEqualTo(2);
        assertThat(examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies()).singleElement().satisfies(room -> {
            assertThat(room.getRoomNumber()).isEqualTo("HS1");
            assertThat(room.getName()).isEqualTo("Renamed Room");
        });
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsUnknownProperty() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"building\": \"B1\"", "\"building\": \"B1\", \"capacity\": 4")), "room.invalidJson");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsMisspelledSeatProperty() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"position\": { \"x\": 2.0, \"y\": 2.0 }", "\"positon\": { \"x\": 2.0, \"y\": 2.0 }")),
                "room.invalidJson");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsWrongType() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"x\": 2.0, \"y\": 2.0", "\"x\": \"left\", \"y\": 2.0")), "room.invalidJson");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsMissingCoordinate() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"x\": 2.0, \"y\": 2.0", "\"x\": 2.0")), "room.malformedSeat");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsNegativeCoordinate() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"x\": 2.0, \"y\": 2.0", "\"x\": -2.0, \"y\": 2.0")), "room.negativeSeatPosition");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsUnknownSeatCondition() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"flag\": \"W\"", "\"flag\": \"broken\"")), "room.invalidSeatCondition");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsLayoutWithBothTypes() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json",
                SMALL_ROOM_JSON.replace("\"fixed\": { \"useable_seats\"", "\"fixed\": { \"auto_layout\": { \"first_row\": 1, \"xspace\": 1, \"yspace\": 1 }, \"useable_seats\"")),
                "room.malformedLayout");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testExportedLayoutWithoutSeatsImportsAsTheSameRoom() throws Exception {
        String roomWithEmptyLayout = SMALL_ROOM_JSON.replace("[ { \"row_index\": 1, \"seat_index\": 1, \"aisle_adjacent\": false } ]", "[]");
        uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("0.01.001.json", roomWithEmptyLayout));
        var original = examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies();
        assertThat(original).singleElement().satisfies(room -> assertThat(room.getLayoutStrategies()).anySatisfy(layout -> {
            assertThat(layout.getName()).isEqualTo("fixed");
            assertThat(layout.getCapacity()).isZero();
        }));

        // Export leaves out the empty list, so the layout is written as an empty object
        String exported = request.performMvcRequest(get("/api/exam/rooms/admin/room/0.01.001/file")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        examRoomRepository.deleteAll();
        uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("0.01.001.json", exported));

        assertSameRooms(examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies(), original);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsIncompleteAutoLayout() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"first_row\": 1, \"xspace\": 1, \"yspace\": 1", "\"first_row\": 1, \"xspace\": 1")),
                "room.malformedLayout");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsSelectedSeatThatDoesNotExist() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"row_index\": 1, \"seat_index\": 1", "\"row_index\": 1, \"seat_index\": 5")),
                "room.seatNotFoundFixedSelection");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsRepeatedProperties() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"building\": \"B1\"", "\"building\": \"B1\", \"building\": \"B2\"")),
                "room.invalidJson");
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"fixed\":", "\"default\":")), "room.invalidJson");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsValuesThatWouldHaveToBeConverted() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"Small Room\"", "5")), "room.invalidJson");
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"xspace\": 1", "\"xspace\": \"1\"")), "room.invalidJson");
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"seat_index\": 1", "\"seat_index\": 1.7")), "room.invalidJson");
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"aisle_adjacent\": false", "\"aisle_adjacent\": 0")), "room.invalidJson");
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"x\": 2.0, \"y\": 2.0", "\"x\": 1e400, \"y\": 2.0")), "room.malformedSeat");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsTextThatIsTooLong() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("Small Room", "n".repeat(256))), "room.textTooLong");
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"fixed\"", "\"" + "l".repeat(256) + "\"")), "room.textTooLong");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsLayoutThatListsASeatTwice() throws Exception {
        String seat = "{ \"row_index\": 1, \"seat_index\": 1, \"aisle_adjacent\": false }";
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace(seat, seat + ", " + seat)), "room.duplicateSeatFixedSelection");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsMissingName() throws Exception {
        expectUploadRejected(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"name\": \"Small Room\",", "")), "room.missingNameOrBuilding");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsUnsupportedFileType() throws Exception {
        expectUploadRejected(new MockMultipartFile("files", "rooms.csv", "text/csv", "a,b".getBytes(StandardCharsets.UTF_8)), "room.unsupportedFileType");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsFileThatIsNotAZipFile() throws Exception {
        expectUploadRejected(new MockMultipartFile("files", "rooms.zip", "application/zip", "no zip".getBytes(StandardCharsets.UTF_8)), "room.invalidZipFile");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsRoomFileThatUnpacksToMoreThanTheLimit() throws Exception {
        int limit = 10 * 1024 * 1024;
        expectUploadRejected(ExamRoomZipFiles.zipFileOfBlankFiles("rooms.zip", limit + 1, "1.json"), "room.unpackedFileTooLarge");
        // A file of exactly the allowed size is read, and only its content is rejected
        expectUploadRejected(ExamRoomZipFiles.zipFileOfBlankFiles("rooms.zip", limit, "1.json"), "room.invalidJson");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsZipFilesThatTogetherUnpackToMoreThanTheLimit() throws Exception {
        // The files are no room files, but skipping them unpacks them as well
        int size = 51 * 1024 * 1024;
        var firstFile = ExamRoomZipFiles.zipFileOfBlankFiles("first.zip", size, "plan.pdf");
        var secondFile = ExamRoomZipFiles.zipFileOfBlankFiles("second.zip", size, "plan.pdf");

        expectUploadRejected(firstFile, "room.noRoomFiles");
        request.performMvcRequest(multipart(UPLOAD_URL).file(firstFile).file(secondFile)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorKey").value("room.unpackedUploadTooLarge")).andExpect(jsonPath("$.params.maxSize").value("100 MB"));
        assertThat(examRoomRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadSavesNothingIfOneFileIsInvalid() throws Exception {
        request.performMvcRequest(multipart(UPLOAD_URL).file(ExamRoomZipFiles.zipFileFourExamRooms).file(ExamRoomZipFiles.jsonFile("1.json", "{ \"name\": ")))
                .andExpect(status().isBadRequest());
        assertThat(examRoomRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUploadRejectsTheSameRoomInTwoFiles() throws Exception {
        request.performMvcRequest(multipart(UPLOAD_URL).file(ExamRoomZipFiles.zipFileSingleExamRoom).file(ExamRoomZipFiles.singleExamRoomJsonFile()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("room.duplicateRooms"));
    }

    /* Tests for the POST /exam/rooms/admin/upload/preview endpoint */

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testPreviewAsInstructorForbidden() throws Exception {
        request.performMvcRequest(multipart(PREVIEW_URL).file(ExamRoomZipFiles.singleExamRoomJsonFile())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testPreviewSavesNothingAndReportsAllProblems() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));

        var result = request
                .performMvcRequest(multipart(PREVIEW_URL).file(ExamRoomZipFiles.zipFileFourExamRooms)
                        .file(ExamRoomZipFiles.jsonFile("1.json", SMALL_ROOM_JSON.replace("\"flag\": \"W\"", "\"flag\": \"X\""))).file(ExamRoomZipFiles.jsonFile("2.json", "[]")))
                .andExpect(status().isOk()).andReturn();
        var preview = objectMapper.readValue(result.getResponse().getContentAsString(), ExamRoomImportPreviewDTO.class);

        assertThat(preview.rooms()).hasSize(4);
        assertThat(preview.rooms()).filteredOn(room -> room.replacesExistingRoom()).extracting(room -> room.room().roomNumber()).containsExactly("5602.EG.001");
        assertThat(preview.rooms()).allSatisfy(room -> assertThat(room.fileName()).startsWith(ExamRoomZipFiles.zipFileFourExamRooms.getOriginalFilename() + "/"));
        assertThat(preview.errors()).extracting(ExamRoomFileErrorDTO::fileName, ExamRoomFileErrorDTO::errorKey)
                .containsExactlyInAnyOrder(tuple("1.json", "room.invalidSeatCondition"), tuple("2.json", "room.invalidJson"));
        assertThat(examRoomRepository.count()).isOne();
    }

    /* Tests for exporting rooms */

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testExportAsInstructorForbidden() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        request.performMvcRequest(get("/api/exam/rooms/admin/export")).andExpect(status().isForbidden());
        request.performMvcRequest(get("/api/exam/rooms/admin/room/5602.EG.001/file")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testExportUnknownRoom() throws Exception {
        request.performMvcRequest(get("/api/exam/rooms/admin/room/0000.00.000/file")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testExportedRoomImportsAsTheSameRoom() throws Exception {
        uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("0.01.001.json", SMALL_ROOM_JSON));
        var original = examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies();

        var result = request.performMvcRequest(get("/api/exam/rooms/admin/room/0.01.001/file")).andExpect(status().isOk()).andExpect(header().string("filename", "0.01.001.json"))
                .andReturn();
        String exported = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        examRoomRepository.deleteAll();
        uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("0.01.001.json", exported));

        assertSameRooms(examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies(), original);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testExportedRoomWithoutLayoutsImportsAsTheSameRoom() throws Exception {
        String roomWithoutLayouts = SMALL_ROOM_JSON.substring(0, SMALL_ROOM_JSON.indexOf(",\n    \"layouts\"")) + "\n}\n";
        uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("0.01.001.json", roomWithoutLayouts));
        var original = examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies();
        assertThat(original).singleElement().satisfies(room -> assertThat(room.getLayoutStrategies()).isEmpty());

        String exported = request.performMvcRequest(get("/api/exam/rooms/admin/room/0.01.001/file")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        examRoomRepository.deleteAll();
        uploadFiles(HttpStatus.OK, ExamRoomZipFiles.jsonFile("0.01.001.json", exported));

        assertSameRooms(examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies(), original);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testExportedArchiveImportsAsTheSameRooms() throws Exception {
        // The realistic data includes rooms whose rows span several y coordinates and whose seat names repeat
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileRealisticScenario));
        var original = examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies();

        var result = request.performMvcRequest(get("/api/exam/rooms/admin/export")).andExpect(status().isOk()).andExpect(header().string("filename", "exam-rooms.zip")).andReturn();
        byte[] archive = result.getResponse().getContentAsByteArray();
        assertThat(countZipEntries(archive)).isEqualTo(59);

        examRoomRepository.deleteAll();
        uploadFiles(HttpStatus.OK, new MockMultipartFile("files", "exam-rooms.zip", "application/zip", archive));

        assertSameRooms(examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies(), original);
        validateDbStoredElementCounts(59, 14_589, 212);
    }

    private static int countZipEntries(byte[] archive) throws Exception {
        int count = 0;
        try (ZipInputStream zipInputStream = new ZipInputStream(new ByteArrayInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                assertThat(entry.getName()).endsWith(".json");
                count++;
            }
        }
        return count;
    }

    private static void assertSameRooms(Set<ExamRoom> actualRooms, Set<ExamRoom> expectedRooms) {
        Map<String, ExamRoom> actualByRoomNumber = actualRooms.stream().collect(Collectors.toMap(ExamRoom::getRoomNumber, room -> room));
        assertThat(actualByRoomNumber.keySet()).containsExactlyInAnyOrderElementsOf(expectedRooms.stream().map(ExamRoom::getRoomNumber).toList());
        Comparator<ExamSeatDTO> seatOrder = Comparator.comparingDouble(ExamSeatDTO::yCoordinate).thenComparingDouble(ExamSeatDTO::xCoordinate).thenComparing(ExamSeatDTO::name);
        for (ExamRoom expected : expectedRooms) {
            ExamRoom actual = actualByRoomNumber.get(expected.getRoomNumber());
            assertThat(actual.getName()).isEqualTo(expected.getName());
            assertThat(actual.getAlternativeName()).isEqualTo(expected.getAlternativeName());
            assertThat(actual.getAlternativeRoomNumber()).isEqualTo(expected.getAlternativeRoomNumber());
            assertThat(actual.getBuilding()).isEqualTo(expected.getBuilding());
            assertThat(actual.getSeats().stream().sorted(seatOrder).toList()).as("seats of %s", expected.getRoomNumber())
                    .isEqualTo(expected.getSeats().stream().sorted(seatOrder).toList());
            assertThat(actual.getLayoutStrategies()).as("layouts of %s", expected.getRoomNumber())
                    .extracting(LayoutStrategy::getName, LayoutStrategy::getType, LayoutStrategy::getCapacity, LayoutStrategy::getParametersJson)
                    .containsExactlyInAnyOrderElementsOf(expected.getLayoutStrategies().stream()
                            .map(layout -> tuple(layout.getName(), layout.getType(), layout.getCapacity(), layout.getParametersJson())).toList());
        }
    }

    /* Tests for the room details */

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomDetailsAsInstructor() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.jsonFile("0.01.001.json", SMALL_ROOM_JSON)));

        var details = request.get("/api/exam/rooms/room/0.01.001?courseId=" + course1.getId() + "&examId=" + exam1.getId(), HttpStatus.OK, ExamRoomDetailsDTO.class);

        assertThat(details.name()).isEqualTo("Small Room");
        assertThat(details.rows()).hasSize(2);
        assertThat(details.rows().getFirst().label()).isEqualTo("A");
        assertThat(details.rows().getFirst().seats()).extracting(seat -> seat.label(), seat -> seat.condition()).containsExactly(tuple("1", SeatCondition.DEFECT),
                tuple("2", SeatCondition.USABLE));
        assertThat(details.layoutStrategies()).hasSize(2);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetExamRoomDetailsInstructorOfAnotherCourseForbidden() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        Course otherCourse = courseUtilService.addEmptyCourse();
        Exam otherExam = examUtilService.addExam(otherCourse);

        request.get("/api/exam/rooms/room/5602.EG.001?courseId=" + otherCourse.getId() + "&examId=" + otherExam.getId(), HttpStatus.FORBIDDEN, Void.class);
        request.get("/api/exam/rooms/admin/room/5602.EG.001", HttpStatus.FORBIDDEN, Void.class);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testGetExamRoomDetailsAsAdmin() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));

        var details = request.get("/api/exam/rooms/admin/room/5602.EG.001", HttpStatus.OK, ExamRoomDetailsDTO.class);

        assertThat(details.alternativeName()).isEqualTo("HS1");
        assertThat(details.rows().stream().mapToInt(row -> row.seats().size()).sum()).isEqualTo(528);
        request.get("/api/exam/rooms/admin/room/0000.00.000", HttpStatus.NOT_FOUND, Void.class);
    }

    /* Tests for deleting a room */

    private void useNewestVersionInExam1(String roomNumber) {
        ExamRoom room = examRoomRepository.findAllNewestExamRoomVersions().stream().filter(examRoom -> examRoom.getRoomNumber().equals(roomNumber)).findFirst().orElseThrow();
        ExamRoomExamAssignment assignment = new ExamRoomExamAssignment();
        assignment.setExam(exam1);
        assignment.setExamRoom(room);
        examRoomExamAssignmentRepository.save(assignment);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testDeleteExamRoomAsInstructorForbidden() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        request.delete("/api/exam/rooms/admin/room/5602.EG.001", HttpStatus.FORBIDDEN);
        assertThat(examRoomRepository.count()).isOne();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteExamRoom() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileFourExamRooms));

        var deletionSummary = request.delete("/api/exam/rooms/admin/room/5602.EG.001", new LinkedMultiValueMap<>(), null, ExamRoomDeletionSummaryDTO.class, HttpStatus.OK);

        validateDeletionSummary(deletionSummary, 1);
        assertThat(examRoomRepository.findAllIdsByRoomNumber("5602.EG.001")).isEmpty();
        assertThat(examRoomRepository.count()).isEqualTo(3);
        request.delete("/api/exam/rooms/admin/room/5602.EG.001", HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteExamRoomUsedByAnExamIsRejected() throws Exception {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        useNewestVersionInExam1("5602.EG.001");
        // A newer version replaces the room, but the exam still uses the older one
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));

        var overview = request.get("/api/exam/rooms/admin/overview", HttpStatus.OK, ExamRoomOverviewDTO.class);
        assertThat(overview.newestUniqueExamRooms()).singleElement().satisfies(room -> assertThat(room.numberOfExams()).isOne());

        request.performMvcRequest(delete("/api/exam/rooms/admin/room/5602.EG.001")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("room.inUse"));
        assertThat(examRoomRepository.count()).isEqualTo(2);
    }

}
