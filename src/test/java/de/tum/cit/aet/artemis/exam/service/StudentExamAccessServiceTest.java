package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class StudentExamAccessServiceTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "seastest"; // only lower case is supported

    @Autowired
    private StudentExamAccessService studentExamAccessService;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    private User student1;

    private Course course1;

    private Course course2;

    private Exam exam1;

    private Exam exam2;

    private StudentExam studentExam1;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 0);
        course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        course2 = courseUtilService.addEmptyCourse();
        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        exam1 = examUtilService.addActiveExamWithRegisteredUser(course1, student1);
        studentExam1 = studentExamRepository.findByExamIdAndUserId(exam1.getId(), student1.getId()).orElseThrow();
        exam2 = examUtilService.addExam(course2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testIsAtLeastStudentInCourse() {
        assertThatExceptionOfType(AccessForbiddenException.class)
                .isThrownBy(() -> studentExamAccessService.checkCourseAndExamAccessElseThrow(course2.getId(), exam2.getId(), student1, false, true));

        assertThatExceptionOfType(AccessForbiddenException.class)
                .isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course2.getId(), exam2.getId(), studentExam1.getId()));

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course2.getId(), exam2.getId(),
                studentExamRepository.findAccessById(studentExam1.getId()).orElseThrow(), student1));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamExists() {
        assertThatExceptionOfType(EntityNotFoundException.class)
                .isThrownBy(() -> studentExamAccessService.checkCourseAndExamAccessElseThrow(course1.getId(), -1L, student1, false, true));

        assertThatExceptionOfType(EntityNotFoundException.class)
                .isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), -1L, studentExam1.getId()));

        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), -1L,
                studentExamRepository.findAccessById(studentExam1.getId()).orElseThrow(), student1));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamBelongsToCourse() {
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> studentExamAccessService.checkCourseAndExamAccessElseThrow(course1.getId(), exam2.getId(), student1, false, true));

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), exam2.getId(), studentExam1.getId()));

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), exam2.getId(),
                studentExamRepository.findAccessById(studentExam1.getId()).orElseThrow(), student1));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamIsLive() {
        // Exam is not visible.
        Exam examNotStarted = examUtilService.addExamWithUser(course1, student1, false, ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                ZonedDateTime.now().plusHours(3));
        assertThatExceptionOfType(AccessForbiddenException.class)
                .isThrownBy(() -> studentExamAccessService.checkCourseAndExamAccessElseThrow(course1.getId(), examNotStarted.getId(), student1, false, true));

        assertThatExceptionOfType(AccessForbiddenException.class)
                .isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), examNotStarted.getId(), studentExam1.getId()));

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), examNotStarted.getId(),
                studentExamRepository.findAccessById(studentExam1.getId()).orElseThrow(), student1));

        // Exam has ended. After exam has ended, it should still be retrievable by the students to see their participation
        Exam examEnded = examUtilService.addExamWithUser(course1, student1, false, ZonedDateTime.now().minusHours(4), ZonedDateTime.now().minusHours(3),
                ZonedDateTime.now().minusHours(1));
        StudentExam studentExamEnded = examUtilService.addStudentExam(examEnded);
        studentExamEnded.setUser(student1);
        studentExamRepository.save(studentExamEnded);
        // does not throw
        studentExamAccessService.checkCourseAndExamAccessElseThrow(course1.getId(), examEnded.getId(), student1, false, true);
        // does not throw
        studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), examEnded.getId(), studentExamEnded.getId());
        // does not throw
        studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), examEnded.getId(), studentExamRepository.findAccessById(studentExamEnded.getId()).orElseThrow(),
                student1);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUserIsRegisteredForExam() {
        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        Exam examNotRegistered = examUtilService.addExamWithUser(course1, student2, false, ZonedDateTime.now().minusHours(4), ZonedDateTime.now().minusHours(1),
                ZonedDateTime.now().plusHours(1));
        assertThatExceptionOfType(AccessForbiddenException.class)
                .isThrownBy(() -> studentExamAccessService.checkCourseAndExamAccessElseThrow(course1.getId(), examNotRegistered.getId(), student1, false, true));

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), examNotRegistered.getId(), studentExam1.getId()));

        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), examNotRegistered.getId(),
                studentExamRepository.findAccessById(studentExam1.getId()).orElseThrow(), student1));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUserStudentExamExists() {
        assertThatExceptionOfType(EntityNotFoundException.class)
                .isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), exam1.getId(), Long.MAX_VALUE));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamIdEqualsExamOfStudentExam() {
        StudentExam studentExamNotRelatedToExam1 = examUtilService.addStudentExam(exam2);
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), exam1.getId(),
                studentExamRepository.findAccessById(studentExamNotRelatedToExam1.getId()).orElseThrow(), student1));

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExamNotRelatedToExam1.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCurrentUserIsUserOfStudentExam() {
        StudentExam studentExamWithOtherUser = examUtilService.addStudentExam(exam1);
        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        studentExamWithOtherUser.setUser(student2);
        studentExamRepository.save(studentExamWithOtherUser);

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), exam1.getId(),
                studentExamRepository.findAccessById(studentExamWithOtherUser.getId()).orElseThrow(), student1));

        assertThatExceptionOfType(AccessForbiddenException.class)
                .isThrownBy(() -> studentExamAccessService.checkStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExamWithOtherUser.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCurrentUserHasCourseAccess() {
        assertThatNoException().isThrownBy(() -> studentExamAccessService.checkCourseAccessForStudentElseThrow(course1.getId(), student1));

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> studentExamAccessService.checkCourseAccessForStudentElseThrow(course2.getId(), student1));
    }

}
