package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.byLessThan;

import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.core.type.TypeReference;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;
import de.tum.cit.aet.artemis.exam.dto.room.AttendanceCheckerAppExamInformationDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamDistributionCapacityDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomForDistributionDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamSeatDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ReseatInformationDTO;
import de.tum.cit.aet.artemis.exam.dto.room.SeatsOfExamRoomDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomExamAssignmentRepository;
import de.tum.cit.aet.artemis.exam.service.ExamRoomDistributionService;
import de.tum.cit.aet.artemis.exam.service.ExamRoomService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamRoomTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamUserTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamRoomZipFiles;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class ExamRoomDistributionIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "roomdistributionintegration";

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ExamRoomTestRepository examRoomRepository;

    @Autowired
    private ExamRoomService examRoomService;

    @Autowired
    private ExamRoomDistributionService examRoomDistributionService;

    @Autowired
    private ExamUserTestRepository examUserRepository;

    private static final String STUDENT_LOGIN = TEST_PREFIX + "student1";

    private static final String TUTOR_LOGIN = TEST_PREFIX + "tutor1";

    private static final String EDITOR_LOGIN = TEST_PREFIX + "editor1";

    private static final String INSTRUCTOR_LOGIN = TEST_PREFIX + "instructor1";

    private static final int NUMBER_OF_STUDENTS = 15;

    /** Enough students to need several rooms or an alternative layout. Only for the tests that are about this, because creating and registering them takes most of their time. */
    private static final int NUMBER_OF_STUDENTS_FILLING_ROOMS = 200;

    private Course course1;

    private Exam exam1;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, 1, 1, 1);

        course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam1 = examUtilService.addExam(course1);
    }

    @AfterEach
    void tearDown() {
        examRoomRepository.deleteAll();
    }

    /* Tests for the POST /api/exam/courses/{courseId}/exams/{examId}/distribute-registered-students endpoint */

    @Test
    @WithMockUser(username = STUDENT_LOGIN, roles = "USER")
    void testDistributeRegisteredStudentsAsStudent() throws Exception {
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/distribute-registered-students", Set.of(), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testDistributeRegisteredStudentsAsTutor() throws Exception {
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/distribute-registered-students", Set.of(), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testDistributeRegisteredStudentsAsEditor() throws Exception {
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/distribute-registered-students", Set.of(), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testDistributeRegisteredStudentsAsInstructor() throws Exception {
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/distribute-registered-students", Set.of(), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDistributeRegisteredStudentsAsAdmin() throws Exception {
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/distribute-registered-students", Set.of(), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testDistributeRegisteredStudentsTooFewSeats() throws Exception {
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Exam exam = examUtilService.addExam(course);
        registerStudentsFillingRooms(exam);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);

        var ids = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("5602.EG.001"));
        request.post("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/distribute-registered-students", ids, HttpStatus.BAD_REQUEST);

        verifyAllUsersAreNotDistributed(exam);
    }

    void verifyAllUsersAreNotDistributed(Exam exam) {
        Exam storedExam = examRepository.findByIdWithExamUsersElseThrow(exam.getId());
        assertThat(storedExam).isNotNull();
        assertThat(storedExam.getExamUsers()).isNotEmpty().allSatisfy(examUser -> {
            assertThat(examUser.getPlannedRoom()).isNull();
            assertThat(examUser.getPlannedSeat()).isNull();
        });
    }

    void verifyAllUsersAreDistributedAcrossExactly(Exam exam, String... roomNumbers) {
        Exam storedExam = examRepository.findByIdWithExamUsersElseThrow(exam.getId());
        Set<String> encounteredRoomsAndSeats = new HashSet<>();
        assertThat(storedExam).isNotNull();
        assertThat(storedExam.getExamUsers()).isNotEmpty().allSatisfy(examUser -> {
            assertThat(examUser.getPlannedRoom()).isNotBlank();
            assertThat(examUser.getPlannedSeat()).isNotBlank();
            String roomAndSeat = examUser.getPlannedRoom() + '\u0000' + examUser.getPlannedSeat();
            assertThat(encounteredRoomsAndSeats).doesNotContain(roomAndSeat);
            encounteredRoomsAndSeats.add(roomAndSeat);
        });

        var usedRooms = storedExam.getExamUsers().stream().map(ExamUser::getPlannedRoom).collect(Collectors.toSet());
        assertThat(usedRooms).containsExactlyInAnyOrder(roomNumbers);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void failedReplacementKeepsThePreviousRoomsAndSeats(@Autowired ExamRoomExamAssignmentRepository assignments) {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 3);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);
        var roomIds = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("5602.EG.001")).stream().toList();
        examRoomDistributionService.distributeRegisteredStudents(exam1.getId(), roomIds, true, 0.0);
        var before = examUserRepository.findForAttendanceByExamId(exam1.getId());

        // Simulate a room removed after layout selection. The database must reject its foreign key.
        var missingRoom = new ExamRoom();
        missingRoom.setId(Long.MAX_VALUE);
        assertThatThrownBy(() -> assignments.publishSeatingPlan(exam1, List.of(missingRoom),
                () -> examUserRepository.findForSeatAssignmentByExamId(exam1.getId()).forEach(user -> user.setPlannedSeat("changed"))))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(examRoomRepository.findAllByExamId(exam1.getId())).extracting(ExamRoom::getId).containsExactlyElementsOf(roomIds);
        assertThat(examUserRepository.findForAttendanceByExamId(exam1.getId())).containsExactlyInAnyOrderElementsOf(before);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testDistributeRegisteredStudentsEnoughSeats() throws Exception {
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Exam exam = examUtilService.addExam(course);
        registerStudentsFillingRooms(exam);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);

        var ids = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("5602.EG.001", "0101.02.179"));
        request.postWithoutResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/distribute-registered-students", ids, HttpStatus.OK);

        verifyAllUsersAreDistributedAcrossExactly(exam, "5602.EG.001", "0101.02.179");
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testDistributeRegisteredStudentsAllowAlternativeLayouts() throws Exception {
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Exam exam = examUtilService.addExam(course);
        registerStudentsFillingRooms(exam);

        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);
        var ids = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("5602.EG.001"));
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/distribute-registered-students?useOnlyDefaultLayouts=false", ids,
                HttpStatus.OK);

        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select ")).hasSizeLessThan(20);
        verifyAllUsersAreDistributedAcrossExactly(exam, "5602.EG.001");
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testDistributeRegisteredStudentsAllowAlternativeLayoutsButStillTooFewSeats() throws Exception {
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Exam exam = examUtilService.addExam(course);
        registerStudentsFillingRooms(exam);

        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);
        var ids = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("0101.02.179"));
        request.postWithoutResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/distribute-registered-students?useOnlyDefaultLayouts=false", ids,
                HttpStatus.BAD_REQUEST);

        verifyAllUsersAreNotDistributed(exam);
    }

    /* Tests for the GET /api/exam/courses/{courseId}/exams/{examId}/attendance-checker-information endpoint */

    @Test
    @WithMockUser(username = STUDENT_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationAsStudent() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 1);

        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.FORBIDDEN,
                AttendanceCheckerAppExamInformationDTO.class);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationAsTutor() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.BAD_REQUEST,
                AttendanceCheckerAppExamInformationDTO.class);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationAsEditor() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.BAD_REQUEST,
                AttendanceCheckerAppExamInformationDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationAsInstructor() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.BAD_REQUEST,
                AttendanceCheckerAppExamInformationDTO.class);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testGetAttendanceCheckerInformationAsAdmin() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.BAD_REQUEST,
                AttendanceCheckerAppExamInformationDTO.class);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationRegisteredStudentsButNotDistributed() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 1);

        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.BAD_REQUEST,
                AttendanceCheckerAppExamInformationDTO.class);
    }

    void verifyBasicAttendanceCheckerInformation(AttendanceCheckerAppExamInformationDTO attendanceCheckerInformation) {
        assertThat(attendanceCheckerInformation.examId()).isEqualTo(exam1.getId());
        assertThat(attendanceCheckerInformation.examTitle()).isEqualTo(exam1.getTitle());
        assertThat(attendanceCheckerInformation.startDate()).isCloseTo(exam1.getStartDate(), byLessThan(1, ChronoUnit.SECONDS));
        assertThat(attendanceCheckerInformation.endDate()).isCloseTo(exam1.getEndDate(), byLessThan(1, ChronoUnit.SECONDS));
        assertThat(!attendanceCheckerInformation.examMode().isReal()).isFalse();
        assertThat(attendanceCheckerInformation.courseId()).isEqualTo(course1.getId());
        assertThat(attendanceCheckerInformation.courseTitle()).isEqualTo(course1.getTitle());
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationRegisteredStudentsWithAutomaticDistribution() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 10);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);
        List<Long> ids = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("5602.EG.001")).stream().toList();
        examRoomDistributionService.distributeRegisteredStudents(exam1.getId(), ids, true, 0.0);

        queryInterceptor.startQueryCount();
        var attendanceCheckerInformation = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.OK,
                AttendanceCheckerAppExamInformationDTO.class);

        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select ")).hasSizeLessThan(14);
        verifyBasicAttendanceCheckerInformation(attendanceCheckerInformation);
        assertThat(attendanceCheckerInformation.examRoomsUsedInExam()).hasSize(1);
        assertThat(attendanceCheckerInformation.examUsersWithExamRoomAndSeat()).hasSize(10);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationOmitsEmail() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 3);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);
        List<Long> ids = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("5602.EG.001")).stream().toList();
        examRoomDistributionService.distributeRegisteredStudents(exam1.getId(), ids, true, 0.0);
        for (ExamUser examUser : examUserRepository.findAllByExamId(exam1.getId())) {
            examUser.setSigningImagePath("/api/core/files/exam/signature.png");
            examUserRepository.save(examUser);
        }

        var information = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.OK, Map.class);

        var students = (List<Map<String, Object>>) information.get("examUsersWithExamRoomAndSeat");
        assertThat(students).hasSize(3).allSatisfy(student -> {
            assertThat(student).doesNotContainKey("email");
            assertThat(student).containsEntry("signingImagePath", "/api/core/files/exam/signature.png");
            assertThat(student).containsKeys("login", "firstName", "plannedLocation");
        });
    }

    void distributeStudentsLegacyWay(int numberOfStudents) {
        for (int i = 1; i <= numberOfStudents; i++) {
            String login = TEST_PREFIX + "student" + i;
            User user = userTestRepository.findOneWithExamUsersByLogin(login).orElseThrow();
            ExamUser examUser = user.getExamUsers().stream().filter(examUser1 -> examUser1.getExam().getId().equals(exam1.getId())).findAny().orElseThrow();

            examUser.setPlannedRoom("Room" + i);
            examUser.setPlannedSeat("2, " + i * 2 + 1);
            examUserRepository.save(examUser);
        }
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationRegisteredStudentsWithLegacyDistribution() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 10);

        distributeStudentsLegacyWay(10);

        var attendanceCheckerInformation = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.OK,
                AttendanceCheckerAppExamInformationDTO.class);

        verifyBasicAttendanceCheckerInformation(attendanceCheckerInformation);
        assertThat(attendanceCheckerInformation.examRoomsUsedInExam()).isNullOrEmpty();
        assertThat(attendanceCheckerInformation.examUsersWithExamRoomAndSeat()).hasSize(10);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationRegisteredStudentsWithLegacyDistributionNotAllDistributed() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 10);

        distributeStudentsLegacyWay(5);

        var attendanceCheckerInformation = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.OK,
                AttendanceCheckerAppExamInformationDTO.class);

        verifyBasicAttendanceCheckerInformation(attendanceCheckerInformation);
        assertThat(attendanceCheckerInformation.examRoomsUsedInExam()).isNullOrEmpty();
        assertThat(attendanceCheckerInformation.examUsersWithExamRoomAndSeat()).hasSize(10);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationWithStudentsAssignedReturnAllRegisteredRooms() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 10);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);
        List<Long> ids = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("0101.01.135", "0101.02.179", "0101.Z1.090", "5602.EG.001")).stream().toList();
        examRoomDistributionService.distributeRegisteredStudents(exam1.getId(), ids, true, 0.0);

        var attendanceCheckerInformation = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.OK,
                AttendanceCheckerAppExamInformationDTO.class);

        verifyBasicAttendanceCheckerInformation(attendanceCheckerInformation);
        assertThat(attendanceCheckerInformation.examRoomsUsedInExam()).hasSize(4);
        assertThat(attendanceCheckerInformation.examUsersWithExamRoomAndSeat()).hasSize(10);
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void testGetAttendanceCheckerInformationRegisteredStudentsWithAutomaticDistributionNotAllDistributed() throws Exception {
        uploadFourRoomsAndDistributeStudentsInExam1(10);
        // another five students, who are not distributed yet
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 11, 15);

        var attendanceCheckerInformation = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.OK,
                AttendanceCheckerAppExamInformationDTO.class);

        verifyBasicAttendanceCheckerInformation(attendanceCheckerInformation);
        assertThat(attendanceCheckerInformation.examUsersWithExamRoomAndSeat()).hasSize(15);

        List<Map<String, Object>> examUsers = (List<Map<String, Object>>) request
                .get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/attendance-checker-information", HttpStatus.OK, Map.class)
                .get("examUsersWithExamRoomAndSeat");
        assertThat(examUsers).hasSize(15);  // sanity check

        long unseatedUsersCount = examUsers.stream().map(user -> (Map<String, Object>) user.get("plannedLocation"))
                .filter(plannedLocation -> "No Room set".equalsIgnoreCase((String) plannedLocation.get("roomNumber"))).count();

        assertThat(unseatedUsersCount).isEqualTo(5);
    }

    /* Tests for the GET /api/exam/courses/{courseId}/exams/{examId}/rooms-used endpoint */

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testGetUsedRoomsAsEditorShouldBeForbidden() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/rooms-used", HttpStatus.FORBIDDEN, Set.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetUsedRoomsAsInstructorShouldBeAllowed() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/rooms-used", HttpStatus.OK, Set.class);
    }

    private void uploadFourRoomsAndDistributeStudentsInExam1(int numberOfStudents) {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, numberOfStudents);
        uploadFourRoomsAndDistributeRegisteredStudentsInExam1();
    }

    private void uploadFourRoomsAndDistributeRegisteredStudentsInExam1() {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);
        List<Long> ids = examRoomRepository.findAllNewestExamRoomVersions().stream().map(ExamRoom::getId).toList();
        examRoomDistributionService.distributeRegisteredStudents(exam1.getId(), ids, true, 0.1);
    }

    private void registerStudentsFillingRooms(Exam exam) {
        userUtilService.addStudents(TEST_PREFIX, NUMBER_OF_STUDENTS + 1, NUMBER_OF_STUDENTS_FILLING_ROOMS);
        examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, NUMBER_OF_STUDENTS_FILLING_ROOMS);
    }

    private void reloadExam1WithExamUsers() {
        exam1 = examRepository.findByIdWithExamUsersElseThrow(exam1.getId());
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetUsedRoomsOfExam() throws Exception {
        registerStudentsFillingRooms(exam1);
        uploadFourRoomsAndDistributeRegisteredStudentsInExam1();

        queryInterceptor.startQueryCount();
        Set<ExamRoomForDistributionDTO> usedRooms = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/rooms-used", HttpStatus.OK,
                new TypeReference<>() {
                });
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("exam_seats"));
        assertThat(usedRooms).hasSize(4);
        Set<ExamRoomForDistributionDTO> expectedRooms = examRoomRepository.findAllNewestExamRoomVersions().stream().map(room -> new ExamRoomForDistributionDTO(room.getId(),
                room.getRoomNumber(), room.getAlternativeRoomNumber(), room.getName(), room.getAlternativeName(), room.getBuilding())).collect(Collectors.toSet());
        assertThat(usedRooms).isEqualTo(expectedRooms);
    }

    /* Tests for the GET /api/exam/courses/{courseId}/exams/{examId}/rooms/distribution-data endpoint */

    private String roomsUrl(Course course, Exam exam) {
        return "/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/rooms";
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testGetRoomDataForDistributionAsEditorShouldBeForbidden() throws Exception {
        request.get(roomsUrl(course1, exam1) + "/distribution-data", HttpStatus.FORBIDDEN, Set.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetRoomDataForDistributionAsInstructorShouldBeAllowed() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);

        request.get(roomsUrl(course1, exam1) + "/distribution-data", HttpStatus.OK, Set.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetRoomDataForDistributionExamOfAnotherCourseShouldBeRejected() throws Exception {
        Course otherCourse = courseUtilService.addEmptyCourse();
        Exam otherExam = examUtilService.addExam(otherCourse);

        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + otherExam.getId() + "/rooms/distribution-data", HttpStatus.CONFLICT, Set.class);
    }

    /* Tests for the GET /api/exam/courses/{courseId}/exams/{examId}/rooms/distribution-capacities endpoint */

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testGetDistributionCapacitiesAsEditorShouldBeForbidden() throws Exception {
        request.get(roomsUrl(course1, exam1) + "/distribution-capacities?reserveFactor=0.1&examRoomIds=1", HttpStatus.FORBIDDEN, ExamDistributionCapacityDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetDistributionCapacitiesAsInstructorShouldBeAllowed() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);
        ExamRoom room = examRoomRepository.findAllNewestExamRoomVersions().stream().findFirst().orElseThrow();

        request.get(roomsUrl(course1, exam1) + "/distribution-capacities?reserveFactor=0.1&examRoomIds=" + room.getId(), HttpStatus.OK, ExamDistributionCapacityDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetDistributionCapacitiesExamOfAnotherCourseShouldBeRejected() throws Exception {
        Course otherCourse = courseUtilService.addEmptyCourse();
        Exam otherExam = examUtilService.addExam(otherCourse);

        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + otherExam.getId() + "/rooms/distribution-capacities?reserveFactor=0.1&examRoomIds=1", HttpStatus.CONFLICT,
                ExamDistributionCapacityDTO.class);
    }

    /* Tests for the GET /api/exam/courses/{courseId}/exams/{examId}/rooms/{examRoomId}/seats endpoint */

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testGetSeatsInRoomAsEditorShouldBeForbidden() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);
        ExamRoom room = examRoomRepository.findAllNewestExamRoomVersions().stream().findFirst().orElseThrow();

        request.get(roomsUrl(course1, exam1) + "/" + room.getId() + "/seats", HttpStatus.FORBIDDEN, SeatsOfExamRoomDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetSeatsInRoomAsInstructorShouldBeAllowed() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);
        ExamRoom room = examRoomRepository.findAllNewestExamRoomVersions().stream().findFirst().orElseThrow();

        request.get(roomsUrl(course1, exam1) + "/" + room.getId() + "/seats", HttpStatus.OK, SeatsOfExamRoomDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetSeatsInRoomExamOfAnotherCourseShouldBeRejected() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileSingleExamRoom);
        ExamRoom room = examRoomRepository.findAllNewestExamRoomVersions().stream().findFirst().orElseThrow();
        Course otherCourse = courseUtilService.addEmptyCourse();
        Exam otherExam = examUtilService.addExam(otherCourse);

        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + otherExam.getId() + "/rooms/" + room.getId() + "/seats", HttpStatus.CONFLICT, SeatsOfExamRoomDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testGetSeatsInRoom() throws Exception {
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileRealisticScenario);

        for (ExamRoom room : examRoomRepository.findAllNewestExamRoomVersions()) {
            SeatsOfExamRoomDTO seatsOfRoom = request.get(roomsUrl(course1, exam1) + "/" + room.getId() + "/seats", HttpStatus.OK, SeatsOfExamRoomDTO.class);
            var expectedSeatNames = room.getSeats().stream().map(ExamSeatDTO::name).toList();

            assertThat(seatsOfRoom.seats()).hasSize(expectedSeatNames.size());
            assertThat(seatsOfRoom.seats()).isEqualTo(expectedSeatNames);
        }
    }

    /* Tests for the POST /api/exam/courses/{courseId}/exams/{examId}/reseat-student endpoint */

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void testReseatStudentAsEditorShouldBeForbidden() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, NUMBER_OF_STUDENTS);
        reloadExam1WithExamUsers();
        ExamUser anyExamUser = exam1.getExamUsers().stream().findAny().orElseThrow();
        ReseatInformationDTO reseatInformation = new ReseatInformationDTO(anyExamUser.getId(), "SOME.ROOM", "SOME.SEAT");

        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/reseat-student", reseatInformation, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void reseatingRejectsARegistrationFromAnotherExam() throws Exception {
        Exam otherExam = examUtilService.addExam(course1);
        examUtilService.registerUsersForExamAndSaveExam(otherExam, TEST_PREFIX, 1);
        var registration = examUserRepository.findAllByExamId(otherExam.getId()).getFirst();
        var move = new ReseatInformationDTO(registration.getId(), "SOME.ROOM", "SOME.SEAT");

        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/reseat-student", move, HttpStatus.NOT_FOUND);
        var unchanged = examUserRepository.findById(registration.getId()).orElseThrow();
        assertThat(unchanged.getPlannedRoom()).isNull();
        assertThat(unchanged.getPlannedSeat()).isNull();
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testReseatStudentAsInstructorShouldBeAllowed() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, NUMBER_OF_STUDENTS);
        reloadExam1WithExamUsers();
        ExamUser anyExamUser = exam1.getExamUsers().stream().findAny().orElseThrow();
        ReseatInformationDTO reseatInformation = new ReseatInformationDTO(anyExamUser.getId(), "SOME.ROOM", "SOME.SEAT");

        request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/reseat-student", reseatInformation, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testReseatStudentAsInstructorFixedSeat() throws Exception {
        uploadFourRoomsAndDistributeStudentsInExam1(NUMBER_OF_STUDENTS);
        reloadExam1WithExamUsers();

        ExamUser anyExamUser = exam1.getExamUsers().stream().findAny().orElseThrow();

        ReseatInformationDTO reseatInformation = new ReseatInformationDTO(anyExamUser.getId(), "SOME.ROOM", "SOME.SEAT");
        request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/reseat-student", reseatInformation, HttpStatus.OK);

        anyExamUser = examUserRepository.findById(anyExamUser.getId()).orElseThrow();  // refresh exam user

        assertThat(anyExamUser.getPlannedRoom()).isEqualTo("SOME.ROOM");
        assertThat(anyExamUser.getPlannedSeat()).isEqualTo("SOME.SEAT");
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void reseatingTheLastStudentOfARoomDoesNotMoveThemBack() throws Exception {
        uploadFourRoomsAndDistributeStudentsInExam1(1);
        reloadExam1WithExamUsers();
        ExamUser onlyStudent = exam1.getExamUsers().iterator().next();
        assertThat(onlyStudent.getPlannedRoom()).isNotBlank();

        ReseatInformationDTO reseatInformation = new ReseatInformationDTO(onlyStudent.getId(), "SOME.ROOM", "SOME.SEAT");
        request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/reseat-student", reseatInformation, HttpStatus.OK);

        // the gap in the old room is filled with its last student, which must not be the student who just left
        ExamUser reseatedStudent = examUserRepository.findById(onlyStudent.getId()).orElseThrow();
        assertThat(reseatedStudent.getPlannedRoom()).isEqualTo("SOME.ROOM");
        assertThat(reseatedStudent.getPlannedSeat()).isEqualTo("SOME.SEAT");
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void occupiedSeatReportsOnlyTheConflictingLoginAndLeavesBothRegistrationsInPlace() throws Exception {
        uploadFourRoomsAndDistributeStudentsInExam1(NUMBER_OF_STUDENTS);
        reloadExam1WithExamUsers();
        var registrations = exam1.getExamUsers().iterator();
        var target = registrations.next();
        var occupant = registrations.next();
        var move = new ReseatInformationDTO(target.getId(), occupant.getPlannedRoom(), occupant.getPlannedSeat());

        var response = request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/reseat-student", move, HttpStatus.BAD_REQUEST, null);
        assertThat(response.getContentAsString()).contains("room.seatTaken", occupant.getUser().getLogin());
        for (var registration : List.of(target, occupant)) {
            var persisted = examUserRepository.findById(registration.getId()).orElseThrow();
            assertThat(persisted.getPlannedRoom()).isEqualTo(registration.getPlannedRoom());
            assertThat(persisted.getPlannedSeat()).isEqualTo(registration.getPlannedSeat());
        }
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void testReseatStudentAsInstructorDynamicSeat() throws Exception {
        registerStudentsFillingRooms(exam1);
        uploadFourRoomsAndDistributeRegisteredStudentsInExam1();
        reloadExam1WithExamUsers();

        ExamUser anyExamUser = exam1.getExamUsers().stream().findAny().orElseThrow();
        final String initialPlannedRoom = anyExamUser.getPlannedRoom();
        ExamRoom roomToDistributeTo = examRoomRepository.findAllNewestExamRoomVersions().stream().filter(examRoom -> !examRoom.getRoomNumber().equals(initialPlannedRoom)).findAny()
                .orElseThrow();

        ReseatInformationDTO reseatInformation = new ReseatInformationDTO(anyExamUser.getId(), roomToDistributeTo.getRoomNumber(), null);
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/reseat-student", reseatInformation, HttpStatus.OK);

        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select ")).hasSizeLessThan(25);
        anyExamUser = examUserRepository.findById(anyExamUser.getId()).orElseThrow();  // refresh exam user

        assertThat(anyExamUser.getPlannedRoom()).isEqualTo(roomToDistributeTo.getRoomNumber());
        assertThat(anyExamUser.getPlannedSeat()).isNotBlank();
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void distributionCapacityRejectsInvalidReserveAndEmptySelection() throws Exception {
        long roomCount = examRoomRepository.count();
        String url = roomsUrl(course1, exam1) + "/distribution-capacities";
        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url).param("reserveFactor", "1.01").param("examRoomIds", "1"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.errorKey").value("reserveFactorOutOfRange"));
        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url).param("reserveFactor", "0.0").param("examRoomIds", ""))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.errorKey").value("noRoomIDs"));
        assertThat(examRoomRepository.count()).isEqualTo(roomCount);
    }

}
