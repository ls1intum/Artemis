package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentNote;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

class ResultTest extends AbstractSpringIntegrationIndependentBatchTest {

    Result result = new Result();

    List<Feedback> feedbackList;

    private Course course;

    Double offsetByTenThousandth = 0.0001;

    @Autowired
    private ResultTestRepository resultRepository;

    @Autowired
    private CourseUtilService courseUtilService;

    @BeforeEach
    void setUp() {
        Feedback feedback1 = new Feedback();
        feedback1.setCredits(2.5);
        Feedback feedback2 = new Feedback();
        feedback2.setCredits(-0.5);
        Feedback feedback3 = new Feedback();
        feedback3.setCredits(1.5);
        Feedback feedback4 = new Feedback();
        feedback4.setCredits(-1.5);
        Feedback feedback5 = new Feedback();
        feedback5.setCredits(3.0);
        feedbackList = List.of(feedback1, feedback2, feedback3, feedback4, feedback5);

        course = courseUtilService.addEmptyCourse();
        course.setAccuracyOfScores(1);
        var exercise = new TextExercise().course(course);
        ProgrammingExerciseStudentParticipation participation = new ProgrammingExerciseStudentParticipation();
        participation.setExercise(exercise);
        var submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission.setParticipation(participation);
        result.setSubmission(submission);
    }

    @Test
    void evaluateFeedback() {
        double maxPoints = 7.0;
        result.setFeedbacks(feedbackList);

        double calculatedPoints = resultRepository.calculateTotalPoints(feedbackList);
        double totalPoints = resultRepository.constrainToRange(calculatedPoints, maxPoints);
        result.setScore(100.0 * totalPoints / maxPoints);

        assertThat(result.getScore()).isEqualTo(5.0 / maxPoints * 100, Offset.offset(offsetByTenThousandth));
    }

    @Test
    void evaluateFeedback_totalScoreGreaterMaxScore() {
        result.setFeedbacks(feedbackList);

        double calculatePoints = resultRepository.calculateTotalPoints(feedbackList);
        double totalPoints = resultRepository.constrainToRange(calculatePoints, 4.0);
        result.setScore(100.0 * totalPoints / 4.0);

        assertThat(result.getScore()).isEqualTo(100);
    }

    @Test
    void evaluateFeedback_negativeTotalScore() {
        Feedback feedback1 = new Feedback();
        feedback1.setCredits(-2.5);
        Feedback feedback2 = new Feedback();
        feedback2.setCredits(-0.5);
        Feedback feedback3 = new Feedback();
        feedback3.setCredits(1.567);
        feedbackList = List.of(feedback1, feedback2, feedback3);
        result.setFeedbacks(feedbackList);

        double calculatePoints = resultRepository.calculateTotalPoints(feedbackList);
        double totalPoints = resultRepository.constrainToRange(calculatePoints, 7.0);
        result.setScore(100.0 * totalPoints / 7.0);

        assertThat(result.getScore()).isZero();
    }

    @Test
    void setScoreShouldUseZeroIfMaxPointsAreZero() {
        result.setScore(5.0, 0.0, course);

        assertThat(result.getScore()).isZero();
        assertThat(result.isSuccessful()).isFalse();
    }

    @Test
    void filterSensitiveInformationKeepsOnlyPublicGradingFeedback() {
        var instruction = new GradingInstruction();
        instruction.setId(42L);
        instruction.setCredits(2);
        instruction.setUsageCount(1);
        instruction.setFeedback("Well explained");
        instruction.setInstructionDescription("Check the alternative proof");
        instruction.setGradingScale("Complete");
        var feedback = new Feedback();
        feedback.setGradingInstruction(instruction);
        var assessment = new Result().addFeedback(feedback);

        assessment.filterSensitiveInformation();

        var visible = feedback.getGradingInstruction();
        assertThat(visible.getInstructionDescription()).isNull();
        assertThat(visible.getGradingScale()).isNull();
        assertThat(visible.getFeedback()).isEqualTo("Well explained");
        assertThat(visible.getId()).isEqualTo(42L);
        assertThat(visible.getCredits()).isEqualTo(2);
        assertThat(visible.getUsageCount()).isOne();
        assertThat(instruction.getInstructionDescription()).isEqualTo("Check the alternative proof");
        assertThat(instruction.getGradingScale()).isEqualTo("Complete");
    }

    @Test
    void filterSensitiveInformation() {
        Result result = new Result();
        result.setAssessor(new User());
        result.setAssessmentNote(new AssessmentNote());

        assertThat(result.getAssessor()).isNotNull();
        assertThat(result.getAssessmentNote()).isNotNull();

        result.filterSensitiveInformation();

        assertThat(result.getAssessor()).isNull();
        assertThat(result.getAssessmentNote()).isNull();
    }
}
