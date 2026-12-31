package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.dto.ComparedSubmissionDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismSubmissionRepository;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismAccessService;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * The comparisons are looked up per exercise, because the compared ids of different exercise types come from different id spaces and can be equal.
 */
class PlagiarismAccessServiceTest {

    private static final long EXERCISE_ID = 7L;

    private static final long OTHER_EXERCISE_ID = 8L;

    private static final long COMPARED_ID = 42L;

    private PlagiarismComparisonRepository comparisonRepository;

    private PlagiarismSubmissionRepository submissionRepository;

    private ExerciseDateService exerciseDateService;

    private PlagiarismAccessService service;

    @BeforeEach
    void setUp() {
        comparisonRepository = mock(PlagiarismComparisonRepository.class);
        submissionRepository = mock(PlagiarismSubmissionRepository.class);
        exerciseDateService = mock(ExerciseDateService.class);
        service = new PlagiarismAccessService(comparisonRepository, submissionRepository, exerciseDateService);
    }

    private static PlagiarismComparison notifiedComparisonFor(String login) {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setVerdict(PlagiarismVerdict.WARNING);
        var submission = new PlagiarismSubmission();
        submission.setSubmissionId(COMPARED_ID);
        submission.setStudentLogin(login);
        submission.setPlagiarismCase(plagiarismCase);
        var comparison = new PlagiarismComparison();
        comparison.setSubmissionA(submission);
        return comparison;
    }

    @Test
    void wasUserNotifiedByInstructor_onlyConsidersComparisonsOfTheGivenExercise() {
        when(comparisonRepository.findComparedSubmissions(EXERCISE_ID, COMPARED_ID)).thenReturn(submissionsOf(notifiedComparisonFor("student1")));
        when(comparisonRepository.findComparedSubmissions(OTHER_EXERCISE_ID, COMPARED_ID)).thenReturn(List.of());
        Submission submission = new TextSubmission();
        submission.setId(COMPARED_ID);

        assertThat(service.wasUserNotifiedByInstructor(EXERCISE_ID, submission.getId(), "student1")).isTrue();
        assertThat(service.wasUserNotifiedByInstructor(OTHER_EXERCISE_ID, submission.getId(), "student1")).isFalse();
    }

    @Test
    void findComparedCommitHash_asksForTheNewestRowOnly() {
        when(submissionRepository.findComparedCommitHashes(EXERCISE_ID, COMPARED_ID, "student1", null, Pageable.ofSize(1))).thenReturn(List.of("newest"));
        when(submissionRepository.findComparedCommitHashes(OTHER_EXERCISE_ID, COMPARED_ID, "student1", null, Pageable.ofSize(1))).thenReturn(List.of());

        assertThat(service.findComparedCommitHash(EXERCISE_ID, COMPARED_ID, "student1", null)).contains("newest");
        assertThat(service.findComparedCommitHash(OTHER_EXERCISE_ID, COMPARED_ID, "student1", null)).isEmpty();
    }

    @Test
    void findComparisonCreatedDate_asksForTheNewestRowOnly() {
        Instant created = Instant.parse("2026-01-01T10:00:00Z");
        when(submissionRepository.findComparisonCreatedDates(EXERCISE_ID, COMPARED_ID, "student1", null, Pageable.ofSize(1))).thenReturn(List.of(created));

        assertThat(service.findComparisonCreatedDate(EXERCISE_ID, COMPARED_ID, "student1", null)).contains(created);
        assertThat(service.findComparisonCreatedDate(OTHER_EXERCISE_ID, COMPARED_ID, "student1", null)).isEmpty();
    }

    /**
     * A comparison of the submission {@code COMPARED_ID} of {@code ownerLogin} with another submission of {@code otherLogin}, where both students have a case.
     */
    private static PlagiarismComparison comparisonOf(String ownerLogin, String otherLogin, PlagiarismCase ownerCase, PlagiarismCase otherCase) {
        var owned = new PlagiarismSubmission();
        owned.setSubmissionId(COMPARED_ID);
        owned.setStudentLogin(ownerLogin);
        owned.setPlagiarismCase(ownerCase);
        var other = new PlagiarismSubmission();
        other.setSubmissionId(COMPARED_ID + 1);
        other.setStudentLogin(otherLogin);
        other.setPlagiarismCase(otherCase);
        var comparison = new PlagiarismComparison();
        comparison.setSubmissionA(owned);
        comparison.setSubmissionB(other);
        return comparison;
    }

    private static PlagiarismCase caseWithPost() {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setPost(new Post());
        return plagiarismCase;
    }

    private static PlagiarismCase caseWithVerdict() {
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setVerdict(PlagiarismVerdict.NO_PLAGIARISM);
        return plagiarismCase;
    }

    private void givenComparisons(PlagiarismComparison... comparisons) {
        when(comparisonRepository.findComparedSubmissions(EXERCISE_ID, COMPARED_ID)).thenReturn(submissionsOf(comparisons));
    }

    private static List<ComparedSubmissionDTO> submissionsOf(PlagiarismComparison... comparisons) {
        return Stream.of(comparisons).flatMap(comparison -> comparison.getSubmissions().stream().map(submission -> {
            var plagiarismCase = submission.getPlagiarismCase();
            return new ComparedSubmissionDTO(submission.getSubmissionId(), submission.getStudentLogin(), comparison.getStatus(),
                    plagiarismCase != null && plagiarismCase.getPost() != null, plagiarismCase == null ? null : plagiarismCase.getVerdict());
        })).toList();
    }

    @Test
    void hasAccessToSubmission_ownSubmissionOfNotifiedStudentBeforeTheDueDate() {
        Participation participation = new StudentParticipation();
        givenComparisons(comparisonOf("student1", "student2", caseWithPost(), null));
        when(exerciseDateService.isAfterDueDate(participation)).thenReturn(false);

        assertThat(service.hasAccessToSubmission(EXERCISE_ID, COMPARED_ID, "student1", participation)).isTrue();
    }

    @Test
    void hasAccessToSubmission_submissionOfTheOtherStudentOnlyAfterTheDueDate() {
        Participation participation = new StudentParticipation();
        givenComparisons(comparisonOf("student2", "student1", null, caseWithPost()));

        when(exerciseDateService.isAfterDueDate(participation)).thenReturn(false);
        assertThat(service.hasAccessToSubmission(EXERCISE_ID, COMPARED_ID, "student1", participation)).as("before the due date").isFalse();

        when(exerciseDateService.isAfterDueDate(participation)).thenReturn(true);
        assertThat(service.hasAccessToSubmission(EXERCISE_ID, COMPARED_ID, "student1", participation)).as("after the due date").isTrue();
    }

    @Test
    void hasAccessToSubmission_deniedWhileTheStudentWasNotNotified() {
        Participation participation = new StudentParticipation();
        givenComparisons(comparisonOf("student1", "student2", new PlagiarismCase(), caseWithPost()));
        when(exerciseDateService.isAfterDueDate(participation)).thenReturn(true);

        assertThat(service.hasAccessToSubmission(EXERCISE_ID, COMPARED_ID, "student1", participation)).as("only the other student was notified").isFalse();
    }

    @Test
    void hasAccessToSubmission_deniedWithoutComparisons() {
        Participation participation = new StudentParticipation();
        when(exerciseDateService.isAfterDueDate(participation)).thenReturn(true);
        when(comparisonRepository.findComparedSubmissions(EXERCISE_ID, COMPARED_ID)).thenReturn(List.of());

        assertThat(service.hasAccessToSubmission(EXERCISE_ID, COMPARED_ID, "student1", participation)).isFalse();
    }

    @Test
    void wasUserNotifiedByInstructor_byPostOrVerdictOfTheOwnCaseOnly() {
        Submission submission = new TextSubmission();
        submission.setId(COMPARED_ID);

        givenComparisons(comparisonOf("student1", "student2", caseWithPost(), null));
        assertThat(service.wasUserNotifiedByInstructor(EXERCISE_ID, submission.getId(), "student1")).as("a post notifies the student").isTrue();
        assertThat(service.wasUserNotifiedByInstructor(EXERCISE_ID, submission.getId(), "student2")).as("the case of another student does not notify").isFalse();

        givenComparisons(comparisonOf("student1", "student2", caseWithVerdict(), null));
        assertThat(service.wasUserNotifiedByInstructor(EXERCISE_ID, submission.getId(), "student1")).as("a verdict notifies the student").isTrue();

        givenComparisons(comparisonOf("student1", "student2", new PlagiarismCase(), null));
        assertThat(service.wasUserNotifiedByInstructor(EXERCISE_ID, submission.getId(), "student1")).as("a case without post and verdict does not notify").isFalse();
    }
}
