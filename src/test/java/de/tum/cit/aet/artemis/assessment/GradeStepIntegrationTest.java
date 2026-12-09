package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.dto.GradeDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradeStepDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradeStepsDTO;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class GradeStepIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "gradestep";

    /** Student not enrolled in the test course; exercises the wrong-course branch. */
    private static final String OTHER_PREFIX = "gradestepother";

    @Autowired
    private GradingScaleRepository gradingScaleRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private PlagiarismCaseRepository plagiarismCaseRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    private Course course;

    private Exam exam;

    private GradingScale courseGradingScale;

    private GradingScale examGradingScale;

    private Set<GradeStep> gradeSteps;

    /**
     * Initialize attributes
     */
    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 1);
        userUtilService.addUsers(OTHER_PREFIX, 1, 0, 0, 0); // outsider student — never enrolled in course
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam = examUtilService.addExamWithExerciseGroup(course, true);
        courseGradingScale = new GradingScale();
        examGradingScale = new GradingScale();
        gradeSteps = new HashSet<>();
        courseGradingScale.setCourse(course);
        examGradingScale.setExam(exam);
        courseGradingScale.setGradeSteps(gradeSteps);
        examGradingScale.setGradeSteps(gradeSteps);
    }

    /**
     * Test get request for all grade steps when no grading scale exists
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllGradeStepsForCourseNoGradingScaleExists() throws Exception {
        var result = request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/grade-steps", HttpStatus.OK, GradeStepsDTO.class);
        assertThat(result).isNull();
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "student1", roles = "USER")
    void testGetAllGradeStepsForCourseStudentNotInCourse() throws Exception {
        createGradeScale();
        request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/grade-steps", HttpStatus.FORBIDDEN, GradeStepsDTO.class);
    }

    /**
     * Test get request for all grade steps
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllGradeStepsForCourse() throws Exception {
        createGradeScale();

        GradeStepsDTO gradeStepsDTO = request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/grade-steps", HttpStatus.OK, GradeStepsDTO.class);

        assertThat(gradeStepsDTO.gradeType()).isEqualTo(GradeType.GRADE);
        assertThat(gradeStepsDTO.title()).isEqualTo(course.getTitle());

        assertThat(gradeStepsDTO.gradeSteps()).usingRecursiveComparison().ignoringFields("gradingScale", "id").ignoringCollectionOrder().isEqualTo(gradeSteps);
    }

    @ParameterizedTest
    @CsvSource({ "grade-steps", "match-grade-step?gradePercentage=50" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorMustUseManagementScaleBeforePublication(String endpoint) throws Exception {
        GradeStep step = new GradeStep();
        step.setGradeName("Pass");
        step.setLowerBoundPercentage(0);
        step.setUpperBoundPercentage(100);
        step.setUpperBoundInclusive(true);
        step.setGradingScale(examGradingScale);
        examGradingScale.setGradeType(GradeType.GRADE);
        examGradingScale.setGradeSteps(Set.of(step));
        gradingScaleRepository.save(examGradingScale);
        String path = "/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale";
        request.get(path + "/" + endpoint, HttpStatus.FORBIDDEN, Void.class);
        request.get(path, HttpStatus.OK, de.tum.cit.aet.artemis.assessment.dto.GradingScaleDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void absentExamScaleKeepsAllAndMatchNullContractsBeforePublication() throws Exception {
        String path = "/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale";
        request.get(path + "/grade-steps", HttpStatus.NOT_FOUND, GradeStepsDTO.class);
        assertThat(request.get(path + "/match-grade-step?gradePercentage=50", HttpStatus.OK, GradeDTO.class)).isNull();
        assertThat(request.get(path, HttpStatus.OK, de.tum.cit.aet.artemis.assessment.dto.GradingScaleDTO.class)).isNull();
    }

    private void createGradeScale() {
        GradeStep gradeStep1 = new GradeStep();
        GradeStep gradeStep2 = new GradeStep();
        gradeStep1.setGradeName("Name1");
        gradeStep2.setGradeName("Name2");
        gradeStep1.setLowerBoundPercentage(0);
        gradeStep1.setUpperBoundPercentage(60);
        gradeStep2.setLowerBoundPercentage(60);
        gradeStep2.setUpperBoundPercentage(100);
        gradeStep2.setUpperBoundInclusive(true);
        gradeStep1.setGradingScale(courseGradingScale);
        gradeStep2.setGradingScale(courseGradingScale);
        courseGradingScale.setGradeType(GradeType.GRADE);
        gradeSteps = Set.of(gradeStep1, gradeStep2);
        courseGradingScale.setGradeSteps(gradeSteps);
        gradingScaleRepository.save(courseGradingScale);
    }

    /**
     * Test get request for all grade steps when no grading scale exists
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllGradeStepsForExamNoGradingScaleExists() throws Exception {
        request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/grade-steps", HttpStatus.NOT_FOUND, GradeStepsDTO.class);
    }

    /**
     * Test get request for all grade steps as a student
     * when the exam results have not been published yet
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllGradeStepsForExamForbidden() throws Exception {
        gradingScaleRepository.save(examGradingScale);

        request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/grade-steps", HttpStatus.FORBIDDEN, GradeStepsDTO.class);
    }

    @ParameterizedTest
    @CsvSource({ "grade-steps, false", "grade-steps, true", "match-grade-step?gradePercentage=50, false", "match-grade-step?gradePercentage=50, true" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExamGradeStepsWithUnrelatedCourse(String endpoint, boolean resultsPublished) throws Exception {
        exam.setCourse(courseUtilService.createCourse());
        exam.setPublishResultsDate(resultsPublished ? ZonedDateTime.now().minusMinutes(1) : null);
        examRepository.save(exam);
        GradeStep gradeStep = new GradeStep();
        gradeStep.setGradeName("Other course grade");
        gradeStep.setLowerBoundPercentage(0);
        gradeStep.setUpperBoundPercentage(100);
        gradeStep.setUpperBoundInclusive(true);
        gradeStep.setGradingScale(examGradingScale);
        examGradingScale.setGradeType(GradeType.GRADE);
        examGradingScale.setGradeSteps(Set.of(gradeStep));
        gradingScaleRepository.save(examGradingScale);

        request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/" + endpoint, HttpStatus.FORBIDDEN, Void.class);
    }

    /**
     * Test get request for all grade steps
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllGradeStepsForExam(boolean practiceExam) throws Exception {
        exam.setExamMode(practiceExam ? ExamMode.PRACTICE : ExamMode.REAL);
        // Practice results and their theoretical grading key are available without a publication date.
        exam.setPublishResultsDate(practiceExam ? null : ZonedDateTime.now().minusMinutes(1));
        examRepository.save(exam);
        GradeStep gradeStep1 = new GradeStep();
        GradeStep gradeStep2 = new GradeStep();
        gradeStep1.setGradeName("Name1");
        gradeStep2.setGradeName("Name2");
        gradeStep1.setLowerBoundPercentage(0);
        gradeStep1.setUpperBoundPercentage(60);
        gradeStep2.setUpperBoundInclusive(true);
        gradeStep2.setLowerBoundPercentage(60);
        gradeStep2.setUpperBoundPercentage(100);
        gradeStep1.setGradingScale(examGradingScale);
        gradeStep2.setGradingScale(examGradingScale);
        gradeSteps = Set.of(gradeStep1, gradeStep2);
        examGradingScale.setGradeSteps(gradeSteps);
        examGradingScale.setGradeType(GradeType.BONUS);
        gradingScaleRepository.save(examGradingScale);

        GradeStepsDTO gradeStepsDTO = request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/grade-steps", HttpStatus.OK,
                GradeStepsDTO.class);

        assertThat(gradeStepsDTO.gradeType()).isEqualTo(GradeType.BONUS);
        assertThat(gradeStepsDTO.title()).isEqualTo(exam.getTitle());

        assertThat(gradeStepsDTO.gradeSteps()).usingRecursiveComparison().ignoringFields("gradingScale", "id").ignoringCollectionOrder().isEqualTo(gradeSteps);
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "student1", roles = "USER")
    void testGetAllGradeStepsForPracticeExamStudentNotInCourse() throws Exception {
        exam.setExamMode(ExamMode.PRACTICE);
        examRepository.save(exam);
        gradingScaleRepository.save(examGradingScale);

        request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/grade-steps", HttpStatus.FORBIDDEN, GradeStepsDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllGradeStepsForPracticeExamRejectsUnrelatedCourse() throws Exception {
        exam.setExamMode(ExamMode.PRACTICE);
        exam.setCourse(courseUtilService.createCourse());
        examRepository.save(exam);
        gradingScaleRepository.save(examGradingScale);

        request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/grade-steps", HttpStatus.FORBIDDEN, GradeStepsDTO.class);
    }

    /**
     * Test get request for a single grade step when no grading scale exists
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetGradeStepByIdForCourseNoGradingScaleExists() throws Exception {
        request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/grade-steps/1", HttpStatus.NOT_FOUND, GradeStepDTO.class);
    }

    /**
     * Test get request for a single grade step
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetGradeStepByIdForCourse() throws Exception {
        GradeStep gradeStep = new GradeStep();
        gradeStep.setGradeName("Name");
        gradeStep.setLowerBoundPercentage(0);
        gradeStep.setUpperBoundPercentage(60);
        gradeStep.setGradingScale(courseGradingScale);
        gradeSteps = Set.of(gradeStep);
        courseGradingScale.setGradeSteps(gradeSteps);
        courseGradingScale = gradingScaleRepository.save(courseGradingScale);
        Long gradeStepId = courseGradingScale.getGradeSteps().stream().iterator().next().getId();

        GradeStepDTO foundGradeStep = request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/grade-steps/" + gradeStepId, HttpStatus.OK, GradeStepDTO.class);

        assertThat(foundGradeStep).usingRecursiveComparison().ignoringFields("gradingScale", "id").isEqualTo(gradeStep);
    }

    /**
     * Test get request for a single grade step when no grading scale exists
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetGradeStepByIdForExamNoGradingScaleExists() throws Exception {
        request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/grade-steps/1", HttpStatus.NOT_FOUND, GradeStepDTO.class);
    }

    /**
     * Test get request for a single grade step
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetGradeStepByIdForExam() throws Exception {
        GradeStep gradeStep = new GradeStep();
        gradeStep.setGradeName("Name");
        gradeStep.setLowerBoundPercentage(0);
        gradeStep.setUpperBoundPercentage(60);
        gradeStep.setGradingScale(examGradingScale);
        gradeSteps = Set.of(gradeStep);
        examGradingScale.setGradeSteps(gradeSteps);
        examGradingScale = gradingScaleRepository.save(examGradingScale);
        Long gradeStepId = examGradingScale.getGradeSteps().stream().iterator().next().getId();

        GradeStepDTO foundGradeStep = request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/grade-steps/" + gradeStepId,
                HttpStatus.OK, GradeStepDTO.class);

        assertThat(foundGradeStep).usingRecursiveComparison().ignoringFields("gradingScale", "id").isEqualTo(gradeStep);
    }

    /**
     * Test get request for a single grade step by grade percentage when no grading scale exists
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetGradeStepByPercentageForCourseNoGradingScaleExists() throws Exception {
        request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/match-grade-step?gradePercentage=70", HttpStatus.OK, Void.class);
    }

    /**
     * Test get request for a single grade by grade percentage
     */
    @ParameterizedTest
    @CsvSource({ "GRADE, gradePercentage=70", "BONUS, gradePercentage=70", "GRADE, gradePercentage=70&bonusPercentage=30", "BONUS, gradePercentage=30&bonusPercentage=70" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetGradeStepByPercentageForCourse(GradeType gradeType, String percentages) throws Exception {
        String gradeName = "Name";
        GradeStep gradeStep = new GradeStep();
        gradeStep.setGradeName(gradeName);
        gradeStep.setLowerBoundPercentage(60);
        gradeStep.setUpperBoundPercentage(100);
        gradeStep.setIsPassingGrade(true);
        gradeStep.setGradingScale(courseGradingScale);
        gradeSteps = Set.of(gradeStep);
        courseGradingScale.setGradeSteps(gradeSteps);
        courseGradingScale.setGradeType(gradeType);
        gradingScaleRepository.save(courseGradingScale);

        // Add student participation to course to avoid receiving no-participation special grade.
        ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(5);
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, pastTimestamp, pastTimestamp, pastTimestamp);
        Long individualTextExerciseId = textExercise.getId();
        textExerciseUtilService.createIndividualTextExercise(course, pastTimestamp, pastTimestamp, pastTimestamp);
        User student = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        participationUtilService.createParticipationSubmissionAndResult(individualTextExerciseId, student, 10.0, 10.0, 70, true);

        GradeDTO foundGrade = request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/match-grade-step?" + percentages, HttpStatus.OK, GradeDTO.class);

        assertThat(foundGrade.gradeName()).isEqualTo(gradeName);
        assertThat(foundGrade.gradeType()).isEqualTo(gradeType);
        assertThat(foundGrade.isPassingGrade()).isTrue();
    }

    /**
     * Test get request for a single grade for no participation special grade
     *
     * @throws Exception some error during the test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetGradeStepForNoParticipationSpecialGradeForCourse() throws Exception {
        String noParticipationGrade = "noPart.";
        courseGradingScale.setNoParticipationGrade(noParticipationGrade);
        courseGradingScale.setGradeType(GradeType.GRADE);
        gradingScaleRepository.save(courseGradingScale);

        GradeDTO foundGrade = request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/match-grade-step?gradePercentage=0", HttpStatus.OK, GradeDTO.class);

        assertThat(foundGrade.gradeName()).isEqualTo(noParticipationGrade);
        assertThat(foundGrade.gradeType()).isEqualTo(GradeType.GRADE);
        assertThat(foundGrade.isPassingGrade()).isFalse();
    }

    /**
     * Test get request for a single grade for plagiarism special grade
     *
     * @throws Exception some error during the test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetGradeStepForPlagiarismSpecialGradeForCourse() throws Exception {
        String plagiarismGrade = "Plag.";
        courseGradingScale.setPlagiarismGrade(plagiarismGrade);
        courseGradingScale.setGradeType(GradeType.BONUS);
        gradingScaleRepository.save(courseGradingScale);

        // Add student participation to course to avoid receiving no-participation special grade.
        ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(5);
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, pastTimestamp, pastTimestamp, pastTimestamp);
        Long individualTextExerciseId = textExercise.getId();
        User student = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        participationUtilService.createParticipationSubmissionAndResult(individualTextExerciseId, student, 10.0, 10.0, 50, true);

        var coursePlagiarismCase = new PlagiarismCase();
        coursePlagiarismCase.setStudent(student);
        coursePlagiarismCase.setExercise(textExercise);
        coursePlagiarismCase.setVerdict(PlagiarismVerdict.PLAGIARISM);
        plagiarismCaseRepository.save(coursePlagiarismCase);

        GradeDTO foundGrade = request.get("/api/assessment/courses/" + course.getId() + "/grading-scale/match-grade-step?gradePercentage=50", HttpStatus.OK, GradeDTO.class);

        assertThat(foundGrade.gradeName()).isEqualTo(plagiarismGrade);
        assertThat(foundGrade.gradeType()).isEqualTo(GradeType.BONUS);
        assertThat(foundGrade.isPassingGrade()).isFalse();
    }

    /**
     * Test get request for a single grade step by grade percentage when no grading scale exists
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetGradeStepByPercentageForExamNoGradingScaleExists() throws Exception {
        request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/match-grade-step?gradePercentage=70", HttpStatus.OK, Void.class);
    }

    /**
     * Test get request for a single grade step by grade pecentage as a student
     * when the exam results have not been published yet
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetGradeStepByPercentageForExamForbidden() throws Exception {
        gradingScaleRepository.save(examGradingScale);

        request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/match-grade-step?gradePercentage=70", HttpStatus.FORBIDDEN,
                GradeDTO.class);
    }

    /**
     * Test get request for a single grade by grade percentage
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetGradeStepByPercentageForExam() throws Exception {
        GradeStep gradeStep = new GradeStep();
        gradeStep.setGradeName("Test grade");
        gradeStep.setLowerBoundPercentage(0);
        gradeStep.setUpperBoundPercentage(40);
        gradeStep.setIsPassingGrade(false);
        gradeStep.setGradingScale(examGradingScale);
        gradeSteps = Set.of(gradeStep);
        examGradingScale.setGradeSteps(gradeSteps);
        examGradingScale.setGradeType(GradeType.BONUS);
        gradingScaleRepository.save(examGradingScale);
        exam.setPublishResultsDate(ZonedDateTime.now().minusMinutes(1));
        examRepository.save(exam);

        GradeDTO foundGrade = request.get("/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/match-grade-step?gradePercentage=35",
                HttpStatus.OK, GradeDTO.class);

        assertThat(foundGrade.gradeName()).isEqualTo("Test grade");
        assertThat(foundGrade.gradeType()).isEqualTo(GradeType.BONUS);
        assertThat(foundGrade.isPassingGrade()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void singleGradeStepsBindBothScaleAndExamCourse() throws Exception {
        GradeStep courseStep = saveSingleGuardGradeStep(courseGradingScale, "course grade");
        GradeStep examStep = saveSingleGuardGradeStep(examGradingScale, "exam grade");
        String courseUrl = "/api/assessment/courses/" + course.getId() + "/grading-scale/grade-steps/";
        String examUrl = "/api/assessment/courses/" + course.getId() + "/exams/" + exam.getId() + "/grading-scale/grade-steps/";
        assertThat(request.get(courseUrl + courseStep.getId(), HttpStatus.OK, GradeStepDTO.class).gradeName()).isEqualTo("course grade");
        assertThat(request.get(examUrl + examStep.getId(), HttpStatus.OK, GradeStepDTO.class).gradeName()).isEqualTo("exam grade");
        request.get(courseUrl + examStep.getId(), HttpStatus.FORBIDDEN, GradeStepDTO.class);
        request.get(examUrl + courseStep.getId(), HttpStatus.FORBIDDEN, GradeStepDTO.class);
        exam.setCourse(courseUtilService.createCourse());
        examRepository.save(exam);
        request.get(examUrl + examStep.getId(), HttpStatus.FORBIDDEN, GradeStepDTO.class);
    }

    private GradeStep saveSingleGuardGradeStep(GradingScale scale, String name) {
        GradeStep step = new GradeStep();
        step.setGradeName(name);
        step.setLowerBoundPercentage(0);
        step.setUpperBoundPercentage(100);
        step.setUpperBoundInclusive(true);
        step.setGradingScale(scale);
        scale.setGradeSteps(Set.of(step));
        return gradingScaleRepository.save(scale).getGradeSteps().iterator().next();
    }

}
