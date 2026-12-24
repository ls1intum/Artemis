package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.exception.LockedAlertException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Submission;

/**
 * Spring Data JPA repository that creates and claims manual correction-round results under the submission lock.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ManualResultCreationRepository extends ArtemisJpaRepository<Result, Long> {

    /**
     * Takes the row lock of the submission to serialize manual result creation and claims.
     * Only meaningful within the transaction that reads and writes the round's result.
     *
     * @param submissionId the id of the submission to lock
     * @return the id of the locked submission, empty if it does not exist
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s.id
            FROM Submission s
            WHERE s.id = :submissionId
            """)
    Optional<Long> lockSubmissionForManualResultCreation(@Param("submissionId") long submissionId);

    /**
     * Checks if a result of the given submission holds the given correction round, with the definition of {@link Submission#getManualResults()}: every result that is
     * neither automatic nor Athena-based counts, including one whose assessment type is not set yet: an empty result is stored before its type is set.
     *
     * @param submissionId    the id of the submission to check
     * @param correctionRound the correction round to check
     * @return true if a result that is not automatic holds the correction round
     */
    @Query("""
            SELECT COUNT(r) > 0
            FROM Result r
            WHERE r.submission.id = :submissionId
                AND r.correctionRound = :correctionRound
                AND (r.assessmentType IS NULL
                    OR r.assessmentType NOT IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC,
                        de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA))
            """)
    boolean existsNonAutomaticResultForCorrectionRound(@Param("submissionId") long submissionId, @Param("correctionRound") int correctionRound);

    /**
     * Saves a new manual result of a correction round unless the submission already has a manual result of that round, also when another tutor creates one at the very
     * same time.
     * <p>
     * Tutors who open the same submission at the same time queue up on the lock of the submission. The first one saves its result and commits, the others then check in a
     * new snapshot that contains it and save nothing. The lock is taken first, so on MySQL (REPEATABLE READ) the snapshot of the check is only established once the lock is
     * held. It is held only for the check and the insert, which happen once per submission and correction round.
     *
     * @param submissionId    the id of the submission the result belongs to
     * @param correctionRound the correction round of the result
     * @param newResult       the result to save, not persisted yet
     * @return the saved result, empty if a result of the submission that is not automatic already holds the correction round
     */
    @Transactional // ok because the lock only makes the check and the insert atomic if both are one transaction
    default Optional<Result> saveManualResultIfCorrectionRoundIsFree(long submissionId, int correctionRound, Result newResult) {
        return saveManualResultUnderSubmissionLock(submissionId, correctionRound, newResult);
    }

    private Optional<Result> saveManualResultUnderSubmissionLock(long submissionId, int correctionRound, Result newResult) {
        lockSubmissionForManualResultCreation(submissionId);
        if (existsNonAutomaticResultForCorrectionRound(submissionId, correctionRound)) {
            return Optional.empty();
        }
        return Optional.of(save(newResult));
    }

    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.assessor
                LEFT JOIN FETCH r.assessmentNote
            WHERE r.id = :resultId
                AND r.submission.id = :submissionId
            """)
    Optional<Result> findResultForAssessmentClaim(@Param("submissionId") long submissionId, @Param("resultId") long resultId);

    /**
     * Reloads an existing result under the submission lock and assigns the requester if the result is unassigned.
     *
     * @param submissionId            the submission to lock
     * @param resultId                the result selected for the requested round
     * @param requester               the user opening the assessment
     * @param mayOpenOtherDrafts      whether the requester may open another assessor's draft
     * @param preserveCompletedResult whether a completed result must be returned without modifications
     * @return the result, or empty if it has been deleted in the meantime
     * @throws LockedAlertException if the result is an unfinished draft of another assessor and the requester may not open it
     */
    @Transactional
    default Optional<Result> claimExistingManualResult(long submissionId, long resultId, User requester, boolean mayOpenOtherDrafts, boolean preserveCompletedResult) {
        lockSubmissionForManualResultCreation(submissionId);
        return findResultForAssessmentClaim(submissionId, resultId).map(result -> {
            if (preserveCompletedResult && result.getCompletionDate() != null) {
                return result;
            }
            User assessor = result.getAssessor();
            if (assessor != null && !mayOpenOtherDrafts && result.getCompletionDate() == null && !assessor.getId().equals(requester.getId())) {
                throw new LockedAlertException("This submission is being assessed by another tutor", "submission", "alreadyAssessed");
            }
            if (assessor == null) {
                result.setAssessor(requester);
            }
            result.setAssessmentType(AssessmentType.MANUAL);
            return result;
        });
    }

    /**
     * Marks the submission as submitted for the assessment dashboard and saves the exam result with its feedback if the correction round is free.
     *
     * @param submissionId    the id of the submission to assess
     * @param correctionRound the correction round of the result
     * @param newResult       the result with its feedback, not persisted yet
     * @return the saved result, empty if a result already holds the correction round
     */
    @Transactional
    default Optional<Result> saveExamResultIfCorrectionRoundIsFree(long submissionId, int correctionRound, Result newResult) {
        var savedResult = saveManualResultUnderSubmissionLock(submissionId, correctionRound, newResult);
        markExamSubmissionSubmitted(submissionId);
        return savedResult;
    }

    /**
     * Marks the submission as submitted without merging a potentially stale collection of results.
     *
     * @param submissionId the id of the submission to mark as submitted
     */
    @Modifying
    @Query("""
            UPDATE Submission s
            SET s.submitted = TRUE
            WHERE s.id = :submissionId
                AND (s.submitted = FALSE OR s.submitted IS NULL)
            """)
    void markExamSubmissionSubmitted(@Param("submissionId") long submissionId);
}
