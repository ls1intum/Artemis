package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.BonusStrategy;
import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.dto.BonusResultDTO;
import de.tum.cit.aet.artemis.assessment.repository.BonusRepository;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.repository.LongFeedbackTextRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.TestCaseFeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.TextBlockRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.ExerciseResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.StudentResultDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithGradeDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.GradeKeyRowDTO;
import de.tum.cit.aet.artemis.exam.service.ExamService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The document prints the grade, the bonus and the verdict as the summary on the screen shows them.
 */
class ExamSummaryResultOverviewTest {

    private final ExamService examService = mock(ExamService.class);

    private final GradingScaleRepository gradingScaleRepository = mock(GradingScaleRepository.class);

    private final BonusRepository bonusRepository = mock(BonusRepository.class);

    private ExamSummaryDocumentService service;

    private StudentExam studentExam;

    @BeforeEach
    void setUp() {
        service = new ExamSummaryDocumentService(examService, gradingScaleRepository, mock(ResultRepository.class), mock(ResultService.class), mock(ComplaintRepository.class),
                bonusRepository, mock(ProgrammingFeedbackSynthesizerService.class), mock(TestCaseFeedbackRepository.class), mock(LongFeedbackTextRepository.class),
                mock(TextBlockRepository.class), JsonObjectMapper.get());
        var exam = new Exam();
        exam.setId(1L);
        exam.setExamMode(ExamMode.REAL);
        var course = new Course();
        course.setId(2L);
        exam.setCourse(course);
        studentExam = new StudentExam();
        studentExam.setId(3L);
        studentExam.setExam(exam);
        studentExam.setUser(new User());
        studentExam.setSubmitted(true);
    }

    private static GradeStep step(String name, double from, double to, boolean passing) {
        var step = new GradeStep();
        step.setGradeName(name);
        step.setLowerBoundPercentage(from);
        step.setUpperBoundPercentage(to);
        step.setIsPassingGrade(passing);
        return step;
    }

    private void gradingScale() {
        var scale = new GradingScale();
        scale.setGradeSteps(Set.of(step("5.0", 0, 50, false), step("4.0", 50, 80, true), step("1.0", 80, 100, true)));
        when(gradingScaleRepository.findByExamId(1L)).thenReturn(Optional.of(scale));
    }

    private ExamSummaryDocumentDTO assemble(@Nullable String grade, boolean passed, @Nullable BonusResultDTO bonus, List<Long> pendingExerciseIds) {
        var result = new StudentResultDTO(1L, "Student", null, "student1", null, true, 45.0, 45.0, grade, "first correction", passed, 0.0, bonus, Map.of(), null, 100.0);
        when(examService.getStudentExamGradesForSummary(any(), anyBoolean(), any()))
                .thenReturn(new StudentExamWithGradeDTO(100.0, 0.0, GradeType.GRADE, null, result, Map.of(), pendingExerciseIds));
        studentExam.setTestRun(true);
        return service.assemble(studentExam, ExamSummaryViewProfile.STUDENT, Locale.ENGLISH, ZoneOffset.UTC);
    }

    private static BonusResultDTO bonus(@Nullable Double sourcePoints, @Nullable String finalGrade) {
        return new BonusResultDTO(BonusStrategy.GRADES_CONTINUOUS, "Midterm", sourcePoints, "0.3", 45.0, finalGrade, null, null, null);
    }

    @Test
    void assemble_withABonus_printsTheFinalGradeAndTheGradeBeforeIt() {
        gradingScale();

        var document = assemble("5.0", false, bonus(10.0, "4.0"), List.of());

        assertThat(document.result().grade()).isEqualTo("4.0");
        assertThat(document.result().gradeBeforeBonus()).isEqualTo("5.0");
        assertThat(document.result().passed()).isTrue();
        assertThat(document.result().gradeKey()).filteredOn(GradeKeyRowDTO::achieved).extracting(GradeKeyRowDTO::gradeName).containsExactly("4.0");
        assertThat(document.notices()).doesNotContain(ExamSummaryNotice.BONUS_PENDING);
    }

    @Test
    void assemble_withAFinalGradeBetweenTheSteps_printsNoVerdict() {
        gradingScale();

        var document = assemble("4.0", true, bonus(10.0, "3.7"), List.of());

        assertThat(document.result().grade()).isEqualTo("3.7");
        assertThat(document.result().passed()).isNull();
    }

    @Test
    void assemble_withAPendingBonus_printsTheGradeWithoutItAndSaysSo() {
        gradingScale();

        var document = assemble("4.0", true, bonus(null, null), List.of());

        assertThat(document.result().grade()).isEqualTo("4.0");
        assertThat(document.result().gradeBeforeBonus()).isNull();
        assertThat(document.result().passed()).isTrue();
        assertThat(document.notices()).contains(ExamSummaryNotice.BONUS_PENDING);
    }

    @Test
    void assemble_withoutAGradingScale_doesNotCallTheExamFailed() {
        var document = assemble("", false, null, List.of());

        assertThat(document.result().grade()).isNull();
        assertThat(document.result().passed()).isNull();
        assertThat(document.result().gradeKey()).isEmpty();
    }

    /** 11 of 13 tests give a score of 84.6 %, but the rounded 25.4 of 30 points are 84.7 %. */
    @Test
    void assemble_anExerciseWithRoundedPoints_printsTheScoreOfItsResult() {
        var exercise = new TextExercise();
        exercise.setId(7L);
        exercise.setMaxPoints(30.0);
        studentExam.setExercises(List.of(exercise));
        var exerciseResult = new ExerciseResultDTO(7L, "Sorting", 30.0, 84.6, 25.4, true);
        var result = new StudentResultDTO(1L, "Student", null, "student1", null, true, 25.4, 25.4, null, null, false, 0.0, null, Map.of(4L, exerciseResult), null, 100.0);
        when(examService.getStudentExamGradesForSummary(any(), anyBoolean(), any()))
                .thenReturn(new StudentExamWithGradeDTO(100.0, 0.0, GradeType.NONE, null, result, Map.of(7L, 25.4), List.of()));
        studentExam.setTestRun(true);

        var document = service.assemble(studentExam, ExamSummaryViewProfile.STUDENT, Locale.ENGLISH, ZoneOffset.UTC);

        assertThat(document.result().exercises().getFirst().percentage()).isEqualTo(84.6);
        assertThat(document.exercises().getFirst().percentage()).isEqualTo(84.6);
    }

    @Test
    void assemble_aPracticeExamWithRunningBuildsAndATextExercise_saysWhatTheResultLeavesOut() {
        studentExam.getExam().setExamMode(ExamMode.PRACTICE);
        studentExam.setExam(studentExam.getExam());
        Exercise text = new TextExercise();
        text.setId(1L);
        Exercise quiz = new QuizExercise();
        quiz.setId(2L);
        studentExam.setExercises(List.of(text, quiz));

        assertThat(assemble("", false, null, List.of(2L)).notices()).contains(ExamSummaryNotice.PARTIAL_PRACTICE_RESULT, ExamSummaryNotice.AUTOMATIC_RESULTS_PENDING);

        studentExam.setExercises(List.of(quiz));
        assertThat(assemble("", false, null, List.of()).notices()).doesNotContain(ExamSummaryNotice.PARTIAL_PRACTICE_RESULT, ExamSummaryNotice.AUTOMATIC_RESULTS_PENDING);
    }
}
