package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismSubmissionRepository;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismCaseService;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismService;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismResultTestRepository;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class PlagiarismServiceTest {

    private static final long EXERCISE_ID = 7L;

    private PlagiarismComparisonRepository comparisonRepository;

    private PlagiarismCaseService plagiarismCaseService;

    private AuthorizationCheckService authCheckService;

    private PlagiarismSubmissionRepository plagiarismSubmissionRepository;

    private PlagiarismResultTestRepository resultRepository;

    private PlagiarismService service;

    @BeforeEach
    void setUp() {
        comparisonRepository = mock(PlagiarismComparisonRepository.class);
        plagiarismCaseService = mock(PlagiarismCaseService.class);
        authCheckService = mock(AuthorizationCheckService.class);
        plagiarismSubmissionRepository = mock(PlagiarismSubmissionRepository.class);
        resultRepository = mock(PlagiarismResultTestRepository.class);
        service = new PlagiarismService(comparisonRepository, plagiarismCaseService, authCheckService, plagiarismSubmissionRepository, resultRepository);
    }

    private static Submission submissionWithScore(Double score) {
        var submission = new TextSubmission();
        if (score != null) {
            var result = new Result();
            result.setId(1L);
            result.setScore(score);
            submission.setResults(Set.of(result));
        }
        return submission;
    }

    @ParameterizedTest
    @CsvSource({ "50.0, 50, true", "49.9, 50, false", "100.0, 50, true", "0.0, 0, true" })
    void hasMinimumScore_comparesTheScoreOfTheLatestResultInclusively(double score, int minimumScore, boolean expected) {
        assertThat(PlagiarismService.hasMinimumScore(submissionWithScore(score), minimumScore)).isEqualTo(expected);
    }

    @Test
    void hasMinimumScore_requiresAScoredResultUnlessTheMinimumIsZero() {
        assertThat(PlagiarismService.hasMinimumScore(submissionWithScore(null), 0)).as("no minimum").isTrue();
        assertThat(PlagiarismService.hasMinimumScore(submissionWithScore(null), 1)).as("no result").isFalse();

        var submissionWithUnscoredResult = new TextSubmission();
        var result = new Result();
        result.setId(1L);
        submissionWithUnscoredResult.setResults(Set.of(result));
        assertThat(PlagiarismService.hasMinimumScore(submissionWithUnscoredResult, 1)).as("result without score").isFalse();
    }

    @Test
    void filterForStudents_keepsStudentsAndTeamsButNotTheCourseStaff() {
        var exercise = new TextExercise();
        var student = new User();
        var tutor = new User();
        when(authCheckService.isAtLeastTeachingAssistantForExercise(exercise, student)).thenReturn(false);
        when(authCheckService.isAtLeastTeachingAssistantForExercise(exercise, tutor)).thenReturn(true);

        var studentParticipation = new StudentParticipation();
        studentParticipation.setExercise(exercise);
        studentParticipation.setParticipant(student);
        var tutorParticipation = new StudentParticipation();
        tutorParticipation.setExercise(exercise);
        tutorParticipation.setParticipant(tutor);
        var teamParticipation = new StudentParticipation();
        teamParticipation.setExercise(exercise);
        teamParticipation.setParticipant(new Team());
        var participationWithoutParticipant = new StudentParticipation();
        participationWithoutParticipant.setExercise(exercise);

        var filter = service.filterForStudents();

        assertThat(filter.test(studentParticipation)).isTrue();
        assertThat(filter.test(tutorParticipation)).isFalse();
        assertThat(filter.test(teamParticipation)).isTrue();
        assertThat(filter.test(participationWithoutParticipant)).isFalse();
    }

    @Test
    void updatePlagiarismComparisonStatus_denyingAndResettingAreLeftToTheCaseService() {
        service.updatePlagiarismComparisonStatus(1L, PlagiarismStatus.CONFIRMED);
        verify(comparisonRepository).updatePlagiarismComparisonStatus(1L, PlagiarismStatus.CONFIRMED);
        verify(plagiarismCaseService).createOrAddToPlagiarismCasesForComparison(1L);

        service.updatePlagiarismComparisonStatus(2L, PlagiarismStatus.DENIED);
        verify(plagiarismCaseService).denyComparisonAndRemoveSubmissionsFromCases(2L);

        service.updatePlagiarismComparisonStatus(3L, PlagiarismStatus.NONE);
        verify(plagiarismCaseService).resetComparisonStatus(3L);

        // the case service checks the verdicts and changes the status together with the cases, so the status must not be written without this check
        verifyNoMoreInteractions(comparisonRepository, plagiarismCaseService);
    }
}
