package de.tum.cit.aet.artemis.assessment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.dto.GradingScaleSettingsDTO;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.util.GradingScaleUtilService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class GradingScaleServiceTest extends AbstractSpringIntegrationIndependentBatchTest {

    @Autowired
    private GradingScaleService gradingScaleService;

    @Autowired
    private GradingScaleRepository gradingScaleRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private GradingScaleUtilService gradingScaleUtilService;

    private GradingScale gradingScale;

    private Set<GradeStep> gradeSteps;

    private Exam exam;

    private Course course;

    /**
     * Initialize attributes
     */
    @BeforeEach
    void init() {
        gradingScale = new GradingScale();
        gradeSteps = new HashSet<>();
        course = courseUtilService.addEmptyCourse();
        exam = examUtilService.addExam(course);
    }

    /**
     * Test match percentage query with invalid grade percentages
     *
     * @param invalidPercentage the invalid percentage
     */
    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(doubles = { -60, -1.3, -0.0002 })
    @WithMockUser(username = "instructor1", roles = "USER")
    void testMatchPercentageToGradeStepInvalidPercentage(double invalidPercentage) {
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        var savedGradingScale = gradingScaleRepository.save(gradingScale);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> gradingScaleRepository.matchPercentageToGradeStep(invalidPercentage, savedGradingScale))
                .withMessage("Grade percentages must be greater than 0")
                .matches(exception -> "gradeStep".equals(exception.getEntityName()) && "invalidGradePercentage".equals(exception.getErrorKey()));

    }

    /**
     * Test saving of an invalid grading scale
     */
    @Test
    @WithMockUser(username = "instructor1", roles = "USER")
    void testMatchPercentageToGradeStepNoValidMapping() {
        gradeSteps = gradingScaleUtilService.generateGradeStepSet(gradingScale, false);
        gradingScale.setGradeSteps(gradeSteps);
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        double percentage = 85;

        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> gradingScaleRepository.matchPercentageToGradeStep(percentage, gradingScale))
                .withMessage("No grade step in selected grading scale matches given percentage");
    }

    /**
     * Test mapping of a valid grade percentage to a grade step
     */
    @Test
    @WithMockUser(username = "instructor1", roles = "USER")
    void testMatchPercentageToGradeStepValidMappingExists() {
        GradeStep expectedGradeStep = createCustomGradeStep("Pass", 60, 90);
        gradingScale = gradingScaleRepository.save(gradingScale);

        double percentage = 70;

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(percentage, gradingScale);

        assertThat(gradeStep).usingRecursiveComparison().ignoringFields("gradingScale", "gradingScale", "id").isEqualTo(expectedGradeStep);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(doubles = { 125, 160 })
    @WithMockUser(username = "instructor1", roles = "USER")
    void testMatchPercentageToGradeStepWithBonusPoints(double bonusPercentage) {
        GradeStep expectedGradeStep = createCustomGradeStep("🐧", 100, 150);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(bonusPercentage, gradingScale);

        assertThat(gradeStep).usingRecursiveComparison().ignoringFields("gradingScale", "gradingScale", "id").isEqualTo(expectedGradeStep);
    }

    /**
     * Test saving of an invalid grading scale - missing grade names
     */
    @Test
    @WithMockUser(username = "instructor1", roles = "USER")
    void testSaveGradingScaleInvalidGradeStepsNoGradeName() {
        createCustomGradeStep("", 70, 95);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> gradingScaleService.saveGradingScale(gradingScale))
                .withMessage("Not all grade steps are following the correct format.")
                .matches(exception -> "gradeStep".equals(exception.getEntityName()) && "invalidGradeStepFormat".equals(exception.getErrorKey()));
    }

    /**
     * Test saving of an invalid grading scale - non-matching percentage bounds
     */
    @Test
    @WithMockUser(username = "instructor1", roles = "USER")
    void testSaveGradingScaleInvalidGradeStepsInvalidPercentageValues() {
        createCustomGradeStep("Name", 90, 80);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> gradingScaleService.saveGradingScale(gradingScale))
                .withMessage("Not all grade steps are following the correct format.")
                .matches(exception -> exception.getEntityName().equals("gradeStep") && exception.getErrorKey().equals("invalidGradeStepFormat"));
    }

    private GradeStep createCustomGradeStep(String gradeName, double lowerBound, double upperBound) {
        GradeStep gradeStep = new GradeStep();
        gradeStep.setIsPassingGrade(true);
        gradeStep.setGradeName(gradeName);
        gradeStep.setLowerBoundPercentage(lowerBound);
        gradeStep.setUpperBoundPercentage(upperBound);
        gradeStep.setGradingScale(gradingScale);
        gradingScale.setGradeSteps(Set.of(gradeStep));
        gradingScale.setCourse(course);
        return gradeStep;
    }

    /**
     * Test saving of an invalid grading scale - no valid grade step mapping
     */
    @Test
    @WithMockUser(username = "instructor1", roles = "USER")
    void testSaveGradingScaleInvalidGradeStepSet() {
        gradeSteps = gradingScaleUtilService.generateGradeStepSet(gradingScale, false);
        gradingScale.setGradeSteps(gradeSteps);
        gradingScale.setExam(exam);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> gradingScaleService.saveGradingScale(gradingScale))
                .withMessage("Grade step set can't match to a valid grading scale.")
                .matches(exception -> "gradeStep".equals(exception.getEntityName()) && "invalidGradeStepAdjacency".equals(exception.getErrorKey()));
    }

    /**
     * Test saving of a valid grading scale
     */
    @Test
    @WithMockUser(username = "instructor1", roles = "USER")
    void testSaveGradingScaleValidGradeStepSet() {
        gradeSteps = gradingScaleUtilService.generateGradeStepSet(gradingScale, true);
        gradingScale.setGradeSteps(gradeSteps);
        course = courseUtilService.addEmptyCourse();
        exam = examUtilService.addExam(course);
        exam.setExamMaxPoints(null);
        gradingScale.setExam(exam);
        examRepository.save(exam);

        GradingScale savedGradingScale = gradingScaleService.saveGradingScale(gradingScale);

        assertThat(savedGradingScale).usingRecursiveComparison().ignoringFields("exam", "course", "gradeSteps", "gradingScale").isEqualTo(gradingScale);
        assertThat(savedGradingScale.getGradeSteps()).usingRecursiveComparison().ignoringFields("gradingScale", "gradingScale", "id").isEqualTo(gradingScale.getGradeSteps());
    }

    /**
     * Test fetching a grading scale for course if more than one has been saved to the database
     */
    @Test
    void testGetGradingScaleForCourseIfMultipleScalesAreSaved() {
        Course course = courseUtilService.addEmptyCourse();
        GradingScale gradingScale1 = new GradingScale();
        gradingScale1.setCourse(course);
        gradingScale1.setGradeType(GradeType.GRADE);
        GradingScale gradingScale2 = new GradingScale();
        gradingScale2.setCourse(course);
        gradingScale2.setGradeType(GradeType.BONUS);
        gradingScaleRepository.save(gradingScale1);
        gradingScaleRepository.save(gradingScale2);

        SecurityUtils.setAuthorizationObject();
        assertThat(gradingScaleRepository.findByCourseIdOrElseThrow(course.getId())).isEqualTo(gradingScale1);
    }

    /**
     * Test fetching a grading scale for exam if more than one has been saved to the database
     */
    @Test
    void testGetGradingScaleForExamIfMultipleScalesAreSaved() {
        Course course = courseUtilService.addEmptyCourse();
        Exam exam = examUtilService.addExam(course);
        GradingScale gradingScale1 = new GradingScale();
        gradingScale1.setExam(exam);
        gradingScale1.setGradeType(GradeType.BONUS);
        GradingScale gradingScale2 = new GradingScale();
        gradingScale2.setExam(exam);
        gradingScale2.setGradeType(GradeType.GRADE);
        gradingScaleRepository.save(gradingScale1);
        gradingScaleRepository.save(gradingScale2);

        SecurityUtils.setAuthorizationObject();
        assertThat(gradingScaleRepository.findSettingsByExamId(exam.getId())).get().extracting(GradingScaleSettingsDTO::id).isEqualTo(gradingScale1.getId());
        assertThat(gradingScaleRepository.findAllByExamIdOrderByIdAsc(exam.getId())).as("reading keeps both").containsExactly(gradingScale1, gradingScale2);

        assertThat(gradingScaleRepository.findByExamIdOrElseThrow(exam.getId())).isEqualTo(gradingScale1);
        assertThat(gradingScaleRepository.findAllByExamIdOrderByIdAsc(exam.getId())).containsExactly(gradingScale1);
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors1() {
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(3, new double[] { 0, 40.005, 80, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(40, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(39.99, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(39.999, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors2() {
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(3, new double[] { 0, 40, 63.9901, 100 }, false, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(64, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(64.005, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step2");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors3() {
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, 50.010101, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(50, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(50.009, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors4() {
        double boundary = 60 + 1d / 7d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(60.142857, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(60.1322, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors5() {
        double boundary = 33 + 1d / 3d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(33.33, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(33, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors6() {
        double boundary = 55 + 2d / 3d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, false, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(55.67, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(55.679, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors7() {
        double boundary = 70 + 1d / 6d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(70.16, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(70.15, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors8() {
        double boundary = 45 + 5d / 6d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(45.83, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(45.825, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors9() {
        double boundary = 50 + 1d / 9d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(50.11, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(50.1, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors10() {
        double boundary = 35 + 1d / 11d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(35.09, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(35.089, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors11() {
        double boundary = 25 + 1d / 12d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(25.08, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(25, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");
    }

    /**
     * Test grade step matching for rounding errors
     */
    @Test
    void testGradeStepMatchingForRoundingErrors12() {
        double boundary = 42 + 1d / 13d;
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, boundary, 100 }, true, 1, Optional.empty());
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(42.07, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step1");

        gradeStep = gradingScaleRepository.matchPercentageToGradeStep(42.06, gradingScale);

        assertThat(gradeStep.getGradeName()).isEqualTo("Step0");
    }

    /**
     * Test grade steps matching against realistic exam results from a csv file
     */
    @Test
    void testGradeMappingWithRealExamResults() throws Exception {
        double[] gradeBoundaries = { 0, 28.3, 34.2, 40, 45.8, 51.7, 57.5, 63.3, 69.2, 75, 80.8, 86.7, 92.5, 100 };
        String[] gradeNames = { "5.0", "4.7", "4.3", "4.0", "3.7", "3.3", "3.0", "2.7", "2.3", "2.0", "1.7", "1.3", "1.0" };
        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(13, gradeBoundaries, true, 3, Optional.of(gradeNames));
        // A grading scale grades a course or an exam, and the row has to name one of the two.
        gradingScale.setCourse(course);
        gradingScale = gradingScaleRepository.save(gradingScale);

        List<String[]> results = gradingScaleUtilService.loadPercentagesAndGrades("test-data/student-grades/grades.csv");

        assertThat(results).isNotEmpty();
        for (String[] result : results) {
            if ("yes".equals(result[1])) {
                double percentage = Double.parseDouble(result[0].substring(0, result[0].length() - 1));
                GradeStep gradeStep = gradingScaleRepository.matchPercentageToGradeStep(percentage, gradingScale);
                assertThat(gradeStep.getGradeName()).isEqualTo(result[2]);
            }
            else {
                if (!result[2].isBlank()) {
                    assertThat(result[2]).isEqualTo("X");
                }
            }
        }
    }
}
