package de.tum.cit.aet.artemis.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import de.tum.cit.aet.artemis.account.api.UserApi;
import de.tum.cit.aet.artemis.account.service.user.UserDemoService;
import de.tum.cit.aet.artemis.assessment.api.AssessmentDemoApi;
import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.course.api.CourseApi;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAvailableTabsDTO;
import de.tum.cit.aet.artemis.course.service.CourseDemoService;
import de.tum.cit.aet.artemis.demo.service.DemoCourseContentSeedingService;
import de.tum.cit.aet.artemis.demo.service.DemoDataSeedingService;
import de.tum.cit.aet.artemis.demo.service.DemoExerciseSeedingService;
import de.tum.cit.aet.artemis.exam.api.ExamDemoApi;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamForOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUpdateDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.StudentExamForConductionDTO;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseVersionRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.fileupload.api.FileUploadDemoApi;
import de.tum.cit.aet.artemis.modeling.api.ModelingDemoApi;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.programming.api.ProgrammingDemoApi;
import de.tum.cit.aet.artemis.quiz.api.QuizDemoApi;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.api.TextDemoApi;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Tests the test exam the {@code demo} profile seeds into the demo course.
 * <p>
 * Like {@link DemoDataSeedingIntegrationTest}, every test seeds first and stays correct regardless of what ran before it, because seeding is idempotent and the demo course
 * persists in the shared test database. The methods must not run in parallel, which the resource lock of the base class prevents.
 */
class DemoExamSeedingIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    // The title identifies the demo exam on every startup, so it is spelled out here: renaming it would create the exam a second time on existing demo instances.
    private static final String DEMO_EXAM_TITLE = "Practice Exam: Software Engineering Fundamentals";

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private DemoDataSeedingService demoDataSeedingService;

    @Autowired
    private DemoCourseContentSeedingService demoCourseContentSeedingService;

    @Autowired
    private UserApi userApi;

    @Autowired
    private CourseApi courseApi;

    @Autowired
    private TextDemoApi textDemoApi;

    @Autowired
    private ModelingDemoApi modelingDemoApi;

    @Autowired
    private FileUploadDemoApi fileUploadDemoApi;

    @Autowired
    private QuizDemoApi quizDemoApi;

    @Autowired
    private ProgrammingDemoApi programmingDemoApi;

    @Autowired
    private AssessmentDemoApi assessmentDemoApi;

    @Autowired
    private ExamDemoApi examDemoApi;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    private GradingScaleRepository gradingScaleRepository;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private ExerciseVersionRepository exerciseVersionRepository;

    @Autowired
    private TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    @Autowired
    private PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    @Test
    void seedsAPracticeExamThatStaysOpenForAYear() throws Exception {
        seed();
        Exam exam = demoExamWithExercises();
        ZonedDateTime now = ZonedDateTime.now();

        assertThat(exam.getExamMode()).as("students start the exam themselves, as often as they like").isEqualTo(ExamMode.PRACTICE);
        assertThat(exam.isVisibleToStudents()).as("the exam is visible").isTrue();
        assertThat(exam.isStarted()).as("the exam has started").isTrue();
        assertThat(exam.getEndDate().toInstant()).as("the exam ends a year after seeding").isCloseTo(now.plusYears(1).toInstant(), within(1, ChronoUnit.DAYS));
        assertThat(exam.getWorkingTime()).as("every attempt has a working time of 60 minutes").isEqualTo(60 * 60);
        assertThat(exam.getStartText()).as("the exam explains itself on its cover").isNotBlank();
        assertThat(channelRepository.findChannelByExamId(exam.getId())).as("the exam has its channel").isNotNull();

        assertThat(exam.getExerciseGroups()).as("one mandatory exercise group per topic of the course, each with one exercise")
                .extracting(ExerciseGroup::getTitle, ExerciseGroup::getIsMandatory, group -> group.getExercises().size())
                .containsExactly(tuple("Software Architecture", true, 1), tuple("Object-Oriented Modeling", true, 1), tuple("Algorithms and Complexity", true, 1));
        List<Exercise> exercises = exercisesOf(exam);
        assertThat(exercises).extracting(Exercise::getClass).containsExactly(TextExercise.class, ModelingExercise.class, QuizExercise.class);
        assertThat(exercises).allSatisfy(exercise -> {
            assertThat(exercise.isCourseExercise()).as("%s belongs to the exam instead of the course", exercise.getTitle()).isFalse();
            assertThat(exercise.getReleaseDate()).as("%s is open while the exam is", exercise.getTitle()).isNull();
            assertThat(exercise.getDueDate()).as("%s is open while the exam is", exercise.getTitle()).isNull();
            assertThat(exercise.getMaxPoints()).as("%s is worth points", exercise.getTitle()).isPositive();
            assertThat(exerciseVersionRepository.findTopByExerciseIdOrderByCreatedDateDesc(exercise.getId())).as("%s has its version", exercise.getTitle()).isPresent();
            assertThat(teamAssignmentConfigRepository.existsByExerciseId(exercise.getId())).as("%s has its team settings", exercise.getTitle()).isTrue();
            assertThat(plagiarismDetectionConfigRepository.existsByExerciseId(exercise.getId())).as("%s has its plagiarism settings", exercise.getTitle()).isTrue();
        });

        // What the exam checklist expects of an exam that is ready to be taken.
        assertThat(exam.getNumberOfExercisesInExam()).as("every student exam contains one exercise per group").isEqualTo(exam.getExerciseGroups().size());
        assertThat((double) exam.getExamMaxPoints()).as("the points of the exam are the points of its exercises")
                .isEqualTo(exercises.stream().mapToDouble(Exercise::getMaxPoints).sum());

        // Saving the exam unchanged in the exam editor runs the validation of ExamResource, which the seeded exam has to pass like any exam created through the client.
        userUtilService.changeUser(UserDemoService.DEMO_INSTRUCTOR_LOGIN);
        request.put("/api/exam/courses/" + exam.getCourse().getId() + "/exams", ExamUpdateDTO.of(exam), HttpStatus.OK);
    }

    @Test
    void seedsTheGradingKeyAndTheTestRunOfTheExam() {
        seed();
        Exam exam = demoExamWithExercises();

        GradingScale gradingScale = gradingScaleRepository.findByExamId(exam.getId()).orElseThrow();
        assertThat(gradingScale.getGradeType()).as("the exam is graded with grades").isEqualTo(GradeType.GRADE);
        assertThat(gradingScale.getGradeSteps()).as("the exam has the thirteen grade steps of the course, from 5.0 to 1.0").hasSize(13).extracting(GradeStep::getGradeName)
                .contains("5.0", "4.0", "1.0");
        assertThat(gradingScale.getGradeSteps()).as("the grade steps cover 0 to 100 percent, and the first passing grade 4.0 starts at 50 percent")
                .extracting(GradeStep::getGradeName, GradeStep::getLowerBoundPercentage, GradeStep::getUpperBoundPercentage)
                .contains(tuple("5.0", 0.0, 40.0), tuple("4.0", 50.0, 55.0), tuple("3.7", 55.0, 60.0), tuple("1.0", 95.0, 100.0));
        assertThat(gradingScale.getGradeSteps()).as("grades from 4.0 on are passing").filteredOn(GradeStep::getIsPassingGrade).extracting(GradeStep::getGradeName)
                .doesNotContain("5.0", "4.7", "4.3").contains("4.0", "1.0");

        List<StudentExam> testRuns = studentExamRepository.findAllTestRunsByExamId(exam.getId());
        assertThat(testRuns).as("the instructor tried the exam once as a student").hasSize(1).allSatisfy(testRun -> {
            assertThat(testRun.isTestRun()).isTrue();
            assertThat(testRun.getWorkingTime()).as("the test run has the working time of the exam").isEqualTo(exam.getWorkingTime());
        });
        StudentExam testRun = studentExamRepository.findWithExercisesParticipationsSubmissionsById(testRuns.getFirst().getId(), true).orElseThrow();
        assertThat(testRun.getUser().getLogin()).as("the demo instructor is its author").isEqualTo(UserDemoService.DEMO_INSTRUCTOR_LOGIN);
        assertThat(testRun.getExercises()).as("the test run holds the exercises of the exam").extracting(DomainObject::getId)
                .containsExactlyElementsOf(exercisesOf(exam).stream().map(DomainObject::getId).toList());
        assertThat(testRun.getExercises()).as("every exercise of the test run has a test run participation of the instructor with a submission to work in")
                .allSatisfy(exercise -> assertThat(exercise.getStudentParticipations())
                        .filteredOn(participation -> participation.isTestRun()
                                && participation.getStudent().filter(student -> UserDemoService.DEMO_INSTRUCTOR_LOGIN.equals(student.getLogin())).isPresent())
                        .as("%s has the test run participation of the instructor", exercise.getTitle()).isNotEmpty()
                        .allSatisfy(participation -> assertThat(participation.getSubmissions()).as("%s has a submission to work in", exercise.getTitle()).isNotEmpty()));
    }

    @Test
    void recreatesTheDeletedTestRunWithTheWorkingTimeOfTheExam() throws Exception {
        seed();
        Exam exam = demoExam().orElseThrow();
        int originalWorkingTime = exam.getWorkingTime();
        long courseId = exam.getCourse().getId();
        userUtilService.changeUser(UserDemoService.DEMO_INSTRUCTOR_LOGIN);
        try {
            exam.setWorkingTime(originalWorkingTime / 2);
            examRepository.save(exam);
            for (StudentExam testRun : studentExamRepository.findAllTestRunsByExamId(exam.getId())) {
                request.delete("/api/exam/courses/" + courseId + "/exams/" + exam.getId() + "/test-runs/" + testRun.getId(), HttpStatus.OK);
            }
            assertThat(studentExamRepository.findAllTestRunsByExamId(exam.getId())).as("the instructor deleted the test run").isEmpty();

            seed();

            assertThat(studentExamRepository.findAllTestRunsByExamId(exam.getId()))
                    .as("the test run is created again, with one exercise per exercise group and the working time the exam has now").singleElement().satisfies(testRun -> {
                        assertThat(testRun.getWorkingTime()).isEqualTo(originalWorkingTime / 2);
                        assertThat(studentExamRepository.findWithExercisesParticipationsSubmissionsById(testRun.getId(), true).orElseThrow().getExercises()).hasSize(3);
                    });
        }
        finally {
            // The test run that was created again keeps the halved working time, and seeding leaves an existing test run as it is: it is replaced by one with the original time.
            exam.setWorkingTime(originalWorkingTime);
            examRepository.save(exam);
            for (StudentExam testRun : studentExamRepository.findAllTestRunsByExamId(exam.getId())) {
                request.delete("/api/exam/courses/" + courseId + "/exams/" + exam.getId() + "/test-runs/" + testRun.getId(), HttpStatus.OK);
            }
            seed();
        }
    }

    @Test
    void demoStudentCanStartThePracticeExam() throws Exception {
        seed();
        long courseId = demoCourse().getId();
        Exam exam = demoExamWithExercises();
        String examUrl = "/api/exam/courses/" + courseId + "/exams/" + exam.getId();
        userUtilService.changeUser(UserDemoService.DEMO_STUDENT_LOGIN);

        CourseAvailableTabsDTO tabs = request.get("/api/course/courses/" + courseId + "/available-tabs", HttpStatus.OK, CourseAvailableTabsDTO.class);
        assertThat(tabs.exams()).as("the course shows its exams to the demo student").isTrue();
        Set<ExamForOverviewDTO> exams = request.getSet("/api/exam/courses/" + courseId + "/exams-for-overview", HttpStatus.OK, ExamForOverviewDTO.class);
        assertThat(exams).as("the demo student finds the test exam among the exams of the course").extracting(ExamForOverviewDTO::id, ExamForOverviewDTO::examMode)
                .contains(tuple(exam.getId(), ExamMode.PRACTICE));

        // The requests of the exam page of the client: opening the exam generates the attempt of the student, starting it sets up their participations.
        var attempt = StudentExamTestUtil.openOwnStudentExam(request, courseId, exam.getId());
        assertThat(attempt.submitted()).as("the attempt is open").isFalse();
        StudentExamForConductionDTO startedAttempt = request.postWithResponseBody(examUrl + "/student-exams/" + attempt.id() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        assertThat(startedAttempt.started()).as("the attempt has started").isTrue();
        assertThat(startedAttempt.workingTime()).as("the attempt has the working time of the exam").isEqualTo(exam.getWorkingTime());
        assertThat(startedAttempt.exercises()).as("the attempt contains the exercise of every group, in the order of the groups").extracting(exercise -> exercise.base().id())
                .containsExactlyElementsOf(exercisesOf(exam).stream().map(DomainObject::getId).toList());
        assertThat(startedAttempt.exercises()).as("the demo student can work on every exercise right away")
                .allSatisfy(exercise -> assertThat(exercise.base().studentParticipations()).as("%s has a participation", exercise.base().title()).isNotEmpty()
                        .allSatisfy(participation -> assertThat(participation.base().submissions()).as("%s has a submission to work in", exercise.base().title()).isNotEmpty()));
    }

    @Test
    void seedingTwiceCreatesNothingNew() {
        seed();
        ExamIdentity afterFirstRun = examIdentity();

        seed();

        assertThat(examIdentity()).as("seeding again must neither create nor replace the exam, its exercise groups, its exercises, its grading scale or its test run")
                .isEqualTo(afterFirstRun);
    }

    @Test
    void recreatesTheDeletedExamOnlyWithTheExamModule() throws Exception {
        seed();
        Exam exam = demoExamWithExercises();
        userUtilService.changeUser(UserDemoService.DEMO_INSTRUCTOR_LOGIN);
        request.delete("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam.getId());

        DemoDataSeedingService withoutExamModule = new DemoDataSeedingService(userApi, courseApi, new DemoExerciseSeedingService(Optional.of(textDemoApi),
                Optional.of(modelingDemoApi), Optional.of(fileUploadDemoApi), quizDemoApi, programmingDemoApi, assessmentDemoApi, Optional.empty()),
                demoCourseContentSeedingService);
        DemoSeeding.seed(withoutExamModule);
        assertThat(demoExam()).as("a disabled exam module creates no exam").isEmpty();

        seed();

        Exam recreatedExam = demoExamWithExercises();
        assertThat(recreatedExam.getId()).as("the deleted exam is recreated").isNotEqualTo(exam.getId());
        assertThat(exercisesOf(recreatedExam)).as("with its exercises").hasSameSizeAs(exercisesOf(exam));
    }

    @Test
    void keepsTheExamStartableWhenOneOfItsExercisesCannotBeCreated() throws Exception {
        seed();
        Exam exam = demoExamWithExercises();
        userUtilService.changeUser(UserDemoService.DEMO_INSTRUCTOR_LOGIN);
        request.delete("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam.getId());
        SequencedMap<String, Function<ExerciseGroup, ? extends Exercise>> exerciseCreators = new LinkedHashMap<>();
        exerciseCreators.put("Software Architecture", textDemoApi::createDemoExamExercise);
        exerciseCreators.put("Object-Oriented Modeling", exerciseGroup -> {
            throw new IllegalStateException("simulated failure of the modeling exercise");
        });

        try {
            assertThatThrownBy(() -> examDemoApi.createDemo(demoCourse(), exerciseCreators)).as("the failure is left to the seeding of the area to log")
                    .hasMessage("simulated failure of the modeling exercise");

            Exam partialExam = demoExamWithExercises();
            assertThat(partialExam.getExerciseGroups()).extracting(ExerciseGroup::getTitle).as("the group of the failed exercise is removed, so that no mandatory group is empty")
                    .containsExactly("Software Architecture");
            assertThat(partialExam.getNumberOfExercisesInExam()).as("the exam states the exercises it has, so that students can still start it").isOne();
            assertThat(partialExam.getExamMaxPoints()).as("the points of the exam are those of its exercises")
                    .isEqualTo((int) Math.round(exercisesOf(partialExam).getFirst().getMaxPoints()));
        }
        finally {
            // The other tests share the demo course, so the complete exam is seeded again.
            Optional<Exam> partialExam = demoExam();
            if (partialExam.isPresent()) {
                request.delete("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + partialExam.get().getId(), HttpStatus.ACCEPTED);
                asyncDeletionTestUtilService.awaitExamDeletion(partialExam.get().getId());
            }
            seed();
        }
    }

    private void seed() {
        DemoSeeding.seed(demoDataSeedingService);
    }

    private Course demoCourse() {
        return courseRepository.findAllByShortName(CourseDemoService.DEMO_COURSE_SHORT_NAME).getFirst();
    }

    private Optional<Exam> demoExam() {
        return examRepository.findByCourseId(demoCourse().getId()).stream().filter(exam -> DEMO_EXAM_TITLE.equals(exam.getTitle())).findFirst();
    }

    private Exam demoExamWithExercises() {
        return examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(demoExam().orElseThrow().getId());
    }

    /**
     * The exercises of the exam in the order of their exercise groups, which hold one exercise each.
     */
    private static List<Exercise> exercisesOf(Exam exam) {
        return exam.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream()).toList();
    }

    /**
     * Captures the identities of the demo exam and of what it consists of, so that the idempotency assertion detects replaced records.
     */
    private ExamIdentity examIdentity() {
        Exam exam = demoExamWithExercises();
        return new ExamIdentity(exam.getId(), exam.getExerciseGroups().stream().map(DomainObject::getId).toList(), exercisesOf(exam).stream().map(DomainObject::getId).toList(),
                gradingScaleRepository.findByExamId(exam.getId()).map(DomainObject::getId).orElse(null),
                studentExamRepository.findAllTestRunsByExamId(exam.getId()).stream().map(DomainObject::getId).toList());
    }

    private record ExamIdentity(long examId, List<Long> exerciseGroupIds, List<Long> exerciseIds, Long gradingScaleId, List<Long> testRunIds) {
    }
}
