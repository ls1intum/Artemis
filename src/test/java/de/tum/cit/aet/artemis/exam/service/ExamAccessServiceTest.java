package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import java.time.ZonedDateTime;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenAlertException;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class ExamAccessServiceTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "examaccessservicetest";

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ExamUserRepository examUserRepository;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    @Autowired
    private ExerciseTestRepository exerciseRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private StudentExamService studentExamService;

    private Course course1;

    private Course course2;

    private Exam exam1;

    private Exam exam2;

    private Exam practiceExam1;

    private Exam practiceExam2;

    private ExerciseGroup exerciseGroup1;

    private ExerciseGroup exerciseGroup2;

    private User student1;

    private StudentExam studentExam1;

    private StudentExam studentExam2;

    private StudentExam studentExamForPracticeExam1;

    private StudentExam studentExamForPracticeExam2;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 2);
        course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        User instructor1 = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        User instructor2 = userUtilService.getUserByLogin(TEST_PREFIX + "instructor2");
        userUtilService.removeUserFromAllCourses(instructor1);
        userUtilService.removeUserFromAllCourses(instructor2);
        userUtilService.enrollUserInCourse(instructor1, course1, CourseRole.INSTRUCTOR);
        userUtilService.enrollUserInCourse(instructor2, course2, CourseRole.INSTRUCTOR);

        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        exam1 = examUtilService.addExamWithExerciseGroup(course1, true);
        exam2 = examUtilService.addExamWithExerciseGroup(course2, true);
        practiceExam1 = examUtilService.addPracticeExamWithExerciseGroup(course1, true);
        var practiceExamExerciseGroup = practiceExam1.getExerciseGroups().getFirst();
        practiceExam1 = examRepository.save(practiceExam1);
        ExamUser examUser = new ExamUser();
        examUser.setExam(practiceExam1);
        examUser.setUser(student1);
        examUser = examUserRepository.save(examUser);
        practiceExam1.setExamUsers(Set.of(examUser));
        QuizExercise practiceExamQuiz = QuizExerciseFactory.generateQuizExerciseForExam(practiceExamExerciseGroup);
        practiceExamExerciseGroup.addExercise(practiceExamQuiz);
        exerciseRepository.save(practiceExamQuiz);
        practiceExam2 = examUtilService.addPracticeExamWithExerciseGroup(course2, true);
        practiceExam2 = examRepository.save(practiceExam2);
        ExamUser examUser1 = new ExamUser();
        examUser1.setExam(practiceExam2);
        examUser1.setUser(student1);
        examUser1 = examUserRepository.save(examUser1);
        practiceExam2.setExamUsers(Set.of(examUser1));
        exerciseGroup1 = exam1.getExerciseGroups().getFirst();
        QuizExercise quiz = QuizExerciseFactory.generateQuizExerciseForExam(exerciseGroup1);
        exerciseGroup1.addExercise(quiz);
        exerciseRepository.save(quiz);
        exerciseGroup2 = exam2.getExerciseGroups().getFirst();
        studentExam1 = examUtilService.addStudentExamWithUser(exam1, student1);
        studentExam2 = examUtilService.addStudentExam(exam2);
        studentExamForPracticeExam1 = examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);
        studentExamForPracticeExam2 = examUtilService.addStudentExamForPracticeExam(practiceExam2, student1);
        ExamUser examUser2 = new ExamUser();
        examUser2.setExam(exam1);
        examUser2.setUser(student1);
        examUser2 = examUserRepository.save(examUser2);
        exam1.setExamUsers(Set.of(examUser2));
        exam1 = examRepository.save(exam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckCourseAccess_asStudent() {
        // checkCourseAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAccessForInstructorElseThrow(course1.getId())).isInstanceOf(AccessForbiddenException.class);
        assertThatThrownBy(() -> examAccessService.checkCourseAccessForTeachingAssistantElseThrow(course1.getId())).isInstanceOf(AccessForbiddenException.class);
        // checkCourseAndExamAccessElseThrow
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAccessForInstructorElseThrow(course1.getId(), exam1.getId())).isInstanceOf(AccessForbiddenException.class);
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAccessForTeachingAssistantElseThrow(course1.getId(), exam1.getId()))
                .isInstanceOf(AccessForbiddenException.class);
        // checkCourseAndExamAndExerciseGroupAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), exam1.getId(), exerciseGroup1))
                .isInstanceOf(AccessForbiddenException.class);
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.STUDENT, course1.getId(), exam1.getId(), exerciseGroup1))
                .isInstanceOf(AccessForbiddenException.class);
        // checkCourseAndExamAndStudentExamAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExam1.getId()))
                .isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCheckCourseAccess_asTutor() {
        // checkCourseAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAccessForInstructorElseThrow(course1.getId())).isInstanceOf(AccessForbiddenException.class);
        assertThatThrownBy(() -> examAccessService.checkCourseAccessForEditorElseThrow(course1.getId())).isInstanceOf(AccessForbiddenException.class);
        // checkCourseAndExamAccessElseThrow
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAccessForInstructorElseThrow(course1.getId(), exam1.getId())).isInstanceOf(AccessForbiddenException.class);
        // checkCourseAndExamAndExerciseGroupAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), exam1.getId(), exerciseGroup1))
                .isInstanceOf(AccessForbiddenException.class);

        // checkCourseAndExamAndStudentExamAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExam1.getId()))
                .isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testCheckCourseAccess_asEditor() {
        // checkCourseAccess
        examAccessService.checkCourseAccessForEditorElseThrow(course1.getId());
        // checkCourseAndExamAccessElseThrow
        examAccessService.checkCourseAndExamAccessForEditorElseThrow(course1.getId(), exam1.getId());
        // checkCourseAndExamAndExerciseGroupAccess
        examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.EDITOR, course1.getId(), exam1.getId(), exerciseGroup1);
        // checkCourseAndExamAndStudentExamAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExam1.getId()))
                .isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor2", roles = "USER")
    void testCheckCourseAccess_asInstructorWithoutCourseAccess() {
        // checkCourseAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAccessForInstructorElseThrow(course1.getId())).isInstanceOf(AccessForbiddenException.class);
        assertThatThrownBy(() -> examAccessService.checkCourseAccessForTeachingAssistantElseThrow(course1.getId())).isInstanceOf(AccessForbiddenException.class);
        // checkCourseAndExamAccessElseThrow
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAccessForInstructorElseThrow(course1.getId(), exam1.getId())).isInstanceOf(AccessForbiddenException.class);
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAccessForTeachingAssistantElseThrow(course1.getId(), exam1.getId()))
                .isInstanceOf(AccessForbiddenException.class);
        // checkCourseAndExamAndExerciseGroupAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), exam1.getId(), exerciseGroup1))
                .isInstanceOf(AccessForbiddenException.class);
        // checkCourseAndExamAndStudentExamAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExam1.getId()))
                .isInstanceOf(AccessForbiddenException.class);
    }

    /**
     * This test intentionally contains no asserts as the methods work as expected if no exception is thrown.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCheckCourseAccess_asTutorWithCourseAccess() {
        // checkCourseAccess
        examAccessService.checkCourseAccessForTeachingAssistantElseThrow(course1.getId());
        // checkCourseAndExamAccessElseThrow
        examAccessService.checkCourseAndExamAccessForTeachingAssistantElseThrow(course1.getId(), exam1.getId());
    }

    /**
     * This test intentionally contains no asserts as the methods work as expected if no exception is thrown.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAccess_asInstructorWithCourseAccess() {
        // checkCourseAccess
        examAccessService.checkCourseAccessForInstructorElseThrow(course1.getId());
        // checkCourseAndExamAccessElseThrow
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(course1.getId(), exam1.getId());
        // checkCourseAndExamAndExerciseGroupAccess
        examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), exam1.getId(), exerciseGroup1);
        // checkCourseAndExamAndStudentExamAccess
        examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExam1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAndExamAccess_notFound() {
        // checkCourseAndExamAccessElseThrow
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAccessForInstructorElseThrow(course1.getId(), 99999L)).isInstanceOf(EntityNotFoundException.class);
        // checkCourseAndExamAndExerciseGroupAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), 99999L, exerciseGroup1))
                .isInstanceOf(EntityNotFoundException.class);
        // checkCourseAndExamAndStudentExamAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), 99999L, studentExam1.getId()))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAndExamAccess_conflict() {
        // checkCourseAndExamAccessElseThrow
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAccessForInstructorElseThrow(course1.getId(), exam2.getId())).isInstanceOf(ConflictException.class);
        // checkCourseAndExamAndExerciseGroupAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), exam2.getId(), exerciseGroup1))
                .isInstanceOf(ConflictException.class);
        // checkCourseAndExamAndStudentExamAccess
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam2.getId(), studentExam1.getId()))
                .isInstanceOf(ConflictException.class);
    }

    /**
     * This test intentionally contains no asserts as the methods work as expected if no exception is thrown.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAndExamAccess() {
        exerciseGroup1.setExam(exam1);
        // checkCourseAndExamAccessElseThrow
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(course1.getId(), exam1.getId());
        // checkCourseAndExamAndExerciseGroupAccess
        examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), exam1.getId(), exerciseGroup1);
        // checkCourseAndExamAndStudentExamAccess
        examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExam1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAndExamAndExerciseGroupAccess_badRequest() {
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), exam1.getId(), exerciseGroup2))
                .isInstanceOf(ConflictException.class);
    }

    /**
     * This test intentionally contains no asserts as the method works as expected if no exception is thrown.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAndExamAndExerciseGroupAccess() {
        examAccessService.checkCourseAndExamAndExerciseGroupAccessElseThrow(Role.INSTRUCTOR, course1.getId(), exam1.getId(), exerciseGroup1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAndExamAndStudentExamAccess_notFound() {
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), 99999L))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAndExamAndStudentExamAccess_conflict() {
        assertThatThrownBy(() -> examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExam2.getId()))
                .isInstanceOf(ConflictException.class);
    }

    /**
     * This test intentionally contains no asserts as the method works as expected if no exception is thrown.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckCourseAndExamAndStudentExamAccess() {
        examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(course1.getId(), exam1.getId(), studentExam1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_isStudentInCourse() {
        // addEmptyCourse() creates a course with no UCR enrollments; student1 is not enrolled → AccessForbiddenException expected
        Course course = courseUtilService.addEmptyCourse();
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course.getId(), exam1.getId())).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_examExists() {
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), 123155L)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_examBelongsToCourse() {
        studentExam2.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        studentExamRepository.save(studentExam2);
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), exam2.getId())).isInstanceOf(ConflictException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_notRegisteredUser() {
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course2.getId(), exam2.getId())).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_instructor() {
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), exam1.getId())).isInstanceOf(AccessForbiddenAlertException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_registeredUser_noStudentExamPresent_examCanBeStarted() {
        exam1.setStudentExams(Set.of());
        exam1.setStartDate(ZonedDateTime.now().plusMinutes(3));
        exam1.setEndDate(ZonedDateTime.now().plusMinutes(10));
        examRepository.save(exam1);
        studentExamRepository.delete(studentExam1);
        assertThatNoException().isThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), exam1.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGenerateIndividualStudentExam_ignoresStaleCallerExerciseGroups() {
        // Exercise generation, rather than reusing the empty student exam installed by the common fixture.
        studentExamRepository.delete(studentExam1);
        // Simulates a caller (ExamAccessService) that loaded the exam before a concurrent exercise-group move: the
        // in-memory exercise groups no longer match the database, which actually has exerciseGroup1 with a quiz.
        Exam staleExam = new Exam();
        staleExam.setId(exam1.getId());

        StudentExam generated = studentExamService.generateIndividualStudentExam(staleExam, student1);

        assertThat(generated.getExercises()).isNotEmpty();
        assertThat(generated.getExercises().getFirst().getExerciseGroup().getId()).isEqualTo(exerciseGroup1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_registeredUser_noStudentExamPresent_examCannotBeStarted() {
        exam1.setStudentExams(Set.of());
        exam1.setStartDate(ZonedDateTime.now().plusMinutes(7));
        examRepository.save(exam1);
        studentExamRepository.delete(studentExam1);
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), exam1.getId())).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_registeredUser_noStudentExamPresent_examHasEnded() {
        exam1.setStudentExams(Set.of());
        exam1.setStartDate(ZonedDateTime.now().minusMinutes(10));
        exam1.setEndDate(ZonedDateTime.now().minusMinutes(7));
        examRepository.save(exam1);
        studentExamRepository.delete(studentExam1);
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), exam1.getId())).asInstanceOf(type(BadRequestAlertException.class))
                .satisfies(error -> assertThat(error.getBody().getProperties().get("skipAlert")).isEqualTo(Boolean.TRUE));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void examCourseCheckReadsOnlyTheCourseIdAndDistinguishesMissingExams() {
        queryInterceptor.startQueryCount();
        examAccessService.checkExamBelongsToCourseElseThrow(course1.getId(), exam1.getId());
        assertThat(queryInterceptor.getStatements()).singleElement().asString().contains("course_id").doesNotContain("title", " join course ");
        assertThatThrownBy(() -> examAccessService.checkExamBelongsToCourseElseThrow(course2.getId(), exam1.getId())).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> examAccessService.checkExamBelongsToCourseElseThrow(course1.getId(), -1L)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_registeredUser_studentExamPresent() {
        queryInterceptor.startQueryCount();
        StudentExam studentExam = examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), exam1.getId());
        assertThat(studentExam).isEqualTo(studentExam1);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" exercise_group ") || sql.contains(" from user_course_role "));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckAndGetCourseAndExamAccessForConduction_examIsVisible() {
        practiceExam1.setVisibleDate(ZonedDateTime.now().plusMinutes(5));
        examRepository.save(practiceExam1);
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId())).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOrCreateStudentExamAccess() {
        userUtilService.unenrollUserFromCourse(student1, course1);
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId())).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOrCreateStudentExamElseThrow_notVisible() {
        practiceExam1.setVisibleDate(ZonedDateTime.now().plusHours(5));
        examRepository.save(practiceExam1);
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId())).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOrCreateStudentExamElseThrow_practiceExamEnded() {
        practiceExam1.setEndDate(ZonedDateTime.now().minusHours(5));
        examRepository.save(practiceExam1);
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId())).isInstanceOf(AccessForbiddenAlertException.class)
                .satisfies(exception -> {
                    AccessForbiddenAlertException accessForbiddenAlertException = (AccessForbiddenAlertException) exception;
                    assertThat(accessForbiddenAlertException.getEntityName()).isEqualTo("Exam");
                    assertThat(accessForbiddenAlertException.getErrorKey()).isEqualTo("examHasAlreadyEnded");
                });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOrCreateStudentExamElseThrow_multipleUnfinishedStudentExams() {
        User user = studentExamForPracticeExam1.getUser();
        examUtilService.addStudentExamForPracticeExam(practiceExam1, user);
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetExamInCourseElseThrow_success_studentOrCreateStudentExamPresent() {
        StudentExam studentExam = examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId());
        assertThat(studentExam.equals(studentExamForPracticeExam1)).isEqualTo(true);

        StudentExam studentExam2 = examAccessService.getOrCreateStudentExamElseThrow(course2.getId(), practiceExam2.getId());
        assertThat(studentExam2.equals(studentExamForPracticeExam2)).isEqualTo(true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOrCreateStudentExamElseThrow_supervisedSessionActiveReturnsExistingAttempt() {
        configureSupervisedSession(ZonedDateTime.now().minusMinutes(10), 3600);
        studentExamForPracticeExam1 = examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);

        StudentExam studentExam = examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId());

        assertThat(studentExam.getId()).isEqualTo(studentExamForPracticeExam1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOrCreateStudentExamElseThrow_supervisedSessionActiveGeneratesNewAttemptIfRegistered() {
        configureSupervisedSession(ZonedDateTime.now().minusMinutes(10), 3600);

        StudentExam studentExam = examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId());

        assertThat(studentExam).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER") // student2 is typically not registered
    void testGetOrCreateStudentExamElseThrow_supervisedSessionActiveThrowsIfNotRegistered() {
        configureSupervisedSession(ZonedDateTime.now().minusMinutes(10), 3600);
        studentExamForPracticeExam1 = examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);

        // student2 is not registered for practiceExam1
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId())).isInstanceOf(AccessForbiddenException.class)
                .hasMessageContaining("User is not registered for the exam.");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOrCreateStudentExamElseThrow_supervisedSessionAndPracticeCreatesNewAttemptAfterPracticeStart() {
        configureSupervisedSession(ZonedDateTime.now().minusHours(2), 1800);
        studentExamForPracticeExam1 = examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);
        markStudentExamSubmitted(studentExamForPracticeExam1);

        StudentExam studentExam = examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), practiceExam1.getId());

        assertThat(studentExam.getId()).isNotEqualTo(studentExamForPracticeExam1.getId());
    }

    private void configureSupervisedSession(ZonedDateTime startDate, int workingTime) {
        studentExamRepository.delete(studentExamForPracticeExam1);
        practiceExam1.setVisibleDate(startDate.minusMinutes(10));
        practiceExam1.setStartDate(startDate);
        practiceExam1.setWorkingTime(workingTime);
        practiceExam1.setGracePeriod(180);
        practiceExam1.setExamMode(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION);
        practiceExam1.setEndDate(ZonedDateTime.now().plusHours(2));
        examRepository.save(practiceExam1);
    }

    private void markStudentExamSubmitted(StudentExam studentExam) {
        studentExam.setStartedAndStartDate(ZonedDateTime.now().minusMinutes(20));
        studentExam.setSubmitted(true);
        studentExam.setSubmissionDate(ZonedDateTime.now().minusMinutes(10));
        studentExamRepository.save(studentExam);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetOrCreateStudentExamElseThrow_tutor_skipAlert() {
        assertThatThrownBy(() -> examAccessService.getOrCreateStudentExamElseThrow(course1.getId(), exam1.getId())).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAllowedToGetExamResult_nonExamExercise() {
        var exercise = new FileUploadExercise();
        // A course exercise, which is what makes it not an exam exercise. It needs an owner either way: an exercise
        // belongs to a course or to an exercise group, and CHECK_EXERCISE_COURSE_OR_EXERCISE_GROUP refuses neither.
        exercise.setCourse(course1);
        exerciseRepository.save(exercise);

        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(student1);
        studentParticipationRepository.save(participation);

        assertThatThrownBy(() -> examAccessService.checkIfAllowedToGetExamResult(exercise, participation, student1)).isInstanceOf(ConflictException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAllowedToGetExamResult_periodNotOver() {
        exam1.setEndDate(ZonedDateTime.now().plusMinutes(10));
        examRepository.save(exam1);

        exerciseGroup1.setExam(exam1);
        var exercise = exerciseGroup1.getExercises().stream().findFirst().orElseThrow();
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(student1);
        studentParticipationRepository.save(participation);

        assertThatNoException().isThrownBy(() -> examAccessService.checkIfAllowedToGetExamResult(exercise, participation, student1));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAllowedToGetExamResult_periodOver_resultsPublished() {
        exam1.setStartDate(ZonedDateTime.now().minusMinutes(11));
        exam1.setEndDate(ZonedDateTime.now().minusMinutes(10));
        exam1.setPublishResultsDate(ZonedDateTime.now().minusMinutes(5));
        examRepository.save(exam1);

        studentExam1.setWorkingTime(1);
        studentExamRepository.save(studentExam1);

        exerciseGroup1.setExam(exam1);
        var exercise = exerciseGroup1.getExercises().stream().findFirst().orElseThrow();
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(student1);
        studentParticipationRepository.save(participation);

        assertThatNoException().isThrownBy(() -> examAccessService.checkIfAllowedToGetExamResult(exercise, participation, student1));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAllowedToGetExamResult_periodOver_forbidden() {
        exam1.setStartDate(ZonedDateTime.now().minusMinutes(11));
        exam1.setEndDate(ZonedDateTime.now().minusMinutes(10));
        exam1.setPublishResultsDate(null);
        examRepository.save(exam1);

        studentExam1.setWorkingTime(1);
        studentExamRepository.save(studentExam1);

        exerciseGroup1.setExam(exam1);
        var exercise = exerciseGroup1.getExercises().stream().findFirst().orElseThrow();
        exerciseGroup1.setExam(exam1);
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(student1);
        studentParticipationRepository.save(participation);

        assertThatThrownBy(() -> examAccessService.checkIfAllowedToGetExamResult(exercise, participation, student1)).isInstanceOf(AccessForbiddenException.class);
    }
}
