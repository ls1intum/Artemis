package de.tum.cit.aet.artemis.exam.service;

import java.time.ZonedDateTime;
import java.util.Objects;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.StudentExamAccessDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;

/**
 * Service implementation to check student exam access.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class StudentExamAccessService {

    private final UserRepository userRepository;

    private final AuthorizationCheckService authorizationCheckService;

    private final CourseRepository courseRepository;

    private final ExamRepository examRepository;

    private final StudentExamRepository studentExamRepository;

    public StudentExamAccessService(CourseRepository courseRepository, UserRepository userRepository, AuthorizationCheckService authorizationCheckService,
            ExamRepository examRepository, StudentExamRepository studentExamRepository) {
        this.courseRepository = courseRepository;
        this.userRepository = userRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.examRepository = examRepository;
        this.studentExamRepository = studentExamRepository;
    }

    /**
     * Checks the persisted attempt's exam and owning course against the requested path before any state is changed.
     *
     * @param studentExam the persisted attempt
     * @param examId      the requested exam
     * @param courseId    the requested course
     */
    public void validateExamRequestParametersElseThrow(StudentExam studentExam, Long examId, Long courseId) {
        var exam = studentExam.getExam();
        if (!Objects.equals(exam.getId(), examId)) {
            throw new ConflictException("The student exam does not belong to the exam", "StudentExam", "studentExamExamConflict");
        }
        if (!Objects.equals(exam.getCourse().getId(), courseId)) {
            throw new ConflictException("The exam does not belong to the course", "Exam", "examCourseConflict");
        }
    }

    /**
     * Checks that a student may read the summary of their own student exam, which is the summary on the screen and its PDF export.
     * <p>
     * The student has to be the owner, the exam has to be submitted (otherwise the conduction is used) and, unless it is a test run, the summary has to be published.
     *
     * @param courseId    the id of the course in the request
     * @param examId      the id of the exam in the request
     * @param studentExam the student exam, fetched from the database with its exam and course
     * @param user        the current user
     */
    public void checkOwnerSummaryAccessElseThrow(Long courseId, Long examId, StudentExam studentExam, User user) {
        if (!user.equals(studentExam.getUser())) {
            throw new AccessForbiddenException("Current user is not the user of the requested student exam");
        }
        checkCourseAndExamAccessElseThrow(courseId, examId, user, studentExam.isTestRun(), false);
        validateExamRequestParametersElseThrow(studentExam, examId, courseId);

        if (!Boolean.TRUE.equals(studentExam.isSubmitted())) {
            throw new AccessForbiddenException("You are not allowed to access the summary of a student exam which was NOT submitted!");
        }

        // If the instructor configured a summary publication date, students may only access the summary (incl. exam questions and the PDF export)
        // from that date onwards. Genuine test runs retain immediate access.
        if (!studentExam.isTestRun() && !studentExam.getExam().isExamSummaryPublished()) {
            throw new AccessForbiddenException("The summary of this student exam is not available yet");
        }
    }

    /**
     * Checks if the current user is allowed to see the requested student exam.
     *
     * @param courseId      the if of the course
     * @param examId        the id of the exam
     * @param studentExamId the id of the student exam
     */
    public void checkStudentExamAccessElseThrow(Long courseId, Long examId, Long studentExamId) {
        StudentExamAccessDTO studentExam = studentExamRepository.findAccessById(studentExamId)
                .orElseThrow(() -> new EntityNotFoundException("StudentExam", String.valueOf(studentExamId)));
        checkStudentExamAccessElseThrow(courseId, examId, studentExam, userRepository.getUserWithAuthorities());
    }

    /**
     * Checks if the current user is allowed to see the requested student exam.
     *
     * @param courseId    the if of the course
     * @param examId      the id of the exam
     * @param studentExam the values of the student exam. NOTE: They must be fetched from the database and
     *                        MUST NOT be taken from a client request as this could be a security issue
     * @param currentUser the current user
     */
    public void checkStudentExamAccessElseThrow(Long courseId, Long examId, StudentExamAccessDTO studentExam, User currentUser) {
        checkCourseAndExamAccessElseThrow(courseId, examId, currentUser, studentExam.isTestRun(), false);

        // Check that the examId equals the id of the exam of the student exam
        if (!Objects.equals(studentExam.exam().examId(), examId)) {
            throw new ConflictException("The student exam does not belong to the exam", "StudentExam", "studentExamExamConflict");
        }

        // Check that the student of the required student exam (from the database) is the current user
        if (!currentUser.getId().equals(studentExam.userId())) {
            throw new AccessForbiddenException("Current user is not the user of the requested student exam");
        }
    }

    /**
     * Checks if the current user is allowed to access the requested exam.
     *
     * @param courseId        the if of the course
     * @param examId          the id of the exam
     * @param currentUser     the user
     * @param isTestRun       flag to determine if this is a testRun
     * @param checkRegistered if the method should check that the user is registered for the exam; can be set to false for example if it has been verified that a student exam
     *                            exists
     */
    public void checkCourseAndExamAccessElseThrow(Long courseId, Long examId, User currentUser, boolean isTestRun, boolean checkRegistered) {
        // Check that the exam exists. NOTE: the exam is deliberately loaded by the requested examId rather than taken
        // from a student exam the caller may already hold: the checks below validate the *requested* exam against the
        // requested course, and substituting a different exam changes which mismatch a bad request is reported as.
        Exam exam = examRepository.findByIdElseThrow(examId);

        // Check that the exam belongs to the course
        if (!exam.getCourse().getId().equals(courseId)) {
            throw new ConflictException("The exam does not belong to the course", "Exam", "examCourseConflict");
        }

        // Exam#course is a @ManyToOne and therefore already loaded; the check above has just proven it is the requested
        // course, so re-reading it by id would only repeat a row we are holding.
        Course course = exam.getCourse();
        if (isTestRun) {
            // Check that the current user is at least instructor in the course.
            if (!authorizationCheckService.isAtLeastInstructorInCourse(course, currentUser)) {
                throw new AccessForbiddenException("Only instructors can access test runs!");
            }
        }
        else {
            // Check that the current user is at least student in the course.
            if (!authorizationCheckService.isAtLeastStudentInCourse(course, currentUser)) {
                throw new AccessForbiddenException("Only students of the course can access an exam!");
            }

            // Check that the exam is already visible. After the exam, we directly show the summary!
            if (exam.getVisibleDate() != null && (exam.getVisibleDate().isAfter(ZonedDateTime.now()))) {
                throw new AccessForbiddenException("You can only access exams when they are visible!");
            }

            // Check that the current user is registered for the exam
            if (checkRegistered && !examRepository.isUserRegisteredForExam(examId, currentUser.getId())) {
                throw new AccessForbiddenException("You can only access an exam if you are registered for it!");
            }
        }
    }

    /**
     * Checks if the user is allowed to access the course
     *
     * @param courseId    the corresponding courseId
     * @param currentUser the user for which the access should be checked
     * @return the authorized course
     */
    public Course checkCourseAccessForStudentElseThrow(Long courseId, User currentUser) {
        var course = courseRepository.findByIdElseThrow(courseId);
        checkCourseAccessForStudentElseThrow(course, currentUser);
        return course;
    }

    /**
     * Checks if the user is allowed to access the already loaded course
     *
     * @param course      the course
     * @param currentUser the user for which the access should be checked
     */
    public void checkCourseAccessForStudentElseThrow(Course course, User currentUser) {
        if (!authorizationCheckService.isAtLeastStudentInCourse(course, currentUser)) {
            throw new AccessForbiddenException("You are not allowed to access exams in this course!");
        }
    }
}
