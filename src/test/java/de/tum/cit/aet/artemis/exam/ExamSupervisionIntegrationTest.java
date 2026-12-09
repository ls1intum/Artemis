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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionContextDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionRoomDTO;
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

    private static final String INSTRUCTOR_LOGIN = TEST_PREFIX + "instructor1";

    private static final int NUMBER_OF_STUDENTS = 10;

    private static final String FIRST_ROOM = "0101.Z1.090";

    private static final String SECOND_ROOM = "5602.EG.001";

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
}
