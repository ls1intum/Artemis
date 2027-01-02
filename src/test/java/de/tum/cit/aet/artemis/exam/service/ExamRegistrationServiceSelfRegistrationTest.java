package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import org.springframework.dao.DataIntegrityViolationException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.user.UserService;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamUserTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exercise.service.ParticipationDeletionService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;

/**
 * The insert of a registration that another request made first is a race that an integration test cannot trigger reliably,
 * so these tests make the insert fail.
 */
@ExtendWith(MockitoExtension.class)
class ExamRegistrationServiceSelfRegistrationTest {

    @Mock
    private ExamUserTestRepository examUserRepository;

    @Mock
    private ExamTestRepository examRepository;

    @Mock
    private AuthorizationCheckService authorizationCheckService;

    @Mock
    private UserService userService;

    @Mock
    private ParticipationDeletionService participationDeletionService;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private AuditEventRepository auditEventRepository;

    @Mock
    private CourseTestRepository courseRepository;

    @Mock
    private StudentExamTestRepository studentExamRepository;

    @Mock
    private StudentParticipationTestRepository studentParticipationRepository;

    @Mock
    private UserCourseRoleTestRepository userCourseRoleRepository;

    @Mock
    private ExamUserService examUserService;

    @Mock
    private StudentExamService studentExamService;

    private ExamRegistrationService service;

    private Course course;

    private Exam practiceExam;

    private User student;

    @BeforeEach
    void setUp() {
        service = new ExamRegistrationService(examUserRepository, examRepository, userService, participationDeletionService, userRepository, auditEventRepository, courseRepository,
                studentExamRepository, studentParticipationRepository, authorizationCheckService, userCourseRoleRepository, examUserService, studentExamService);

        course = new Course();
        course.setId(1L);
        practiceExam = ExamFactory.generatePracticeExam(course);
        practiceExam.setId(2L);
        student = new User();
        student.setId(3L);
        student.setLogin("student");

        when(examRepository.findByIdElseThrow(practiceExam.getId())).thenReturn(practiceExam);
    }

    @Test
    void registrationOfAConcurrentRequestIsAccepted() {
        // The first lookup finds nothing, the second one, after the failed insert, finds the registration of the other request
        when(examUserRepository.save(any(ExamUser.class))).thenThrow(new DataIntegrityViolationException("duplicate registration"));
        when(examRepository.isUserRegisteredForExam(practiceExam.getId(), student.getId())).thenReturn(false, true);

        service.checkRegistrationOrRegisterStudentToPracticeExam(course, practiceExam.getId(), student);

        verify(authorizationCheckService).checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, student);
        verify(auditEventRepository, never()).add(any());
        verify(examRepository, never()).save(any(Exam.class));
    }

    @Test
    void failedInsertWithoutRegistrationIsAnError() {
        when(examUserRepository.save(any(ExamUser.class))).thenThrow(new DataIntegrityViolationException("duplicate registration"));
        when(examRepository.isUserRegisteredForExam(practiceExam.getId(), student.getId())).thenReturn(false);

        assertThatThrownBy(() -> service.checkRegistrationOrRegisterStudentToPracticeExam(course, practiceExam.getId(), student))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(practiceExam.getExamUsers()).isEmpty();
        verify(auditEventRepository, never()).add(any());
        verify(examRepository, never()).save(any(Exam.class));
    }

    @Test
    void openPracticeExamTwiceRegistersAndAuditsOnce() {
        when(examRepository.isUserRegisteredForExam(practiceExam.getId(), student.getId())).thenReturn(false, true);

        service.checkRegistrationOrRegisterStudentToPracticeExam(course, practiceExam.getId(), student);
        service.checkRegistrationOrRegisterStudentToPracticeExam(course, practiceExam.getId(), student);

        verify(examUserRepository).save(any(ExamUser.class));
        verify(auditEventRepository).add(any());
        verify(examRepository, never()).save(any(Exam.class));
    }
}
