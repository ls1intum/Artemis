package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.service.AssessmentDashboardService;
import de.tum.cit.aet.artemis.assessment.service.TutorParticipationService;
import de.tum.cit.aet.artemis.assessment.test_repository.ComplaintResponseTestRepository;
import de.tum.cit.aet.artemis.assessment.util.ComplaintUtilService;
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
    private ParticipationUtilService participationUtilService;

    @Autowired
    private TutorParticipationService tutorParticipationService;

    @Autowired
    private ComplaintUtilService complaintUtilService;

    @Autowired
    private ComplaintRepository complaintRepository;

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
        var state = dashboardService.prepareDashboard(Set.of(exercise), tutor.getId(), null);
        assertThat(queryInterceptor.getQueryCount()).isLessThanOrEqualTo(6);
        assertThat(exercise.getNumberOfComplaints()).isEqualTo(2);
        assertThat(exercise.getNumberOfOpenComplaints()).as("A draft response leaves the complaint open").isOne();
        assertThat(exercise.getNumberOfMoreFeedbackRequests()).isOne();
        assertThat(exercise.getNumberOfOpenMoreFeedbackRequests()).isOne();
        assertThat(exercise.getAverageRating()).isNull();
        assertThat(exercise.getNumberOfRatings()).as("Completed assessments without ratings").isZero();
        queryInterceptor.startQueryCount();
        assertThat(complaintRepository.countForDashboard(Set.of(exercise.getId()), false)).isEqualTo(new ComplaintRepository.DashboardCounts(2, 1, 1, 0));
        assertThat(complaintRepository.countByAssessorForExercise(exercise.getId())).containsExactly(new ComplaintRepository.AssessorCounts(tutor.getId(), 2, 1, 1, 1));
        assertThat(complaintRepository.countByReviewerForExercise(exercise.getId())).containsExactly(new ComplaintRepository.ReviewerCounts(tutor.getId(), 1, 0));
        assertThat(queryInterceptor.getQueryCount()).isEqualTo(3);

        var current = state.get(exercise.getId());
        assertThat(current.tutorId()).isEqualTo(tutor.getId());
        assertThat(current.id()).isEqualTo(participation.getId());
        assertThat(current.status()).isEqualTo(participation.getStatus());
    }

    @Test
    void emptyDashboardsDoNotQueryTheDatabase() {
        queryInterceptor.startQueryCount();
        assertThat(dashboardService.prepareDashboard(Set.of(), 1L, null)).isEmpty();
        assertThat(dashboardService.prepareDashboard(Set.of(), 1L, 2)).isEmpty();
        assertThat(queryInterceptor.getQueryCount()).isZero();
    }
}
