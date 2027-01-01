package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.service.AssessmentDashboardService;
import de.tum.cit.aet.artemis.assessment.service.TutorParticipationService;
import de.tum.cit.aet.artemis.assessment.test_repository.ComplaintResponseTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ComplaintTestRepository;
import de.tum.cit.aet.artemis.assessment.util.ComplaintUtilService;
import de.tum.cit.aet.artemis.core.dto.DueDateStat;
import de.tum.cit.aet.artemis.core.dto.StatsForDashboardDTO;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class AssessmentDashboardIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "assessmentdashboard";

    @Autowired
    private AssessmentDashboardService dashboardService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private TutorParticipationService tutorParticipationService;

    @Autowired
    private ComplaintUtilService complaintUtilService;

    @Autowired
    private ComplaintTestRepository complaintRepository;

    @Autowired
    private ComplaintResponseTestRepository complaintResponseRepository;

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1")
    void courseCountsOnlySubmittedResponsesAndKeepsTutorStateSeparate() {
        userUtilService.addUsers(TEST_PREFIX, 3, 2, 0, 1);
        var course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Dashboard", TEST_PREFIX);
        var exercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        tutorParticipationService.createNewParticipation(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "tutor2"));
        var participation = tutorParticipationService.createNewParticipation(exercise, tutor);
        for (int i = 1; i <= 3; i++) {
            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student" + i);
            var submission = textExerciseUtilService.createSubmissionForTextExercise(exercise, student, "Answer");
            var result = participationUtilService.addResultToSubmission(submission, AssessmentType.MANUAL, tutor).getLatestResult();
            var complaint = complaintRepository.save(new Complaint().participant(student).result(result).accepted(i == 1 ? Boolean.TRUE : null)
                    .complaintType(i == 3 ? ComplaintType.MORE_FEEDBACK : ComplaintType.COMPLAINT));
            if (i <= 2) {
                var response = complaintUtilService.createInitialEmptyResponse(tutor.getLogin(), complaint);
                if (i == 1) {
                    response.setSubmittedTime(ZonedDateTime.now());
                    complaintResponseRepository.save(response);
                }
            }
        }

        queryInterceptor.startQueryCount();
        var dashboard = dashboardService.loadDashboard(Set.of(exercise), tutor.getId(), null);
        assertThat(queryInterceptor.getQueryCount()).isLessThanOrEqualTo(6);
        var statistics = dashboard.get(exercise.getId()).statistics();
        assertThat(statistics.complaints()).isEqualTo(2);
        assertThat(statistics.openComplaints()).as("A draft response leaves the complaint open").isOne();
        assertThat(statistics.moreFeedbackRequests()).isOne();
        assertThat(statistics.openMoreFeedbackRequests()).isOne();
        assertThat(statistics.averageRating()).isNull();
        assertThat(statistics.ratings()).as("Completed assessments without ratings").isZero();
        queryInterceptor.startQueryCount();
        assertThat(complaintRepository.countForDashboard(Set.of(exercise.getId()), false)).isEqualTo(new ComplaintRepository.DashboardCounts(2, 1, 1, 0));
        assertThat(complaintRepository.countByAssessorForExercise(exercise.getId())).containsExactly(new ComplaintRepository.AssessorCounts(tutor.getId(), 2, 1, 1, 1));
        assertThat(complaintRepository.countByReviewerForExercise(exercise.getId())).containsExactly(new ComplaintRepository.ReviewerCounts(tutor.getId(), 1, 0));
        assertThat(queryInterceptor.getQueryCount()).isEqualTo(3);

        var current = dashboard.get(exercise.getId()).tutor();
        assertThat(current.tutorId()).isEqualTo(tutor.getId());
        assertThat(current.id()).isEqualTo(participation.getId());
        assertThat(current.status()).isEqualTo(participation.getStatus());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1")
    void examExerciseCountsLocksOfOtherTutorsInTheirCorrectionRound() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 4, 2, 0, 0);
        var exercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        var exam = exercise.getExerciseGroup().getExam();
        exam.setNumberOfCorrectionRoundsInExam(2);
        examRepository.save(exam);
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var otherTutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor2");

        // The other tutor assesses one submission in the first round and two in the second round. The lock of the requesting tutor does not count.
        lockAssessment(submitExamAnswer(exercise, 1), otherTutor);
        lockAssessment(finishAssessment(submitExamAnswer(exercise, 2), tutor), otherTutor);
        lockAssessment(finishAssessment(submitExamAnswer(exercise, 3), tutor), otherTutor);
        lockAssessment(finishAssessment(submitExamAnswer(exercise, 4), otherTutor), tutor);

        var stats = request.get("/api/exercise/exercises/" + exercise.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);

        assertThat(stats.getNumberOfLockedAssessmentByOtherTutorsOfCorrectionRound()).extracting(DueDateStat::inTime).containsExactly(1L, 2L);
        assertThat(stats.getNumberOfAssessmentsOfCorrectionRounds()).extracting(DueDateStat::inTime).containsExactly(3L, 0L);
    }

    private Submission submitExamAnswer(TextExercise exercise, int student) {
        return textExerciseUtilService.createSubmissionForTextExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "student" + student), "Answer");
    }

    private Submission finishAssessment(Submission submission, User assessor) {
        return participationUtilService.addResultToSubmission(submission, AssessmentType.MANUAL, assessor);
    }

    private void lockAssessment(Submission submission, User assessor) {
        participationUtilService.addResultToSubmission(submission, AssessmentType.MANUAL, assessor, null, true, null);
    }

    @Test
    void emptyDashboardsDoNotQueryTheDatabase() {
        queryInterceptor.startQueryCount();
        assertThat(dashboardService.loadDashboard(Set.of(), 1L, null)).isEmpty();
        assertThat(dashboardService.loadDashboard(Set.of(), 1L, 2)).isEmpty();
        assertThat(queryInterceptor.getQueryCount()).isZero();
    }
}
