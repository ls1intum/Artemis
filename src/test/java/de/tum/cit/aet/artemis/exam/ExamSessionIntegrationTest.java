package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.domain.SuspiciousSessionReason;
import de.tum.cit.aet.artemis.exam.domain.SuspiciousSessionsAnalysisOptions;
import de.tum.cit.aet.artemis.exam.repository.ExamSessionRepository;
import de.tum.cit.aet.artemis.exam.service.ExamSessionService;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import inet.ipaddr.IPAddressString;

class ExamSessionIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "examsessionintegration";

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private ExamSessionRepository examSessionRepository;

    @Autowired
    private ExamSessionService examSessionService;

    @Autowired
    private ExamUtilService examUtilService;

    private StudentExam studentExam1;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        Exam exam1 = examUtilService.addActiveExamWithRegisteredUser(course1, student1);
        studentExam1 = studentExamRepository.findByExamIdAndUserId(exam1.getId(), student1.getId()).orElseThrow();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testStartExamSession_asStudent() {
        String newSessionToken = examSessionService.startExamSession(studentExam1, null, null, null, null).getSessionToken();
        String newerSessionToken = examSessionService.startExamSession(studentExam1, null, null, null, null).getSessionToken();
        String currentSessionToken = examSessionService.startExamSession(studentExam1, null, null, null, null).getSessionToken();

        assertThat(currentSessionToken).isNotEqualTo(newSessionToken).isNotEqualTo(newerSessionToken);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void storeFingerprintOnStartExamSession_asStudent() {
        final Long id = examSessionService.startExamSession(studentExam1, "5b2cc274f6eaf3a71647e1f85358ce32", null, null, null).getId();

        final var examSessionById = examSessionRepository.findById(id);
        assertThat(examSessionById).isPresent();
        assertThat(examSessionById.get().getBrowserFingerprintHash()).isEqualTo("5b2cc274f6eaf3a71647e1f85358ce32");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void storeUserAgentOnStartExamSession_asStudent() {
        final Long id = examSessionService.startExamSession(studentExam1, null,
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.1.2 Safari/605.1.15", null, null).getId();

        final var examSessionById = examSessionRepository.findById(id);
        assertThat(examSessionById).isPresent();
        assertThat(examSessionById.get().getUserAgent())
                .isEqualTo("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.1.2 Safari/605.1.15");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void storeIPv4OnStartExamSession_asStudent() {
        final var ipAddress = new IPAddressString("192.0.2.235").getAddress();
        final Long id = examSessionService.startExamSession(studentExam1, null, null, null, ipAddress).getId();

        final var examSessionById = examSessionRepository.findById(id);
        assertThat(examSessionById).isPresent();
        assertThat(examSessionById.get().getIpAddressAsIpAddress().toCanonicalString()).isEqualTo("192.0.2.235");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void storeIPv6OnStartExamSession_asStudent() {
        final var ipAddress = new IPAddressString("2001:db8:0:0:0:8a2e:370:7334").getAddress();
        final Long id = examSessionService.startExamSession(studentExam1, null, null, null, ipAddress).getId();

        final var examSessionById = examSessionRepository.findById(id);
        assertThat(examSessionById).isPresent();
        assertThat(examSessionById.get().getIpAddressAsIpAddress().toCanonicalString()).isEqualTo("2001:db8::8a2e:370:7334");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void missingSessionValuesDoNotLinkUnrelatedStudents() {
        var exam = studentExam1.getExam();
        var other = examUtilService.addStudentExamWithUser(exam, TEST_PREFIX + "tutor1");
        examSessionService.startExamSession(studentExam1, "first", null, null, new IPAddressString("192.0.2.1").getAddress());
        examSessionService.startExamSession(studentExam1, null, null, null, new IPAddressString("192.0.2.2").getAddress());
        examSessionService.startExamSession(other, "second", null, null, new IPAddressString("192.0.2.3").getAddress());

        var fingerprint = new SuspiciousSessionsAnalysisOptions(false, true, false, false, false);
        assertThat(examSessionService.retrieveAllSuspiciousExamSessionsByExamId(exam.getId(), fingerprint, Optional.empty())).isEmpty();

        examSessionService.startExamSession(other, " ", null, null, null);
        var both = new SuspiciousSessionsAnalysisOptions(true, true, false, false, false);
        assertThat(examSessionService.retrieveAllSuspiciousExamSessionsByExamId(exam.getId(), both, Optional.empty())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void missingValuesDoNotSuppressMatchesOnTheOtherField() {
        var exam = studentExam1.getExam();
        var other = examUtilService.addStudentExamWithUser(exam, TEST_PREFIX + "tutor1");
        var address = new IPAddressString("192.0.2.1").getAddress();
        examSessionService.startExamSession(studentExam1, null, null, null, address);
        examSessionService.startExamSession(other, "second", null, null, address);
        examSessionService.startExamSession(studentExam1, "shared", null, null, null);
        examSessionService.startExamSession(other, "shared", null, null, new IPAddressString("192.0.2.2").getAddress());

        var both = new SuspiciousSessionsAnalysisOptions(true, true, false, false, false);
        var groups = examSessionService.retrieveAllSuspiciousExamSessionsByExamId(exam.getId(), both, Optional.empty());
        assertThat(groups).hasSize(2).allSatisfy(group -> assertThat(group.examSessions()).hasSize(2));
        assertThat(groups).anySatisfy(group -> assertThat(group.examSessions()).allSatisfy(row -> {
            assertThat(row.ipAddress()).isEqualTo("192.0.2.1");
            assertThat(row.suspiciousReasons()).containsExactly(SuspiciousSessionReason.DIFFERENT_STUDENT_EXAMS_SAME_IP_ADDRESS);
        }));
        assertThat(groups).anySatisfy(group -> assertThat(group.examSessions()).allSatisfy(row -> {
            assertThat(row.browserFingerprintHash()).isEqualTo("shared");
            assertThat(row.suspiciousReasons()).containsExactly(SuspiciousSessionReason.DIFFERENT_STUDENT_EXAMS_SAME_BROWSER_FINGERPRINT);
        }));
    }
}
