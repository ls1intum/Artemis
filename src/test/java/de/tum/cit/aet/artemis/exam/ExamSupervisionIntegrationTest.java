package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.byLessThan;
import static org.assertj.core.api.Assertions.tuple;

import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.supervision.SeatingPlanIdentifier;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionContextDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionRoomDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionSeatingPlanDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionSeatingPlanEntryDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;
import de.tum.cit.aet.artemis.exam.service.ExamRoomDistributionService;
import de.tum.cit.aet.artemis.exam.service.ExamRoomService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamRoomTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamRoomZipFiles;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class ExamSupervisionIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "examsupervision";

    private static final String STUDENT_LOGIN = TEST_PREFIX + "student1";

    private static final String TUTOR_LOGIN = TEST_PREFIX + "tutor1";

    private static final String EDITOR_LOGIN = TEST_PREFIX + "editor1";

    private static final String INSTRUCTOR_LOGIN = TEST_PREFIX + "instructor1";

    private static final int NUMBER_OF_STUDENTS = 10;

    private static final String FIRST_ROOM = "0101.Z1.090";

    private static final String SECOND_ROOM = "5602.EG.001";

    private static final List<String> FIRST_NAMES = List.of("Lea", "Mia", "Jonas", "Paul", "Emre", "Anna", "Linh", "Tom", "Eva", "Max");

    private static final List<String> LAST_NAMES = List.of("Zander", "Ärger", "Abel", "Becker", "Öztürk", "Müller", "Nguyen", "Schmidt", "Weber", "Fischer");

    private static final String REGISTRATION_NUMBER_PREFIX = "03712";

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExamRoomTestRepository examRoomRepository;

    @Autowired
    private ExamRoomService examRoomService;

    @Autowired
    private ExamRoomDistributionService examRoomDistributionService;

    @Autowired
    private ExamUserRepository examUserRepository;

    @Autowired
    private FeatureToggleService featureToggleService;

    private Course course;

    private Exam exam;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, 1, 1, 1);
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam = examUtilService.addExam(course);
        featureToggleService.enableFeature(Feature.ExamSupervision);
    }

    @AfterEach
    void tearDown() {
        featureToggleService.disableFeature(Feature.ExamSupervision);
        examRoomRepository.deleteAll();
    }

    private String contextUrl(long courseId, long examId) {
        return "/api/exam/courses/" + courseId + "/exams/" + examId + "/supervision";
    }

    private long newestRoomId(String roomNumber) {
        return examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of(roomNumber)).iterator().next();
    }

    /**
     * Registers all students and seats them in {@link #FIRST_ROOM}, with {@link #SECOND_ROOM} assigned to the exam but empty.
     */
    private void distributeStudentsToFirstRoom() {
        examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, NUMBER_OF_STUDENTS);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);
        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), List.of(newestRoomId(FIRST_ROOM), newestRoomId(SECOND_ROOM)), true, 0.0);
    }

    private ExamUser examUserOf(String login) {
        return examUserRepository.findAllByExamId(exam.getId()).stream().filter(examUser -> examUser.getUser().getLogin().equals(login)).findFirst().orElseThrow();
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void shouldReturnExamAndRoomsWithStudentCountsWhenTutorRequestsContext() throws Exception {
        distributeStudentsToFirstRoom();

        var context = request.get(contextUrl(course.getId(), exam.getId()), HttpStatus.OK, ExamSupervisionContextDTO.class);

        assertThat(context.examId()).isEqualTo(exam.getId());
        assertThat(context.title()).isEqualTo(exam.getTitle());
        assertThat(context.startDate()).isCloseTo(exam.getStartDate(), byLessThan(1, ChronoUnit.SECONDS));
        assertThat(context.endDate()).isCloseTo(exam.getEndDate(), byLessThan(1, ChronoUnit.SECONDS));
        assertThat(context.rooms()).extracting(ExamSupervisionRoomDTO::roomNumber, ExamSupervisionRoomDTO::studentCount).containsExactly(tuple(FIRST_ROOM, NUMBER_OF_STUDENTS),
                tuple(SECOND_ROOM, 0));
        assertThat(context.rooms()).allSatisfy(room -> {
            assertThat(room.id()).isPositive();
            assertThat(room.name()).isNotBlank();
            assertThat(room.building()).isNotBlank();
        });
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void shouldCountStudentInActualRoomWhenActualRoomAndSeatAreSet() throws Exception {
        distributeStudentsToFirstRoom();
        ExamUser moved = examUserOf(TEST_PREFIX + "student1");
        moved.setActualRoom(SECOND_ROOM.toLowerCase(Locale.ROOT));
        moved.setActualSeat("A1");
        examUserRepository.save(moved);
        ExamUser withoutActualSeat = examUserOf(TEST_PREFIX + "student2");
        withoutActualSeat.setActualRoom(SECOND_ROOM);
        withoutActualSeat.setActualSeat(" ");
        examUserRepository.save(withoutActualSeat);

        var context = request.get(contextUrl(course.getId(), exam.getId()), HttpStatus.OK, ExamSupervisionContextDTO.class);

        assertThat(context.rooms()).extracting(ExamSupervisionRoomDTO::roomNumber, ExamSupervisionRoomDTO::studentCount).containsExactly(tuple(FIRST_ROOM, NUMBER_OF_STUDENTS - 1),
                tuple(SECOND_ROOM, 1));
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void shouldReturnNoRoomsWhenNoRoomIsAssignedToExam() throws Exception {
        examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, NUMBER_OF_STUDENTS);

        var context = request.get(contextUrl(course.getId(), exam.getId()), HttpStatus.OK, ExamSupervisionContextDTO.class);

        assertThat(context.examId()).isEqualTo(exam.getId());
        assertThat(context.rooms()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = STUDENT_LOGIN, roles = "USER")
    void shouldReturnForbiddenWhenStudentRequestsContext() throws Exception {
        request.get(contextUrl(course.getId(), exam.getId()), HttpStatus.FORBIDDEN, ExamSupervisionContextDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldReturnForbiddenWhenFeatureIsDisabled() throws Exception {
        featureToggleService.disableFeature(Feature.ExamSupervision);

        request.get(contextUrl(course.getId(), exam.getId()), HttpStatus.FORBIDDEN, ExamSupervisionContextDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldReturnConflictWhenExamBelongsToAnotherCourse() throws Exception {
        Exam otherExam = examUtilService.addExam(courseUtilService.addEmptyCourse());

        request.get(contextUrl(course.getId(), otherExam.getId()), HttpStatus.CONFLICT, ExamSupervisionContextDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldReturnNotFoundWhenExamDoesNotExist() throws Exception {
        request.get(contextUrl(course.getId(), Long.MAX_VALUE), HttpStatus.NOT_FOUND, ExamSupervisionContextDTO.class);
    }

    private String seatingPlanUrl(long roomId, String identifier) {
        return contextUrl(course.getId(), exam.getId()) + "/rooms/" + roomId + "/seating-plan?identifier=" + identifier;
    }

    /**
     * Gives student {@code i} the last name {@code LAST_NAMES[i - 1]} and a registration number starting with {@link #REGISTRATION_NUMBER_PREFIX}, so that no
     * identifier of a student contains another one.
     */
    private void nameStudents() {
        for (int i = 1; i <= NUMBER_OF_STUDENTS; i++) {
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student" + i);
            student.setFirstName(FIRST_NAMES.get(i - 1));
            student.setLastName(LAST_NAMES.get(i - 1));
            student.setRegistrationNumber(REGISTRATION_NUMBER_PREFIX + String.format(Locale.ROOT, "%03d", i));
            userTestRepository.save(student);
        }
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldLabelStudentsByNameInGermanOrderWhenEditorRequestsSeatingPlan() throws Exception {
        distributeStudentsToFirstRoom();
        nameStudents();

        var seatingPlan = request.get(seatingPlanUrl(newestRoomId(FIRST_ROOM), "NAME"), HttpStatus.OK, ExamSupervisionSeatingPlanDTO.class);

        assertThat(seatingPlan.roomNumber()).isEqualTo(FIRST_ROOM);
        assertThat(seatingPlan.roomName()).isNotBlank();
        assertThat(seatingPlan.identifier()).isEqualTo(SeatingPlanIdentifier.NAME);
        assertThat(seatingPlan.entries()).extracting(ExamSupervisionSeatingPlanEntryDTO::label).containsExactly("Abel, Jonas", "Ärger, Mia", "Becker, Paul", "Fischer, Max",
                "Müller, Anna", "Nguyen, Linh", "Öztürk, Emre", "Schmidt, Tom", "Weber, Eva", "Zander, Lea");
        assertThat(seatingPlan.entries()).extracting(ExamSupervisionSeatingPlanEntryDTO::seat).doesNotContainNull().doesNotHaveDuplicates();
    }

    @ParameterizedTest
    @EnumSource(SeatingPlanIdentifier.class)
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldContainNoOtherIdentifierWhenSeatingPlanIsRequested(SeatingPlanIdentifier identifier) throws Exception {
        distributeStudentsToFirstRoom();
        nameStudents();

        String json = request.get(seatingPlanUrl(newestRoomId(FIRST_ROOM), identifier.name()), HttpStatus.OK, String.class);

        if (identifier != SeatingPlanIdentifier.NAME) {
            assertThat(json).doesNotContain(LAST_NAMES).doesNotContain(FIRST_NAMES);
        }
        if (identifier != SeatingPlanIdentifier.REGISTRATION_NUMBER) {
            assertThat(json).doesNotContain(REGISTRATION_NUMBER_PREFIX);
        }
        if (identifier != SeatingPlanIdentifier.LOGIN) {
            assertThat(json).doesNotContain(TEST_PREFIX);
        }
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldListStudentLastWithoutLabelWhenStudentHasNoValueForIdentifier() throws Exception {
        distributeStudentsToFirstRoom();
        nameStudents();
        User withoutRegistrationNumber = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        withoutRegistrationNumber.setRegistrationNumber(null);
        userTestRepository.save(withoutRegistrationNumber);

        var seatingPlan = request.get(seatingPlanUrl(newestRoomId(FIRST_ROOM), "REGISTRATION_NUMBER"), HttpStatus.OK, ExamSupervisionSeatingPlanDTO.class);

        assertThat(seatingPlan.entries()).hasSize(NUMBER_OF_STUDENTS);
        assertThat(seatingPlan.entries().getLast().label()).isNull();
        assertThat(seatingPlan.entries().getLast().seat()).isNotBlank();
        assertThat(seatingPlan.entries().subList(0, NUMBER_OF_STUDENTS - 1)).extracting(ExamSupervisionSeatingPlanEntryDTO::label).isSorted()
                .allSatisfy(label -> assertThat(label).startsWith(REGISTRATION_NUMBER_PREFIX));
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldUseActualSeatWhenActualRoomAndSeatAreSet() throws Exception {
        distributeStudentsToFirstRoom();
        nameStudents();
        ExamUser movedAway = examUserOf(TEST_PREFIX + "student3");
        movedAway.setActualRoom(SECOND_ROOM);
        movedAway.setActualSeat("9, 9");
        examUserRepository.save(movedAway);
        ExamUser reseated = examUserOf(TEST_PREFIX + "student2");
        reseated.setActualRoom(FIRST_ROOM.toLowerCase(Locale.ROOT));
        reseated.setActualSeat("1, 1");
        examUserRepository.save(reseated);

        var firstRoom = request.get(seatingPlanUrl(newestRoomId(FIRST_ROOM), "NAME"), HttpStatus.OK, ExamSupervisionSeatingPlanDTO.class);
        var secondRoom = request.get(seatingPlanUrl(newestRoomId(SECOND_ROOM), "NAME"), HttpStatus.OK, ExamSupervisionSeatingPlanDTO.class);

        assertThat(firstRoom.entries()).hasSize(NUMBER_OF_STUDENTS - 1).extracting(ExamSupervisionSeatingPlanEntryDTO::label).doesNotContain("Abel, Jonas");
        assertThat(firstRoom.entries()).contains(new ExamSupervisionSeatingPlanEntryDTO("Ärger, Mia", "1, 1"));
        assertThat(secondRoom.entries()).containsExactly(new ExamSupervisionSeatingPlanEntryDTO("Abel, Jonas", "9, 9"));
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldMatchEffectiveRoomIgnoringCaseAndWhitespaceWhenSeatingPlanIsRequested() throws Exception {
        distributeStudentsToFirstRoom();
        nameStudents();
        ExamUser reseatedWithWhitespace = examUserOf(TEST_PREFIX + "student1");
        reseatedWithWhitespace.setActualRoom("  " + FIRST_ROOM.toLowerCase(Locale.ROOT) + "  ");
        reseatedWithWhitespace.setActualSeat(" A1 ");
        examUserRepository.save(reseatedWithWhitespace);
        ExamUser withoutActualSeat = examUserOf(TEST_PREFIX + "student2");
        withoutActualSeat.setActualRoom(SECOND_ROOM);
        withoutActualSeat.setActualSeat("   ");
        examUserRepository.save(withoutActualSeat);
        ExamUser withoutActualRoom = examUserOf(TEST_PREFIX + "student3");
        withoutActualRoom.setActualRoom("   ");
        withoutActualRoom.setActualSeat("B2");
        examUserRepository.save(withoutActualRoom);

        var firstRoom = request.get(seatingPlanUrl(newestRoomId(FIRST_ROOM), "NAME"), HttpStatus.OK, ExamSupervisionSeatingPlanDTO.class);
        var secondRoom = request.get(seatingPlanUrl(newestRoomId(SECOND_ROOM), "NAME"), HttpStatus.OK, ExamSupervisionSeatingPlanDTO.class);

        assertThat(firstRoom.entries()).hasSize(NUMBER_OF_STUDENTS).contains(new ExamSupervisionSeatingPlanEntryDTO("Zander, Lea", "A1"));
        assertThat(firstRoom.entries()).extracting(ExamSupervisionSeatingPlanEntryDTO::label).contains("Ärger, Mia", "Abel, Jonas");
        assertThat(secondRoom.entries()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldSeatStudentInSameRoomForCountAndSeatingPlanWhenValuesArePaddedWithTabs() throws Exception {
        distributeStudentsToFirstRoom();
        nameStudents();
        ExamUser withTabAsActualSeat = examUserOf(TEST_PREFIX + "student1");
        withTabAsActualSeat.setActualRoom(SECOND_ROOM);
        withTabAsActualSeat.setActualSeat("\t");
        examUserRepository.save(withTabAsActualSeat);
        ExamUser withTabPaddedActualRoom = examUserOf(TEST_PREFIX + "student2");
        withTabPaddedActualRoom.setActualRoom("\t" + SECOND_ROOM + "\t");
        withTabPaddedActualRoom.setActualSeat("C3");
        examUserRepository.save(withTabPaddedActualRoom);

        var context = request.get(contextUrl(course.getId(), exam.getId()), HttpStatus.OK, ExamSupervisionContextDTO.class);
        var firstRoom = request.get(seatingPlanUrl(newestRoomId(FIRST_ROOM), "NAME"), HttpStatus.OK, ExamSupervisionSeatingPlanDTO.class);
        var secondRoom = request.get(seatingPlanUrl(newestRoomId(SECOND_ROOM), "NAME"), HttpStatus.OK, ExamSupervisionSeatingPlanDTO.class);

        assertThat(context.rooms()).extracting(ExamSupervisionRoomDTO::roomNumber, ExamSupervisionRoomDTO::studentCount).containsExactly(tuple(FIRST_ROOM, NUMBER_OF_STUDENTS - 1),
                tuple(SECOND_ROOM, 1));
        assertThat(firstRoom.entries()).hasSize(NUMBER_OF_STUDENTS - 1).extracting(ExamSupervisionSeatingPlanEntryDTO::label).contains("Zander, Lea").doesNotContain("Ärger, Mia");
        assertThat(secondRoom.entries()).containsExactly(new ExamSupervisionSeatingPlanEntryDTO("Ärger, Mia", "C3"));
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void shouldReturnForbiddenWhenTutorRequestsSeatingPlan() throws Exception {
        distributeStudentsToFirstRoom();

        request.get(seatingPlanUrl(newestRoomId(FIRST_ROOM), "NAME"), HttpStatus.FORBIDDEN, ExamSupervisionSeatingPlanDTO.class);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldReturnNotFoundWhenRoomIsNotAssignedToExam() throws Exception {
        distributeStudentsToFirstRoom();

        request.get(seatingPlanUrl(newestRoomId("0101.01.135"), "NAME"), HttpStatus.NOT_FOUND, ExamSupervisionSeatingPlanDTO.class);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldReturnBadRequestWhenIdentifierIsMissingOrUnknown() throws Exception {
        distributeStudentsToFirstRoom();
        long roomId = newestRoomId(FIRST_ROOM);

        request.get(seatingPlanUrl(roomId, "EMAIL"), HttpStatus.BAD_REQUEST, ExamSupervisionSeatingPlanDTO.class);
        request.get(contextUrl(course.getId(), exam.getId()) + "/rooms/" + roomId + "/seating-plan", HttpStatus.BAD_REQUEST, ExamSupervisionSeatingPlanDTO.class);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldReturnConflictWhenSeatingPlanIsRequestedForExamOfAnotherCourse() throws Exception {
        distributeStudentsToFirstRoom();
        Exam otherExam = examUtilService.addExam(courseUtilService.addEmptyCourse());

        request.get(contextUrl(course.getId(), otherExam.getId()) + "/rooms/" + newestRoomId(FIRST_ROOM) + "/seating-plan?identifier=NAME", HttpStatus.CONFLICT,
                ExamSupervisionSeatingPlanDTO.class);
    }
}
