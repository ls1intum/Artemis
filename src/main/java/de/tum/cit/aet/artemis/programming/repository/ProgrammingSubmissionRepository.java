package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.dto.BuildResultSubmissionDTO;
import de.tum.cit.aet.artemis.programming.dto.ParticipationCommitHashDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingResultRowDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionCommitHashDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionIdAndSubmissionDateDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionRowDTO;

/**
 * Spring Data JPA repository for the ProgrammingSubmission entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ProgrammingSubmissionRepository extends ArtemisJpaRepository<ProgrammingSubmission, Long> {

    record BuildStatus(Long id, Boolean submitted, SubmissionType type, ZonedDateTime submissionDate, String commitHash, boolean buildFailed, boolean pending) {
    }

    // Decide whether the latest submission is pending, never return an older unfinished build.
    @Query("""
            SELECT s.id, COALESCE(s.submitted, FALSE), s.type, s.submissionDate, s.commitHash, s.buildFailed,
                (r.id IS NULL OR (r.assessmentType IS NOT NULL AND r.assessmentType = AUTOMATIC AND r.completionDate IS NULL))
            FROM ProgrammingSubmission s
                JOIN s.participation p
                LEFT JOIN p.exercise e
                LEFT JOIN s.results r ON r.id = (SELECT MAX(last.id) FROM Result last WHERE last.submission = s)
            WHERE p.id = :participationId AND (:graded = FALSE OR (e.id IS NOT NULL AND
                (s.type IN (INSTRUCTOR, TEST) OR e.dueDate IS NULL OR s.submissionDate <= e.dueDate)))
            ORDER BY s.submissionDate DESC
            LIMIT 1
            """)
    Optional<BuildStatus> findLatestBuildStatus(long participationId, boolean graded);

    @Query("""
            SELECT s
            FROM ProgrammingSubmission s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
                LEFT JOIN FETCH s.participation p
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
            WHERE p.id = :participationId
                AND s.commitHash = :commitHash
            ORDER BY s.id DESC
            """)
    List<ProgrammingSubmission> findByParticipationIdAndCommitHashOrderByIdDescWithFeedbacksAndTeamStudents(@Param("participationId") long participationId,
            @Param("commitHash") String commitHash);

    default ProgrammingSubmission findFirstByParticipationIdAndCommitHashOrderByIdDescWithFeedbacksAndTeamStudents(long participationId, String commitHash) {
        return findByParticipationIdAndCommitHashOrderByIdDescWithFeedbacksAndTeamStudents(participationId, commitHash).stream().findFirst().orElse(null);
    }

    /**
     * Whether a submission for this participation and commit already exists.
     * <p>
     * Prefer this over loading the submission where only its existence matters: the loader above fetches the submission
     * together with its participation, team and the team's students, which is a lot of rows to answer a yes or no on a
     * path that runs on every push.
     *
     * @param participationId the id of the participation
     * @param commitHash      the commit hash of the submission
     * @return true if such a submission already exists
     */
    boolean existsByParticipationIdAndCommitHash(long participationId, String commitHash);

    @Query(value = """
            SELECT new de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionIdAndSubmissionDateDTO(ps.id, ps.submissionDate)
            FROM ProgrammingSubmission ps
            WHERE ps.participation.id = :participationId
            ORDER BY ps.submissionDate DESC
            """)
    List<ProgrammingSubmissionIdAndSubmissionDateDTO> findFirstIdByParticipationIdOrderBySubmissionDateDesc(@Param("participationId") long participationId, Pageable pageable);

    /**
     * The commit hashes of the submissions of a participation that were submitted not later than the given date, latest first.
     *
     * @param participationId the participation the submissions belong to
     * @param date            the latest submission date to consider
     * @param limit           the maximum number of rows
     * @return the commit hashes, latest submission first
     */
    @Query("""
            SELECT ps.commitHash
            FROM ProgrammingSubmission ps
            WHERE ps.participation.id = :participationId
                AND ps.commitHash IS NOT NULL
                AND ps.submissionDate <= :date
            ORDER BY ps.submissionDate DESC, ps.id DESC
            """)
    List<String> findCommitHashesSubmittedUntil(@Param("participationId") long participationId, @Param("date") ZonedDateTime date, Pageable limit);

    @EntityGraph(type = LOAD, attributePaths = { "results" })
    Optional<ProgrammingSubmission> findProgrammingSubmissionWithResultsById(long programmingSubmissionId);

    @Query("""
            SELECT submission.participation.exercise.id
            FROM ProgrammingSubmission submission
            WHERE submission.id = :submissionId
            """)
    Optional<Long> findExerciseIdBySubmissionId(@Param("submissionId") long submissionId);

    @Query("""
            SELECT submission.participation.id
            FROM ProgrammingSubmission submission
            WHERE submission.id = :submissionId
            """)
    Optional<Long> findParticipationIdById(@Param("submissionId") long submissionId);

    /**
     * Reads the id of the submission's newest result straight from the database, deliberately not from an in-memory collection: a submission loaded by result id carries only
     * that one result, which would make any "is this the newest result" check trivially true.
     *
     * @param submissionId the programming submission to read the newest result of
     * @return the newest result's id, or {@link Optional#empty()} if the submission has no result
     */
    @Query("""
            SELECT MAX(result.id)
            FROM ProgrammingSubmission submission
                JOIN submission.results result
            WHERE submission.id = :submissionId
            """)
    Optional<Long> findLatestResultIdBySubmissionId(@Param("submissionId") long submissionId);

    @Query("""
            SELECT submission.id
            FROM ProgrammingSubmission submission
            WHERE submission.id IN :submissionIds
            """)
    Set<Long> findExistingIds(@Param("submissionIds") Set<Long> submissionIds);

    /**
     * Returns what the grading code reads off the submission a build result belongs to, together with its newest result.
     * <p>
     * Deliberately a projection rather than the submission itself: a submission eagerly resolves its participation, that
     * its exercise, and that its course, so loading one ships the exercise's problem statement and the course's code of
     * conduct for every build. See {@link BuildResultSubmissionDTO}.
     *
     * @param submissionId the submission the build result belongs to
     * @return what grading reads off that submission, or empty if it no longer exists
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.BuildResultSubmissionDTO(
                submission.id, submission.buildFailed, submission.commitHash, submission.type, submission.submissionDate,
                submission.submitted, latestResult.id, latestResult.assessmentType, latestResult.completionDate, latestResult.correctionRound)
            FROM ProgrammingSubmission submission
                LEFT JOIN submission.results latestResult
                    ON latestResult.id = (SELECT MAX(otherResult.id)
                                          FROM submission.results otherResult)
            WHERE submission.id = :submissionId
            """)
    Optional<BuildResultSubmissionDTO> findBuildResultSubmissionById(@Param("submissionId") long submissionId);

    /**
     * Records whether the build of a submission failed.
     * <p>
     * Deliberately a modifying query. This is one boolean on a row that already exists, and it used to be written by
     * saving the whole submission, which for a detached submission means a select of the submission together with its
     * participation, exercise and course, because those are eager associations. That select carried the exercise's
     * problem statement and the course's code of conduct for every build.
     *
     * @param submissionId the submission whose build outcome should be recorded
     * @param buildFailed  whether the build failed
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ProgrammingSubmission submission
            SET submission.buildFailed = :buildFailed
            WHERE submission.id = :submissionId
                AND submission.buildFailed <> :buildFailed
            """)
    void updateBuildFailed(@Param("submissionId") long submissionId, @Param("buildFailed") boolean buildFailed);

    /**
     * Returns what is needed to decide which submission of the participation a build result belongs to.
     * <p>
     * Deliberately a projection rather than the submissions themselves. A submission eagerly resolves its
     * participation, the participation its exercise, and the exercise its course, so loading every submission of a
     * participation in order to compare commit hashes made the database ship the problem statement, the grading
     * instructions and the course's code of conduct once per push the student ever made. See
     * {@link ProgrammingSubmissionCommitHashDTO}.
     *
     * @param participationId the participation whose submissions should be considered
     * @return the commit hash of every submission of the participation, with what is needed to order them
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionCommitHashDTO(s.id, s.type, s.commitHash, s.submissionDate)
            FROM ProgrammingSubmission s
            WHERE s.participation.id = :participationId
            """)
    List<ProgrammingSubmissionCommitHashDTO> findCommitHashesByParticipationId(@Param("participationId") long participationId);

    /**
     * Test pushes create TEST submissions on the solution participation. Only reject a known tests revision
     * when the latest TEST submission refers to another commit. Solution-only pushes do not supersede it.
     *
     * @param exerciseId      the programming exercise
     * @param testsCommitHash the tests revision reported by the build, if available
     * @return whether the build uses a superseded tests revision
     */
    @Query("""
            SELECT COUNT(s) > 0
            FROM ProgrammingSubmission s
                JOIN SolutionProgrammingExerciseParticipation p ON p.id = s.participation.id
            WHERE p.exercise.id = :exerciseId AND s.type = de.tum.cit.aet.artemis.exercise.domain.SubmissionType.TEST
                AND s.commitHash = :testsCommitHash
                AND s.commitHash <> (
                    SELECT latest.commitHash
                    FROM ProgrammingSubmission latest
                    WHERE latest.participation = s.participation AND latest.type = s.type
                    ORDER BY latest.submissionDate DESC, latest.id DESC
                    LIMIT 1
                )
            """)
    boolean isSupersededTestCommit(@Param("exerciseId") long exerciseId, @Param("testsCommitHash") @Nullable String testsCommitHash);

    /**
     * Returns the distinct commit hashes of the manual submissions of the participation that already have a result.
     * <p>
     * This is what a submission policy counts. Counting it by loading every submission with its results was expensive
     * for the same reason as above, and the count needs nothing but the hashes. Selecting them distinct keeps the
     * previous behaviour exactly, including that submissions without a commit hash collapse into a single value.
     *
     * @param participationId the participation whose submissions should be counted
     * @return the distinct commit hashes of the participation's manual submissions that have a result
     */
    @Query("""
            SELECT DISTINCT s.commitHash
            FROM ProgrammingSubmission s
            WHERE s.participation.id = :participationId
                AND s.type = de.tum.cit.aet.artemis.exercise.domain.SubmissionType.MANUAL
                AND EXISTS (SELECT r.id
                            FROM s.results r)
            """)
    List<String> findDistinctManualCommitHashesWithResultByParticipationId(@Param("participationId") long participationId);

    /**
     * Finds the first programming submission by participation ID, including its results, ordered by submission date in descending order. To avoid in-memory paging by retrieving
     * the first submission directly from the database.
     *
     * @param programmingSubmissionId the ID of the participation to find the submission for
     * @return an {@code Optional} containing the first {@code ProgrammingSubmission} with results, ordered by submission date in descending order,
     *         or an empty {@code Optional} if no submission is found
     */
    default Optional<ProgrammingSubmission> findFirstByParticipationIdWithResultsOrderBySubmissionDateDesc(long programmingSubmissionId) {
        Pageable pageable = PageRequest.of(0, 1); // fetch the first row
        // probably is not the prettiest variant, but we need a way to fetch the first row only, as sql limit does not work with JPQL, as the latter is SQL agnostic
        List<ProgrammingSubmissionIdAndSubmissionDateDTO> result = findFirstIdByParticipationIdOrderBySubmissionDateDesc(programmingSubmissionId, pageable);
        if (result.isEmpty()) {
            return Optional.empty();
        }
        long submissionId = result.getFirst().programmingSubmissionId();
        return findProgrammingSubmissionWithResultsById(submissionId);
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionIdAndSubmissionDateDTO(s.id, s.submissionDate)
            FROM ProgrammingSubmission s
                JOIN s.participation p
                JOIN p.exercise e
            WHERE p.id = :participationId
                AND (s.type = de.tum.cit.aet.artemis.exercise.domain.SubmissionType.INSTRUCTOR
                    OR s.type = de.tum.cit.aet.artemis.exercise.domain.SubmissionType.TEST
                    OR e.dueDate IS NULL
                    OR s.submissionDate <= e.dueDate)
            ORDER BY s.submissionDate DESC
            """)
    List<ProgrammingSubmissionIdAndSubmissionDateDTO> findSubmissionIdsAndDatesByParticipationId(@Param("participationId") long participationId, Pageable pageable);

    @EntityGraph(type = LOAD, attributePaths = { "results" })
    List<ProgrammingSubmission> findSubmissionsWithResultsByIdIn(List<Long> ids);

    record ParticipationBuild(long participationId, Long submissionId, String commitHash, ZonedDateTime submissionDate, boolean pending) {
    }

    // Keep participations without a submission so the client can subscribe to their first build.
    // A delayed submission may have a newer ID but an older submission date.
    @Query("""
            SELECT p.id, s.id, s.commitHash, s.submissionDate,
                (s.id IS NOT NULL AND (r.id IS NULL OR (r.assessmentType IS NOT NULL AND r.assessmentType = AUTOMATIC AND r.completionDate IS NULL)))
            FROM ProgrammingExerciseStudentParticipation p
                LEFT JOIN ProgrammingSubmission s ON s.id = (
                    SELECT candidate.id FROM ProgrammingSubmission candidate
                    WHERE candidate.participation = p
                    ORDER BY candidate.submissionDate DESC, candidate.id DESC
                    LIMIT 1
                )
                LEFT JOIN s.results r ON r.id = (SELECT MAX(last.id) FROM Result last WHERE last.submission = s)
            WHERE p.exercise.id = :exerciseId
            """)
    List<ParticipationBuild> findLatestBuildsByExerciseId(long exerciseId);

    /**
     * Provide a list of graded submissions. To be graded a submission must:
     * - be of type 'INSTRUCTOR' or 'TEST'
     * - have a submission date before the exercise due date
     * - or related to an exercise without a due date
     *
     * @param participationId to which the submissions belong.
     * @param pageable        Pageable
     * @return ProgrammingSubmission list (can be empty!)
     */
    default List<ProgrammingSubmission> findGradedByParticipationIdWithResultsOrderBySubmissionDateDesc(long participationId, Pageable pageable) {
        var ids = findSubmissionIdsAndDatesByParticipationId(participationId, pageable).stream().map(ProgrammingSubmissionIdAndSubmissionDateDTO::programmingSubmissionId).toList();

        if (ids.isEmpty()) {
            return List.of();
        }

        return findSubmissionsWithResultsByIdIn(ids);
    }

    @EntityGraph(type = LOAD, attributePaths = "results.feedbacks")
    Optional<ProgrammingSubmission> findWithEagerResultsAndFeedbacksById(long submissionId);

    @EntityGraph(type = LOAD, attributePaths = { "results", "results.feedbacks", "results.feedbacks.longFeedbackText", "buildLogEntries", "participation.exercise" })
    Optional<ProgrammingSubmission> findWithEagerResultsAndFeedbacksAndBuildLogsById(long submissionId);

    @EntityGraph(type = LOAD, attributePaths = { "results", "results.feedbacks", "results.assessor" })
    Optional<ProgrammingSubmission> findWithEagerResultsFeedbacksAssessorById(long submissionId);

    @EntityGraph(type = LOAD, attributePaths = { "results", "results.feedbacks", "results.assessor", "results.assessmentNote" })
    Optional<ProgrammingSubmission> findWithEagerResultsFeedbacksAssessorAndAssessmentNoteById(long submissionId);

    @EntityGraph(type = LOAD, attributePaths = { "buildLogEntries" })
    Optional<ProgrammingSubmission> findWithEagerBuildLogEntriesById(long submissionId);

    /** What reading the build logs of a result needs to know about its submission. */
    record SubmissionOfResult(long id, long participationId, long exerciseId, boolean buildFailed) {
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository$SubmissionOfResult(s.id, p.id, p.exercise.id, s.buildFailed)
            FROM ProgrammingSubmission s
                JOIN s.results r
                JOIN s.participation p
            WHERE r.id = :resultId
            """)
    Optional<SubmissionOfResult> findSubmissionOfResult(@Param("resultId") long resultId);

    /**
     * Get the programming submission with the given id from the database. The submission is loaded together with exercise it belongs to, its result, the feedback of the result and
     * the assessor of the result. Throws an EntityNotFoundException if no submission could be found for the given id.
     *
     * @param submissionId the id of the submission that should be loaded from the database
     * @return the programming submission with the given id
     */
    @NonNull
    default ProgrammingSubmission findByIdWithResultsFeedbacksAssessor(long submissionId) {
        return getValueElseThrow(findWithEagerResultsFeedbacksAssessorById(submissionId), submissionId);
    }

    /**
     * Get the programming submission with the given id from the database. In addition to {@link #findByIdWithResultsFeedbacksAssessor(long)}, the assessment note of every result
     * is loaded, because the note is lazy and an assessor who reopens a draft has to get it back. Throws an EntityNotFoundException if no submission could be found.
     *
     * @param submissionId the id of the submission that should be loaded from the database
     * @return the programming submission with the given id
     */
    @NonNull
    default ProgrammingSubmission findByIdWithResultsFeedbacksAssessorAndAssessmentNote(long submissionId) {
        return getValueElseThrow(findWithEagerResultsFeedbacksAssessorAndAssessmentNoteById(submissionId), submissionId);
    }

    /**
     * <b>⚠️ ATTENTION: This query is expensive and should be only used in a scheduled job to avoid performance issues in the application.</b>
     * <br>
     * Find programming submissions where the latest submission per participation is older than the given start time but not older than the given end time
     * and does NOT have any results. Used for retriggering builds for submissions that did not get a result due to some hiccup in the CI system.
     * <br>
     * This query ensures that either the latest submission for a participation is returned (if it meets all criteria),
     * or no submission is returned for that participation at all. It does NOT return older submissions even if they are in the time range.
     *
     * @param startTime the earliest time to consider (oldest submissions)
     * @param endTime   the latest time to consider (newest submissions)
     * @param pageable  pagination information for slice-based retrieval
     * @return a slice of absolute latest programming submissions per participation without results in the given time range
     */
    @Query("""
            SELECT s
            FROM ProgrammingSubmission s
            WHERE s.submissionDate >= :startTime
                AND s.submissionDate <= :endTime
                AND s.results IS EMPTY
                AND s.submissionDate = (
                    SELECT MAX(s2.submissionDate)
                    FROM ProgrammingSubmission s2
                    WHERE s2.participation.id = s.participation.id
                )
            """)
    Slice<ProgrammingSubmission> findLatestProgrammingSubmissionsWithoutResultsInTimeRange(@Param("startTime") ZonedDateTime startTime, @Param("endTime") ZonedDateTime endTime,
            Pageable pageable);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ParticipationCommitHashDTO(s.participation.id, s.commitHash)
            FROM ProgrammingSubmission s
            WHERE s.participation.id IN :loadedParticipationIds
                AND s.submissionDate = (
                    SELECT MAX(s2.submissionDate)
                    FROM ProgrammingSubmission s2
                    WHERE s2.participation.id = s.participation.id
                        AND (COALESCE(:filterLateSubmissionsIndividualDueDate, s2.participation.individualDueDate, :exerciseDueDate) IS NULL
                             OR s2.submissionDate <= COALESCE(:filterLateSubmissionsIndividualDueDate, s2.participation.individualDueDate, :exerciseDueDate))
                )
            """)
    Set<ParticipationCommitHashDTO> findLatestValidCommitHashForParticipations(@Param("loadedParticipationIds") Set<Long> loadedParticipationIds,
            @Param("filterLateSubmissionsIndividualDueDate") ZonedDateTime filterLateSubmissionsIndividualDueDate, @Param("exerciseDueDate") ZonedDateTime exerciseDueDate);

    /**
     * Checks whether a build of a commit has finished for a participation, whatever was built after it.
     *
     * @param participationId the participation, e.g. the template or solution participation of an exercise
     * @param commitHash      the commit, e.g. one of the tests repository that started the build
     * @return whether a submission of the participation for the commit has a result
     */
    @Query("""
            SELECT COUNT(r) > 0
            FROM ProgrammingSubmission ps
                JOIN ps.results r
            WHERE ps.participation.id = :participationId AND ps.commitHash = :commitHash
            """)
    boolean existsResultForParticipationAndCommitHash(@Param("participationId") long participationId, @Param("commitHash") String commitHash);

    /**
     * Checks whether a successful TEST build result newer than the pre-trigger baseline exists.
     *
     * @param participationId        the solution participation id
     * @param testsCommitHash        the tests commit hash
     * @param baselineLatestResultId the latest result id observed before triggering the build, or null
     * @return true if a newer matching successful TEST result exists
     */
    @Query("""
            SELECT COUNT(r) > 0
            FROM ProgrammingSubmission ps
                JOIN ps.results r
            WHERE ps.participation.id = :participationId AND ps.type = de.tum.cit.aet.artemis.exercise.domain.SubmissionType.TEST
                AND ps.commitHash = :testsCommitHash AND r.successful = TRUE
                AND (:baselineLatestResultId IS NULL OR r.id > :baselineLatestResultId)
            """)
    boolean existsNewerSuccessfulTestResultForParticipationAndCommitHash(@Param("participationId") long participationId, @Param("testsCommitHash") String testsCommitHash,
            @Param("baselineLatestResultId") Long baselineLatestResultId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionCommitHashDTO(s.id, s.type, s.commitHash, s.submissionDate)
            FROM ProgrammingSubmission s
            WHERE s.participation.id = :participationId
                AND s.commitHash IS NOT NULL
            ORDER BY s.submissionDate ASC, s.id ASC
            """)
    List<ProgrammingSubmissionCommitHashDTO> findByParticipationIdOrderBySubmissionDateAsc(@Param("participationId") long participationId);

    /** The start of the queries that select submissions {@code s} as rows. */
    String SELECT_SUBMISSION_ROWS = """
            SELECT new de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionRowDTO(
                s.participation.id, s.id, s.type, s.submitted, s.submissionDate, s.commitHash, s.buildFailed)
            FROM ProgrammingSubmission s
            """;

    /**
     * Selects all submissions of some participations.
     *
     * @param participationIds the ids of the participations
     * @return the submissions, oldest first
     */
    @Query(SELECT_SUBMISSION_ROWS + """
            WHERE s.participation.id IN :participationIds
            ORDER BY s.id
            """)
    List<ProgrammingSubmissionRowDTO> findRowsByParticipationIds(@Param("participationIds") Collection<Long> participationIds);

    /**
     * Selects the latest submission of each of some participations.
     *
     * @param participationIds the ids of the participations
     * @return one submission for every participation that has any
     */
    @Query(SELECT_SUBMISSION_ROWS + """
            WHERE s.participation.id IN :participationIds
                AND s.id = (SELECT MAX(latest.id) FROM Submission latest WHERE latest.participation.id = s.participation.id)
            """)
    List<ProgrammingSubmissionRowDTO> findLatestRowsByParticipationIds(@Param("participationIds") Collection<Long> participationIds);

    /**
     * Selects all results of the submissions of some participations.
     *
     * @param participationIds the ids of the participations
     * @return the results, oldest first
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ProgrammingResultRowDTO(
                s.id, r.id, r.completionDate, r.successful, r.score, r.rated, r.assessmentType, r.correctionRound, r.hasComplaint, r.testCaseCount, r.passedTestCaseCount,
                r.codeIssueCount)
            FROM ProgrammingSubmission s
                JOIN s.results r
            WHERE s.participation.id IN :participationIds
            ORDER BY r.id
            """)
    List<ProgrammingResultRowDTO> findResultRowsByParticipationIds(@Param("participationIds") Collection<Long> participationIds);
}
