package de.tum.cit.aet.artemis.exercise.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HashSet;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Unit tests for the result accessors of {@link Submission}.
 * <p>
 * {@link Submission#getLatestResult()} resolves by highest id and can therefore return an automatic or Athena result,
 * which is never a correction round and never carries an assessor. Operations that act on what a tutor is assessing need
 * {@link Submission#getLatestManualResult()} instead.
 */
class SubmissionResultAccessorTest {

    @Test
    void latestCompletedResultIgnoresTheFutureLeaseOfPendingAthenaFeedback() {
        Result assessed = result(1L, AssessmentType.MANUAL);
        assessed.setCompletionDate(ZonedDateTime.now().minusHours(1));
        assessed.setScore(80.0);
        Result pending = result(2L, AssessmentType.AUTOMATIC_ATHENA);
        pending.setCompletionDate(ZonedDateTime.now().plusMinutes(5));
        pending.setScore(0.0);
        pending.setSuccessful(null);
        Submission submission = submissionWith(assessed, pending);

        assertThat(submission.getLatestResult()).isEqualTo(pending);
        assertThat(submission.getLatestCompletedResult()).isEqualTo(assessed);
    }

    @Test
    void latestCompletedResultIgnoresFailedAndSuccessfulAthenaFeedback() {
        Result assessed = result(1L, AssessmentType.MANUAL);
        assessed.setCompletionDate(ZonedDateTime.now().minusHours(1));
        Result athena = result(2L, AssessmentType.AUTOMATIC_ATHENA);
        athena.setCompletionDate(ZonedDateTime.now().minusMinutes(1));
        athena.setSuccessful(false);
        Submission submission = submissionWith(assessed, athena);

        assertThat(submission.getLatestCompletedResult()).isEqualTo(assessed);
        athena.setSuccessful(true);
        assertThat(submission.getLatestCompletedResult()).isEqualTo(assessed);
    }

    @Test
    void latestGradingResultIgnoresAthenaWithoutChangingHistory() {
        Result assessed = result(1L, AssessmentType.MANUAL);
        Result athena = result(2L, AssessmentType.AUTOMATIC_ATHENA);
        athena.setCompletionDate(ZonedDateTime.now().plusMinutes(5));
        Submission submission = submissionWith(assessed, athena, null);

        assertThat(submission.getLatestGradingResult()).isSameAs(assessed);
        athena.setSuccessful(false);
        assertThat(submission.getLatestGradingResult()).isSameAs(assessed);
        athena.setSuccessful(true);
        assertThat(submission.getLatestGradingResult()).isSameAs(assessed);
        assertThat(submission.getLatestResult()).isSameAs(athena);
        assertThat(submission.getResults()).containsExactlyInAnyOrder(assessed, athena, null);
    }

    @Test
    void latestGradingResultKeepsHighestIdAndOrdinaryFailedOrDraftResults() {
        Result assessed = result(1L, AssessmentType.MANUAL);
        assessed.setCompletionDate(ZonedDateTime.now());
        Result failedBuild = result(2L, AssessmentType.AUTOMATIC);
        failedBuild.setCompletionDate(ZonedDateTime.now().minusMinutes(5));
        failedBuild.setSuccessful(false);
        Submission submission = submissionWith(assessed, failedBuild);

        assertThat(submission.getLatestGradingResult()).isSameAs(failedBuild);
        Result draft = result(3L, AssessmentType.MANUAL);
        submission.addResult(draft);
        assertThat(submission.getLatestGradingResult()).isSameAs(draft);
    }

    @Test
    void latestGradingResultSkipsARunningMultiContainerBuild() {
        Result assessed = result(1L, AssessmentType.SEMI_AUTOMATIC);
        assessed.setCompletionDate(ZonedDateTime.now().minusHours(1));
        Result runningBuild = result(2L, AssessmentType.AUTOMATIC);
        Submission submission = submissionWith(assessed, runningBuild);

        assertThat(submission.getLatestGradingResult()).as("the running build has no completion date yet").isSameAs(assessed);
        runningBuild.setCompletionDate(ZonedDateTime.now());
        assertThat(submission.getLatestGradingResult()).as("the finished build replaces the assessment").isSameAs(runningBuild);
    }

    @Test
    void latestGradingResultReturnsNullWhenOnlyAthenaRequestsExist() {
        Result pending = result(1L, AssessmentType.AUTOMATIC_ATHENA);
        Submission submission = submissionWith(pending);

        assertThat(submission.getLatestGradingResult()).isNull();
        pending.setSuccessful(false);
        assertThat(submission.getLatestGradingResult()).isNull();
        pending.setSuccessful(true);
        assertThat(submission.getLatestGradingResult()).isNull();
    }

    @Test
    void successfulTextAthenaAssessmentRemainsGradeRelevant() {
        Result athena = result(1L, AssessmentType.AUTOMATIC_ATHENA);
        Submission submission = new TextSubmission();
        submission.addResult(athena);
        assertThat(submission.getLatestGradingResult()).isNull();
        assertThat(submission.getLatestCompletedResult()).isNull();
        athena.setSuccessful(false);
        assertThat(submission.getLatestGradingResult()).isNull();
        assertThat(submission.getLatestCompletedResult()).isNull();
        athena.setSuccessful(true);
        assertThat(submission.getLatestGradingResult()).isSameAs(athena);
        assertThat(submission.getLatestCompletedResult()).isNull();

        athena.setCompletionDate(ZonedDateTime.parse("2026-01-01T12:00:00Z"));
        assertThat(submission.getLatestCompletedResult()).isSameAs(athena);
    }

    private static Result result(long id, AssessmentType assessmentType) {
        Result result = new Result();
        result.setId(id);
        result.setAssessmentType(assessmentType);
        return result;
    }

    private static Submission submissionWith(Result... results) {
        Submission submission = new ProgrammingSubmission();
        submission.setResults(new HashSet<>(Arrays.asList(results)));
        return submission;
    }

    @Test
    void latestManualResultSkipsANewerAthenaResult() {
        Result manual = result(1L, AssessmentType.MANUAL);
        Result athena = result(2L, AssessmentType.AUTOMATIC_ATHENA);
        Submission submission = submissionWith(manual, athena);

        assertThat(submission.getLatestResult()).as("resolving by id returns the Athena result").isEqualTo(athena);
        assertThat(submission.getLatestManualResult()).as("the newest correction round is the manual result").isEqualTo(manual);
    }

    @Test
    void latestManualResultReturnsTheNewestCorrectionRound() {
        Result firstRound = result(1L, AssessmentType.MANUAL);
        Result secondRound = result(2L, AssessmentType.SEMI_AUTOMATIC);
        Submission submission = submissionWith(firstRound, secondRound);

        assertThat(submission.getLatestManualResult()).isEqualTo(secondRound);
        assertThat(submission.getFirstManualResult()).isEqualTo(firstRound);
    }

    @Test
    void manualResultAccessorsReturnNullWhenOnlyAutomaticResultsExist() {
        Submission submission = submissionWith(result(1L, AssessmentType.AUTOMATIC), result(2L, AssessmentType.AUTOMATIC_ATHENA));

        // Both used to be reachable with a non-empty result list; getFirstManualResult() then threw instead of returning null.
        assertThat(submission.getLatestManualResult()).isNull();
        assertThat(submission.getFirstManualResult()).isNull();
    }

    @Test
    void manualResultAccessorsReturnNullWithoutResults() {
        Submission submission = submissionWith();

        assertThat(submission.getLatestManualResult()).isNull();
        assertThat(submission.getFirstManualResult()).isNull();
    }

    @Test
    void addResultAssignsTheRoundAfterTheHighestExistingOne() {
        // The result of the first round was deleted, so the submission holds only the second round. A new result must
        // not be handed round 1 again, which counting the results would do.
        Result secondRound = result(2L, AssessmentType.MANUAL);
        secondRound.setCorrectionRound(1);
        Submission submission = submissionWith(secondRound);

        Result added = result(3L, AssessmentType.MANUAL);
        submission.addResult(added);

        assertThat(added.getCorrectionRound()).isEqualTo(2);
        assertThat(submission.getResultForCorrectionRound(1)).isEqualTo(secondRound);
        assertThat(submission.getResultForCorrectionRound(2)).isEqualTo(added);
    }

    @Test
    void addResultAssignsRoundZeroWhenNoCorrectionRoundResultExists() {
        Submission submission = submissionWith(result(1L, AssessmentType.AUTOMATIC), result(2L, AssessmentType.AUTOMATIC_ATHENA));

        Result added = result(3L, AssessmentType.MANUAL);
        submission.addResult(added);

        assertThat(added.getCorrectionRound()).isZero();
    }

    @Test
    void addResultKeepsTheRoundTheCallerSet() {
        Result firstRound = result(1L, AssessmentType.MANUAL);
        firstRound.setCorrectionRound(0);
        Submission submission = submissionWith(firstRound);

        Result added = result(2L, AssessmentType.MANUAL);
        added.setCorrectionRound(5);
        submission.addResult(added);

        assertThat(added.getCorrectionRound()).isEqualTo(5);
    }

    @Test
    void addResultLeavesAutomaticResultsWithoutARound() {
        Result firstRound = result(1L, AssessmentType.MANUAL);
        firstRound.setCorrectionRound(0);
        Submission submission = submissionWith(firstRound);

        Result automatic = result(2L, AssessmentType.AUTOMATIC);
        submission.addResult(automatic);

        assertThat(automatic.getCorrectionRound()).isNull();
    }

    @Test
    void manualResultAccessorsToleratePlaceholdersLeftByDeletedResults() {
        Result manual = result(2L, AssessmentType.MANUAL);
        Submission submission = new ProgrammingSubmission();
        // The results are defensively null tolerant, so a null among them must not break the accessors.
        submission.setResults(new HashSet<>());
        submission.getResults().add(null);
        submission.getResults().add(manual);

        assertThat(submission.getLatestManualResult()).isEqualTo(manual);
        assertThat(submission.getFirstManualResult()).isEqualTo(manual);
    }
}
