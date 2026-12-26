package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static java.util.Arrays.asList;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ScoreDistributionDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.CorrectionRoundCountDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.ExerciseMapEntryDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.OwnExerciseScoreDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.PeerExerciseAverageDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.StudentScoreAverageDTO;
import de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardAssessmentsDTO;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.dto.DueDateStat;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.CorrectionRoundResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseScoresAggregatedInformation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;

/**
 * Spring Data JPA repository for the Result entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ResultRepository extends ArtemisJpaRepository<Result, Long> {

    /**
     * Aggregate one eligible result per participant. Apply the rating filter before ranking so that practice
     * attempts never hide an earlier rated score. Teams count once, independently of their size.
     *
     * @param exerciseIds exercises to summarize
     * @param ratedOnly   whether to ignore practice attempts
     * @return one summary per exercise with scores
     */
    @Query("""
            SELECT ranked.exerciseId, AVG(ranked.score), MAX(ranked.score), COUNT(*)
            FROM (
                SELECT e.id AS exerciseId, p.student.id AS studentId, p.team.id AS teamId, r.score AS score,
                    CAST(ROW_NUMBER() OVER (PARTITION BY e.id, p.student.id, p.team.id ORDER BY p.id DESC, s.id DESC, r.id DESC) AS long) AS positionInHistory
                FROM StudentParticipation p
                    JOIN p.exercise e
                    JOIN p.submissions s
                    JOIN s.results r
                WHERE e.id IN :exerciseIds AND ((e.mode = TEAM AND p.team.id IS NOT NULL) OR (e.mode <> TEAM AND p.student.id IS NOT NULL))
                    AND r.score IS NOT NULL AND r.completionDate IS NOT NULL AND (:ratedOnly = FALSE OR r.rated = TRUE)
                    AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE))
            ) ranked
            WHERE ranked.positionInHistory = 1
            GROUP BY ranked.exerciseId
            """)
    List<ExerciseScoresAggregatedInformation> findExerciseScoreSummaries(@Param("exerciseIds") Set<Long> exerciseIds, @Param("ratedOnly") boolean ratedOnly);

    /**
     * Weight each exercise by its number of rated participants.
     *
     * @param exerciseIds exercises to include
     * @return the weighted mean in percent, or zero when no rated results exist
     */
    default double findAvgRatedScore(Set<Long> exerciseIds) {
        if (exerciseIds.isEmpty()) {
            return 0;
        }
        var rows = findExerciseScoreSummaries(exerciseIds, true);
        long count = rows.stream().mapToLong(ExerciseScoresAggregatedInformation::count).sum();
        return count == 0 ? 0 : rows.stream().mapToDouble(row -> row.averageScoreAchieved() * row.count()).sum() / count;
    }

    record EarnedScore(long exerciseId, long userId, double score) {
    }

    /**
     * For course exercises, pick one result per participation before comparing scores, so a lower regrade
     * can replace an older score. Expand teams before taking each learner's best rated score per exercise.
     * For exams, rank all attempts together to keep the latest rated attempt. Learners with only practice
     * work still take part in the presentation calculation with zero rated points.
     *
     * @param exerciseIds exercises contributing to the total
     * @return the rated percentage for each learner and exercise
     */
    @Query("""
            SELECT ranked.exerciseId, COALESCE(ranked.studentId, teammate.id), COALESCE(MAX(ranked.score), 0.0)
            FROM (
                SELECT e.id AS exerciseId, p.student.id AS studentId, p.team.id AS teamId, CASE WHEN r.rated = TRUE THEN r.score ELSE NULL END AS score,
                    CAST(ROW_NUMBER() OVER (
                        PARTITION BY e.id, p.team.id, CASE WHEN e.course.id IS NOT NULL THEN p.id ELSE p.student.id END
                        ORDER BY CASE WHEN r.rated = TRUE THEN 0 ELSE 1 END, p.id DESC, s.id DESC, r.id DESC
                    ) AS long) AS positionInHistory
                FROM StudentParticipation p
                    JOIN p.exercise e
                    JOIN p.submissions s
                    JOIN s.results r
                WHERE e.id IN :exerciseIds AND ((e.mode = TEAM AND p.team.id IS NOT NULL) OR (e.mode <> TEAM AND p.student.id IS NOT NULL))
                    AND r.score IS NOT NULL AND r.completionDate IS NOT NULL
                    AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE))
            ) ranked
                LEFT JOIN Team team ON team.id = ranked.teamId
                LEFT JOIN team.students teammate
            WHERE ranked.positionInHistory = 1 AND (ranked.studentId IS NOT NULL OR teammate.id IS NOT NULL)
            GROUP BY ranked.exerciseId, COALESCE(ranked.studentId, teammate.id)
            """)
    List<EarnedScore> findEarnedScores(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Preserve the zero bucket for participants who have only unrated attempts.
     *
     * @param exerciseId exercise to summarize
     * @return the number of participants in each score bucket
     */
    @Query("""
            SELECT COUNT(*), ranked.score
            FROM (
                SELECT e.id AS exerciseId, p.student.id AS studentId, p.team.id AS teamId, CASE WHEN r.rated = TRUE THEN r.score ELSE NULL END AS score,
                    CAST(ROW_NUMBER() OVER (PARTITION BY e.id, p.student.id, p.team.id ORDER BY CASE WHEN r.rated = TRUE THEN 0 ELSE 1 END, p.id DESC, s.id DESC, r.id DESC) AS long) AS positionInHistory
                FROM StudentParticipation p
                    JOIN p.exercise e
                    JOIN p.submissions s
                    JOIN s.results r
                WHERE e.id = :exerciseId AND ((e.mode = TEAM AND p.team.id IS NOT NULL) OR (e.mode <> TEAM AND p.student.id IS NOT NULL))
                    AND r.score IS NOT NULL AND r.completionDate IS NOT NULL
                    AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE))
            ) ranked
            WHERE ranked.positionInHistory = 1
            GROUP BY ranked.score
            """)
    List<ScoreDistributionDTO> getScoreDistributionForExercise(@Param("exerciseId") long exerciseId);

    /**
     * Select each participant's latest eligible rated result before expanding team memberships.
     * Only active course students contribute to the comparison groups.
     *
     * @param courseId    course whose students are compared
     * @param exerciseIds reference exercises included in the overall score
     * @return the sum and count of assessed percentages per student
     */
    @Query("""
            SELECT student.id, SUM(ranked.score), COUNT(*)
            FROM (
                SELECT p.student.id AS studentId, p.team.id AS teamId, r.score AS score,
                    CAST(ROW_NUMBER() OVER (PARTITION BY e.id, p.student.id, p.team.id ORDER BY p.id DESC, s.id DESC, r.id DESC) AS long) AS positionInHistory
                FROM StudentParticipation p
                    JOIN p.exercise e
                    JOIN p.submissions s
                    JOIN s.results r
                WHERE e.id IN :exerciseIds AND ((e.mode = TEAM AND p.team.id IS NOT NULL) OR (e.mode <> TEAM AND p.student.id IS NOT NULL))
                    AND r.rated = TRUE AND r.score IS NOT NULL AND r.completionDate IS NOT NULL
                    AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE))
            ) ranked
                LEFT JOIN Team team ON team.id = ranked.teamId
                LEFT JOIN team.students teammate
                JOIN User student ON student.id = COALESCE(ranked.studentId, teammate.id)
                JOIN student.courseRoles role
            WHERE ranked.positionInHistory = 1 AND student.deleted = FALSE
                AND role.course.id = :courseId AND role.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
            GROUP BY student.id
            """)
    List<StudentScoreAverageDTO> findStudentAveragesForComparison(@Param("courseId") long courseId, @Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Weight team results by the number of matching peers, but count independent participations for anonymity.
     * Exclude every team of the requester, including when a teammate belongs to the selected group.
     *
     * @param exerciseIds         visible exercises
     * @param studentIds          selected peers, excluding the requester
     * @param requestingStudentId learner requesting the chart
     * @return peer average and independent participant count per exercise
     */
    @Query("""
            SELECT ranked.exerciseId, AVG(ranked.score), COUNT(DISTINCT ranked.participationId)
            FROM (
                SELECT e.id AS exerciseId, p.id AS participationId, r.score AS score,
                    CAST(ROW_NUMBER() OVER (PARTITION BY e.id, p.student.id, p.team.id, teammate.id ORDER BY p.id DESC, s.id DESC, r.id DESC) AS long) AS positionInHistory
                FROM StudentParticipation p
                    JOIN p.exercise e
                    LEFT JOIN p.team team
                    LEFT JOIN team.students teammate
                    JOIN p.submissions s
                    JOIN s.results r
                WHERE e.id IN :exerciseIds
                    AND ((e.mode <> TEAM AND p.student.id IN :studentIds) OR teammate.id IN :studentIds)
                    AND NOT EXISTS (SELECT 1 FROM Team own JOIN own.students requester WHERE own = team AND requester.id = :requestingStudentId)
                    AND r.rated = TRUE AND r.score IS NOT NULL AND r.completionDate IS NOT NULL
                    AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE))
            ) ranked
            WHERE ranked.positionInHistory = 1
            GROUP BY ranked.exerciseId
            """)
    List<PeerExerciseAverageDTO> findPeerExerciseAverages(@Param("exerciseIds") Set<Long> exerciseIds, @Param("studentIds") Set<Long> studentIds,
            @Param("requestingStudentId") long requestingStudentId);

    /**
     * Rank eligible attempts in scheduler order, filtering out unrated work first when {@code ratedOnly} is set.
     * Use separate indexed paths for the student's own participations and their teams. Individual practice
     * participations on team exercises do not count. Keep separate rows for different teams.
     *
     * @param exerciseIds exercises to consider
     * @param studentId   student whose individual and team results to read
     * @param ratedOnly   whether to exclude unrated results before selecting the latest score
     * @return the latest eligible score for each exercise and team
     */
    @Query("""
            SELECT ranked.exerciseId, ranked.score
            FROM (
                SELECT e.id AS exerciseId, r.score AS score,
                    CAST(ROW_NUMBER() OVER (PARTITION BY e.id, owned.teamId ORDER BY owned.participationId DESC, s.id DESC, r.id DESC) AS long) AS positionInHistory
                FROM (
                    SELECT p.id AS participationId, p.exercise.id AS exerciseId, p.team.id AS teamId
                    FROM StudentParticipation p
                    WHERE p.student.id = :studentId AND p.exercise.id IN :exerciseIds AND p.exercise.mode <> TEAM
                    UNION ALL
                    SELECT p.id AS participationId, p.exercise.id AS exerciseId, p.team.id AS teamId
                    FROM StudentParticipation p
                        JOIN p.team.students student
                    WHERE student.id = :studentId AND p.exercise.id IN :exerciseIds
                ) owned
                    JOIN Exercise e ON e.id = owned.exerciseId
                    JOIN Submission s ON s.participation.id = owned.participationId
                    JOIN s.results r
                WHERE r.score IS NOT NULL AND r.completionDate IS NOT NULL
                    AND (:ratedOnly = FALSE OR r.rated = TRUE)
                    AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE))
            ) ranked
            WHERE ranked.positionInHistory = 1
            """)
    List<OwnExerciseScoreDTO> findLatestScoresForStudent(@Param("exerciseIds") Set<Long> exerciseIds, @Param("studentId") long studentId, @Param("ratedOnly") boolean ratedOnly);

    /**
     * Find students affected by a competency link. An eligible result suffices, including unrated practice on
     * individual exercises. Expand team results to current members without loading the user entities.
     *
     * @param exerciseId exercise newly linked to a competency
     * @return distinct student IDs with eligible individual or team results
     */
    @Query("""
            SELECT DISTINCT COALESCE(p.student.id, teammate.id)
            FROM StudentParticipation p
                JOIN p.exercise e
                LEFT JOIN p.team t
                LEFT JOIN t.students teammate
            WHERE e.id = :exerciseId
                AND ((e.mode <> TEAM AND p.student.id IS NOT NULL) OR (e.mode = TEAM AND teammate.id IS NOT NULL))
                AND EXISTS (
                    SELECT 1 FROM Submission s JOIN s.results r
                    WHERE s.participation = p AND r.score IS NOT NULL AND r.completionDate IS NOT NULL
                        AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE))
                )
            """)
    Set<Long> findStudentIdsWithEligibleResults(@Param("exerciseId") long exerciseId);

    /**
     * Identifies the result addressed by a stored complaint response on the given submission.
     *
     * @param responseId   the complaint response being submitted
     * @param submissionId the submission the reviewer is authorized to assess
     * @return the result id if the complaint belongs to this submission
     */
    @Query("""
            SELECT response.complaint.result.id
            FROM ComplaintResponse response
            WHERE response.id = :responseId AND response.complaint.result.submission.id = :submissionId
            """)
    Optional<Long> findResultIdByComplaintResponseIdAndSubmissionId(@Param("responseId") long responseId, @Param("submissionId") long submissionId);

    /**
     * Deletes a result via JPQL bulk delete, bypassing Hibernate cascade and JPA lifecycle callbacks.
     * All child entities must be deleted first.
     * See {@link de.tum.cit.aet.artemis.assessment.service.ResultService#deleteResult ResultService.deleteResult} Path 2 for full details.
     *
     * @param resultId the id of the result to delete
     */
    // Flush scheduled child deletes before the bulk statement can trigger database cascades.
    @Modifying(flushAutomatically = true)
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM Result r
            WHERE r.id = :resultId
            """)
    void deleteResultById(@Param("resultId") long resultId);

    /**
     * Count the number of results for a course by its exercise IDs.
     * Uses the denormalized result.exerciseId to avoid expensive joins through submission -> participation -> exercise -> course.
     *
     * @param exerciseIds the ids of the exercises in the course
     * @return the total number of results
     */
    @Query("""
            SELECT COUNT(r)
            FROM Result r
            WHERE r.exerciseId IN :exerciseIds
            """)
    long countByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds);

    @EntityGraph(type = LOAD, attributePaths = "submission")
    List<Result> findAllBySubmissionParticipationIdOrderByCompletionDateDesc(long participationId);

    /**
     * Find all results for an exercise ordered by completion date.
     * Uses the denormalized result.exerciseId for efficient filtering.
     *
     * @param exerciseId the id of the exercise
     * @return list of results with submissions, ordered by completion date ascending
     */
    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.submission
            WHERE r.exerciseId = :exerciseId
            ORDER BY r.completionDate ASC
            """)
    List<Result> findByExerciseIdOrderByCompletionDateAsc(@Param("exerciseId") long exerciseId);

    /**
     * Find all results with submissions and feedbacks for an exercise.
     * Uses the denormalized result.exerciseId for efficient filtering.
     *
     * @param exerciseId the id of the exercise
     * @return list of results with submissions and feedbacks
     */
    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.submission
                LEFT JOIN FETCH r.feedbacks
            WHERE r.exerciseId = :exerciseId
            """)
    List<Result> findWithEagerSubmissionAndFeedbackByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT r
            FROM Result r
                LEFT JOIN TREAT(r.submission.participation AS ProgrammingExerciseStudentParticipation) sp
            WHERE r.completionDate = (
                    SELECT MAX(rr.completionDate)
                    FROM Result rr
                        LEFT JOIN TREAT(rr.submission.participation AS ProgrammingExerciseStudentParticipation) sp2
                    WHERE rr.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                        AND sp2.exercise.id = :exerciseId
                        AND sp2.student = sp.student
                )
                AND sp.exercise.id = :exerciseId
                AND sp.student IS NOT NULL
            ORDER BY r.completionDate ASC
            """)
    List<Result> findLatestAutomaticResultsForExercise(@Param("exerciseId") long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "feedbacks" })
    List<Result> findResultsWithFeedbacksByIdIn(List<Long> ids);

    @EntityGraph(type = LOAD, attributePaths = { "feedbacks", "assessor" })
    List<Result> findResultsWithFeedbacksAndAssessorByIdIn(Collection<Long> ids);

    /**
     * Get the latest results for each programming exercise student participation in an exercise from the database together with the list of feedback items.
     *
     * @param exerciseId the id of the exercise to load from the database
     * @return a list of results.
     */
    default List<Result> findLatestAutomaticResultsWithEagerFeedbacksForExercise(long exerciseId) {
        List<Long> ids = findLatestAutomaticResultsForExercise(exerciseId).stream().map(DomainObject::getId).toList();

        if (ids.isEmpty()) {
            return List.of();
        }

        return findResultsWithFeedbacksByIdIn(ids);
    }

    Optional<Result> findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(long participationId);

    @EntityGraph(type = LOAD, attributePaths = { "feedbacks", "submission" })
    Optional<Result> findResultWithSubmissionAndFeedbacksById(long resultId);

    @EntityGraph(type = LOAD, attributePaths = { "submission", "submission.participation" })
    Optional<Result> findResultWithSubmissionAndParticipationById(long resultId);

    /**
     * Finds the first result by participation ID, including its submission and feedback, ordered by completion date in descending order.
     * This method avoids in-memory paging by retrieving the first result directly from the database.
     *
     * @param participationId the ID of the participation to find the result for
     * @return an {@code Optional} containing the first {@code Result} with submission and feedback, ordered by completion date in descending order,
     *         or an empty {@code Optional} if no result is found
     */
    default Optional<Result> findFirstWithSubmissionAndFeedbacksByParticipationIdOrderByCompletionDateDesc(long participationId) {
        var resultOptional = findFirstBySubmissionParticipationIdOrderByCompletionDateDesc(participationId);
        if (resultOptional.isEmpty()) {
            return Optional.empty();
        }
        var id = resultOptional.get().getId();
        return findResultWithSubmissionAndFeedbacksById(id);
    }

    Optional<Result> findFirstBySubmissionParticipationIdAndRatedOrderByCompletionDateDesc(long participationId, boolean rated);

    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.feedbacks f
            WHERE r.id = :resultId
            """)
    Optional<Result> findByIdWithEagerFeedbacks(@Param("resultId") long resultId);

    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.feedbacks f
                LEFT JOIN FETCH r.assessor
            WHERE r.id = :resultId
            """)
    Optional<Result> findByIdWithEagerFeedbacksAndAssessor(@Param("resultId") long resultId);

    /**
     * Load a result from the database by its id together with the associated submission, the list of feedback items, its assessor and assessment note.
     *
     * @param resultId the id of the result to load from the database
     * @return an optional containing the result with submission, feedback list and assessor, or an empty optional if no result could be found for the given id
     */
    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.submission s
                LEFT JOIN FETCH s.results
                LEFT JOIN FETCH r.feedbacks
                LEFT JOIN FETCH r.assessor
                LEFT JOIN FETCH r.assessmentNote
                LEFT JOIN FETCH TREAT(r.submission.participation AS StudentParticipation) p
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
            WHERE r.id = :resultId
            """)
    Optional<Result> findWithBidirectionalSubmissionAndFeedbackAndAssessorAndAssessmentNoteAndTeamStudentsById(@Param("resultId") long resultId);

    /**
     * Load a result from the database by its id together with the associated submission and the list of feedback items.
     *
     * @param resultId the id of the result to load from the database
     * @return an optional containing the result with submission and feedback list, or an empty optional if no result could be found for the given id
     */
    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.submission
                LEFT JOIN FETCH r.feedbacks
                LEFT JOIN FETCH TREAT (r.submission.participation AS StudentParticipation ) p
                LEFT JOIN FETCH p.team t
                LEFT JOIN FETCH t.students
            WHERE r.id = :resultId
            """)
    Optional<Result> findWithSubmissionAndFeedbackAndTeamStudentsById(@Param("resultId") long resultId);

    @EntityGraph(type = LOAD, attributePaths = { "submission", "feedbacks", "assessmentNote" })
    Optional<Result> findWithEagerSubmissionAndFeedbackAndAssessmentNoteById(long resultId);

    /**
     * Count distinct participations with an on-time, completed, rated assessment on a submitted non-programming exercise.
     *
     * @param exerciseIds exercises displayed on the dashboard
     * @return finished assessment counts by exercise
     */
    @Query("""
            SELECT e.id, COUNT(DISTINCT p.id)
            FROM StudentParticipation p
                JOIN p.submissions s
                JOIN s.results r
                JOIN p.exercise e
            WHERE e.id IN :exerciseIds
                AND p.testRun = FALSE
                AND r.assessor IS NOT NULL
                AND r.rated = TRUE
                AND s.submitted = TRUE
                AND r.completionDate IS NOT NULL
                AND (e.dueDate IS NULL OR s.submissionDate <= e.dueDate)
            GROUP BY e.id
            """)
    List<ExerciseMapEntryDTO> countFinishedAssessmentsByExercise(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Counts the submissions of text, modeling and file upload exercises with at least one finished manual result, ignoring test runs.
     * Every such submission counts exactly once, no matter whether it was submitted in time or late, whether its result is rated and how many results it has
     * (e.g. after a complaint response). A participation can contain several submitted submissions, which are counted separately.
     * This matches how {@code SubmissionRepository#countAllByExerciseIdsSubmittedBeforeDueDate} and {@code SubmissionRepository#countAllByExerciseIdsSubmittedAfterDueDate}
     * count the submissions of the same exercises.
     *
     * @param exerciseIds set of exercise IDs
     * @return the number of assessed submissions for the given exercise IDs, ignoring test runs
     */
    @Query("""
            SELECT COUNT(DISTINCT s)
            FROM Result r
                JOIN r.submission s
                JOIN s.participation p
                JOIN p.exercise e
            WHERE TYPE(s) IN (ModelingSubmission, TextSubmission, FileUploadSubmission)
                AND e.id IN :exerciseIds
                AND p.testRun = FALSE
                AND r.assessor IS NOT NULL
                AND s.submitted = TRUE
                AND r.completionDate IS NOT NULL
            """)
    long countNumberOfAssessedSubmissionsForExerciseIdsIgnoreTestRuns(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Counts the participations of programming exercises with a submitted submission and at least one finished manual result, ignoring test runs.
     * A student can have multiple submissions in a programming exercise, so the participations are counted, like
     * {@code ProgrammingExerciseRepository#countAllSubmissionsByExerciseIdsSubmitted} does for the submissions of the same exercises.
     *
     * @param exerciseIds set of exercise IDs
     * @return the number of assessed participations for the given exercise IDs, ignoring test runs
     */
    @Query("""
            SELECT COUNT(DISTINCT p)
            FROM ProgrammingExerciseStudentParticipation p
                JOIN p.submissions s
                JOIN s.results r
                JOIN p.exercise e
            WHERE e.id IN :exerciseIds
                AND p.testRun = FALSE
                AND r.assessor IS NOT NULL
                AND s.submitted = TRUE
                AND r.completionDate IS NOT NULL
            """)
    long countNumberOfAssessedProgrammingParticipationsForExerciseIdsIgnoreTestRuns(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Use this method only for exams!
     * Given an exerciseId and the tutorId, return the number of locked assessments that have been finished, for that exerciseId and each correctionRound
     *
     * @param exerciseId id of the exam exercise
     * @param tutorId    id of the tutor
     * @return a list that contains the count of locked assessments for each studentParticipation of the exercise
     */
    @Query("""
            SELECT COUNT(r.id)
            FROM StudentParticipation p
                JOIN p.submissions s
                JOIN s.results r
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND s.submitted = TRUE
                AND r.completionDate IS NULL
                AND r.assessor.id <> :tutorId
            GROUP BY p.id
            """)
    List<Long> countNumberOfLockedAssessmentsByOtherTutorsForExamExerciseForCorrectionRoundsIgnoreTestRuns(@Param("exerciseId") long exerciseId, @Param("tutorId") long tutorId);

    /**
     * Count each participation once per completed round, even when its results span submissions.
     * Group in the database so only one row per exercise crosses the wire.
     *
     * @param exerciseIds exam exercises to include
     * @return the counts for exercises with finished assessments
     */
    @Query("""
            SELECT finished.exerciseId, COUNT(*), SUM(CASE WHEN finished.assessments >= 2 THEN 1 ELSE 0 END)
            FROM (
                SELECT p.exercise.id AS exerciseId, COUNT(r.id) AS assessments
                FROM StudentParticipation p
                    JOIN p.submissions s
                    JOIN s.results r
                WHERE p.exercise.id IN :exerciseIds
                    AND p.testRun = FALSE
                    AND s.submitted = TRUE
                    AND r.completionDate IS NOT NULL
                    AND r.rated = TRUE
                    AND r.assessor IS NOT NULL
                GROUP BY p.exercise.id, p.id
            ) finished
            GROUP BY finished.exerciseId
            """)
    List<CorrectionRoundCountDTO> countFinishedAssessmentRoundsByExercise(@Param("exerciseIds") Collection<Long> exerciseIds);

    @Query("""
            SELECT COUNT(DISTINCT p)
            FROM Participation p
                JOIN p.submissions s
                JOIN s.results r
            WHERE p.exercise.id = :exerciseId
                AND r.assessor IS NOT NULL
                AND r.assessmentType IN :types
                AND r.rated = TRUE
                AND r.completionDate IS NOT NULL
                AND (p.exercise.dueDate IS NULL OR s.submissionDate <= p.exercise.dueDate)
            """)
    long countNumberOfAssessmentsByTypeForExerciseBeforeDueDate(@Param("exerciseId") long exerciseId, @Param("types") List<AssessmentType> types);

    @Query("""
            SELECT COUNT(DISTINCT p)
            FROM Participation p
                JOIN p.submissions s
                JOIN s.results r
            WHERE p.exercise.id = :exerciseId
                AND r.assessor IS NOT NULL
                AND r.assessmentType IN :types
                AND r.rated = FALSE
                AND r.completionDate IS NOT NULL
                AND p.exercise.dueDate IS NOT NULL
                AND s.submissionDate > p.exercise.dueDate
            """)
    long countNumberOfAssessmentsByTypeForExerciseAfterDueDate(@Param("exerciseId") long exerciseId, @Param("types") List<AssessmentType> types);

    /**
     * Checks if a result for the given participation exists.
     *
     * @param participationId the id of the participation to check.
     * @return true if a result for the given participation exists, false otherwise.
     */
    boolean existsBySubmissionParticipationId(long participationId);

    /**
     * Checks if a result exists for the given submission ID.
     *
     * @param submissionId the ID of the submission to check.
     * @return true if a result exists for the given submission ID, false otherwise.
     */
    boolean existsBySubmissionId(long submissionId);

    /**
     * Checks whether a result was replaced by the answer to a complaint about it: the complaint is answered and its submission has a newer, completed manual or
     * semi-automatic result. Answering a complaint with an assessment update creates such a copy, which holds the outcome of the complaint, so the old one must not be
     * assessed again. Both types count because saving the copy can change one into the other. Build and Athena results, and unfinished copies, do not count.
     *
     * @param resultId the id of the result to check
     * @return true if the complaint about the result is answered and a newer, completed manual or semi-automatic result of the same submission exists
     */
    @Query("""
            SELECT COUNT(newerResult) > 0
            FROM Complaint complaint, Result newerResult
            WHERE complaint.result.id = :resultId
                AND complaint.accepted IS NOT NULL
                AND newerResult.submission.id = complaint.result.submission.id
                AND newerResult.id > :resultId
                AND newerResult.assessmentType IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL, de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
                AND newerResult.completionDate IS NOT NULL
            """)
    boolean isReplacedAfterAnsweredComplaint(@Param("resultId") long resultId);

    /**
     * Checks if the given submission has a manual result (manual or semi-automatic) for the given correction round.
     *
     * @param submissionId    the ID of the submission to check.
     * @param correctionRound the correction round of the result.
     * @return true if the submission has a manual result for the given correction round, false otherwise.
     */
    @Query("""
            SELECT COUNT(r) > 0
            FROM Result r
            WHERE r.submission.id = :submissionId
                AND r.correctionRound = :correctionRound
                AND r.assessmentType IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL, de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
            """)
    boolean existsManualResultBySubmissionIdAndCorrectionRound(@Param("submissionId") long submissionId, @Param("correctionRound") int correctionRound);

    /**
     * Finds the submissions of the given participation that hold a manual result (manual or semi-automatic) for the given correction round, oldest result first.
     * <p>
     * A participation can have several submissions, for example after a retriggered build or a later commit, and the manual result of a correction round lives on exactly one
     * of them. A caller that wants to know whether a round is already taken has to look at the whole participation, not only at the submission it was asked to open.
     *
     * @param participationId the ID of the participation to search.
     * @param correctionRound the correction round of the result.
     * @return the IDs of the submissions with such a result; empty if the correction round is still free.
     */
    @Query("""
            SELECT r.submission.id
            FROM Result r
            WHERE r.submission.participation.id = :participationId
                AND r.correctionRound = :correctionRound
                AND r.assessmentType IN (de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL, de.tum.cit.aet.artemis.assessment.domain.AssessmentType.SEMI_AUTOMATIC)
            ORDER BY r.id ASC
            """)
    List<Long> findSubmissionIdsWithManualResultByParticipationIdAndCorrectionRound(@Param("participationId") long participationId, @Param("correctionRound") int correctionRound);

    /**
     * Returns the manual results of the given submissions together with the correction round each belongs to.
     * <p>
     * Two callers need this. The participation page renders assessment actions per correction round, so it needs one entry
     * per round rather than only the newest result, and the exam score statistics report what the first round scored.
     * Automatic and Athena results are left out because they are not correction rounds, which matches
     * {@link de.tum.cit.aet.artemis.exercise.domain.Submission#getManualResults()} and keeps a result whose assessment
     * type is not set yet.
     *
     * @param submissionIds the submissions whose manual results should be read
     * @return the manual results of those submissions, in no particular order
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.CorrectionRoundResultDTO(
                result.submission.id, result.id, result.correctionRound, result.assessmentType, result.completionDate, result.hasComplaint, result.score)
            FROM Result result
            WHERE result.submission.id IN :submissionIds
                AND (result.assessmentType IS NULL
                    OR result.assessmentType NOT IN (
                        de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC,
                        de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                    ))
            """)
    List<CorrectionRoundResultDTO> findCorrectionRoundResultsBySubmissionIds(@Param("submissionIds") Set<Long> submissionIds);

    /**
     * Returns true if there is at least one result for the given exercise.
     * Uses the denormalized result.exerciseId for efficient filtering.
     *
     * @param exerciseId id of an Exercise.
     * @return true if there is a result, false if not.
     */
    @Query("""
            SELECT CASE WHEN COUNT(r) > 0 THEN TRUE ELSE FALSE END
            FROM Result r
            WHERE r.exerciseId = :exerciseId
            """)
    boolean existsByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Use this method only for exams!
     * Given an exerciseId and the number of correctionRounds, return the number of assessments that have been finished, for that exerciseId and each correctionRound
     *
     * @param exercise                 - the exercise we are interested in
     * @param numberOfCorrectionRounds - the correction round we want finished assessments for
     * @return an array of the number of assessments for the exercise for a given correction round
     */
    default DueDateStat[] countNumberOfFinishedAssessmentsForExamExerciseForCorrectionRounds(Exercise exercise, int numberOfCorrectionRounds) {

        return countNumberOfFinishedAssessmentsForExamForCorrectionRounds(Set.of(exercise.getId()), numberOfCorrectionRounds);
    }

    /**
     * Use this method only for exams!
     * Given an exerciseId and the number of correctionRounds, return the number of assessments that have been finished, for that exerciseId and each correctionRound
     *
     * @param exercise                 - the exercise we are interested in
     * @param numberOfCorrectionRounds - the correction round we want finished assessments for
     * @param tutor                    tutor for which we want to count the number of locked assessments
     * @return an array of the number of assessments for the exercise for a given correction round
     */
    default DueDateStat[] countNumberOfLockedAssessmentsByOtherTutorsForExamExerciseForCorrectionRounds(Exercise exercise, int numberOfCorrectionRounds, User tutor) {
        if (!exercise.isExamExercise()) {
            return null;
        }
        DueDateStat[] correctionRoundsDataStats = new DueDateStat[numberOfCorrectionRounds];

        boolean practiceExamNumberOfCorrectionRounds = numberOfCorrectionRounds == 0;
        if (practiceExamNumberOfCorrectionRounds) {
            return correctionRoundsDataStats;
        }

        List<Long> resultsCountLockedByOtherTutors = countNumberOfLockedAssessmentsByOtherTutorsForExamExerciseForCorrectionRoundsIgnoreTestRuns(exercise.getId(), tutor.getId());
        return convertDatabaseResponseToDueDateStats(resultsCountLockedByOtherTutors, numberOfCorrectionRounds);
    }

    /**
     * Use this method only for exams!
     * Given an exerciseId and the number of correctionRounds, return the number of assessments that have been finished, for that exerciseId and each correctionRound
     *
     * @param exerciseIds              - the exercise ids of the exam we are interested in
     * @param numberOfCorrectionRounds - the correction round we want finished assessments for
     * @return an array of the number of assessments for the exercise for a given correction round
     */
    default DueDateStat[] countNumberOfFinishedAssessmentsForExamForCorrectionRounds(Collection<Long> exerciseIds, int numberOfCorrectionRounds) {

        if (numberOfCorrectionRounds == 0) {
            return new DueDateStat[0];
        }
        var counts = countFinishedAssessmentRoundsByExercise(exerciseIds);
        long first = counts.stream().mapToLong(CorrectionRoundCountDTO::firstRound).sum();
        long second = counts.stream().mapToLong(CorrectionRoundCountDTO::secondRound).sum();
        return CorrectionRoundCountDTO.forRounds(numberOfCorrectionRounds, first, second);
    }

    /**
     * Takes the Long List database response and converts it to the according DueDateStats
     *
     * @param countList                - the lists returned from the database
     * @param numberOfCorrectionRounds - number of the correction rounds which is set for the given exam
     * @return an array of DueDateStats which contains a DueDateStat with the number of assessments for each correction round.
     */
    default DueDateStat[] convertDatabaseResponseToDueDateStats(List<Long> countList, int numberOfCorrectionRounds) {
        DueDateStat[] correctionRoundsDataStats = new DueDateStat[numberOfCorrectionRounds];

        // numberOfCorrectionRounds can be 0 for practice exams
        if (numberOfCorrectionRounds == 0) {
            return correctionRoundsDataStats;
        }

        // depending on the number of correctionRounds we create 1 or 2 DueDateStats that contain the sum of all participations:
        // with either 1 or more manual results, OR 2 or more manual results
        correctionRoundsDataStats[0] = new DueDateStat(countList.stream().filter(x -> x >= 1L).count(), 0L);
        if (numberOfCorrectionRounds == 2) {
            correctionRoundsDataStats[1] = new DueDateStat(countList.stream().filter(x -> x >= 2L).count(), 0L);
        }
        // so far the number of correctionRounds is limited to 2
        return correctionRoundsDataStats;
    }

    /**
     * Calculate the number of assessments which are either AUTOMATIC, SEMI_AUTOMATIC for a given exercise
     *
     * @param exerciseId the exercise we are interested in
     * @return number of assessments for the exercise
     */
    default DueDateStat countNumberOfAutomaticAssistedAssessmentsForExercise(long exerciseId) {
        List<AssessmentType> automaticAssessmentTypes = asList(AssessmentType.AUTOMATIC, AssessmentType.SEMI_AUTOMATIC);
        return new DueDateStat(countNumberOfAssessmentsByTypeForExerciseBeforeDueDate(exerciseId, automaticAssessmentTypes),
                countNumberOfAssessmentsByTypeForExerciseAfterDueDate(exerciseId, automaticAssessmentTypes));
    }

    /**
     * Given an exerciseId, return the number of assessments for that exerciseId that have been completed (e.g. no draft!)
     *
     * @param exerciseId - the exercise we are interested in
     * @return a number of assessments for the exercise
     */
    default long countNumberOfFinishedAssessmentsForExercise(long exerciseId) {
        return countFinishedAssessmentsByExercise(Set.of(exerciseId)).stream().mapToLong(ExerciseMapEntryDTO::value).sum();
    }

    /**
     * Given the exercise ids of a course, return the number of assessed submissions for these exercises that have been completed (e.g. no draft!).
     * This is the counterpart of the submissions counted for the same exercises, i.e. one per submission for text, modeling and file upload exercises
     * and one per participation for programming exercises, independent of the due date and the rated flag.
     *
     * @param exerciseIds - the exercise ids of the course we are interested in (should be filtered to only include exercises with manual assessment)
     * @return a number of assessments for the course
     */
    default long countNumberOfAssessments(Set<Long> exerciseIds) {
        // avoid invoking the query for empty sets, because this can lead to performance issues
        if (exerciseIds == null || exerciseIds.isEmpty()) {
            return 0;
        }
        return countNumberOfAssessedSubmissionsForExerciseIdsIgnoreTestRuns(exerciseIds) + countNumberOfAssessedProgrammingParticipationsForExerciseIdsIgnoreTestRuns(exerciseIds);
    }

    /**
     * Get the number of assessments for all tutors of an exercise.
     * Uses the denormalized result.exerciseId to avoid expensive joins through submission -> participation.
     *
     * @param exerciseId - id of the exercise
     * @return list of TutorLeaderboardAssessments
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardAssessmentsDTO(
                r.assessor.id,
                COUNT(r),
                SUM(e.maxPoints),
                AVG(r.score),
                CAST(CAST(SUM(rating.rating) AS double) / SUM(CASE WHEN rating.rating IS NOT NULL THEN 1 ELSE 0 END) AS double),
                SUM(CASE WHEN rating.rating IS NOT NULL THEN 1 ELSE 0 END)
            )
            FROM Result r
                JOIN Exercise e ON r.exerciseId = e.id
                JOIN r.assessor a
                LEFT JOIN Rating rating ON rating.result = r
            WHERE r.completionDate IS NOT NULL
                AND r.exerciseId = :exerciseId
            GROUP BY r.assessor.id
            """)
    List<TutorLeaderboardAssessmentsDTO> findTutorLeaderboardAssessmentByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Get the number of assessments for all tutors of an exam.
     * Uses the denormalized result.exerciseId to avoid expensive joins through submission -> participation.
     *
     * @param exerciseIds - ids of the exercises to consider
     * @return list of TutorLeaderboardAssessments
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardAssessmentsDTO(
                r.assessor.id,
                COUNT(r),
                SUM(e.maxPoints),
                AVG(r.score),
                CAST(CAST(SUM(rating.rating) AS double) / SUM(CASE WHEN rating.rating IS NOT NULL THEN 1 ELSE 0 END) AS double),
                SUM(CASE WHEN rating.rating IS NOT NULL THEN 1 ELSE 0 END)
            )
            FROM Result r
                JOIN Exercise e ON r.exerciseId = e.id
                JOIN r.assessor a
                LEFT JOIN Rating rating ON rating.result = r
            WHERE r.completionDate IS NOT NULL
                AND r.exerciseId IN :exerciseIds
            GROUP BY r.assessor.id
            """)
    List<TutorLeaderboardAssessmentsDTO> findTutorLeaderboardAssessmentByExerciseIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * Submit the stored assessment in the same persistence context that loads its feedback. Dirty checking
     * only writes the changed result fields, without merging all the feedback and long texts again.
     *
     * @param resultId saved assessment
     * @param exercise exercise used to calculate the score
     * @return the completed result with its submission and participants
     */
    @Transactional
    default Result submitStoredAssessment(long resultId, Exercise exercise) {
        Result result = findWithBidirectionalSubmissionAndFeedbackAndAssessorAndAssessmentNoteAndTeamStudentsByIdElseThrow(resultId);
        prepareForSubmission(result, exercise);
        return result;
    }

    @EntityGraph(attributePaths = { "feedbacks", "feedbacks.longFeedbackText" })
    Optional<Result> findForAssessmentUpdateById(long id);

    /**
     * Prefetch the previous feedback and its optional long texts in one query so Hibernate can reconcile
     * the submitted collection and remove missing entries without fetching each child separately.
     *
     * @param result the incoming assessment
     * @return persisted result
     */
    @Transactional
    default Result saveAssessmentWithFeedback(Result result) {
        if (result.getId() != null) {
            findForAssessmentUpdateById(result.getId());
        }
        return save(result);
    }

    /**
     * Submitting the result means it is saved with a calculated score and a completion date.
     *
     * @param result   the result which should be set to submitted
     * @param exercise the exercises to which the result belongs, which is needed to get points and to determine if the result is rated or not
     * @return the saved result
     */
    default Result submitResult(Result result, Exercise exercise) {
        prepareForSubmission(result, exercise);
        Result savedResult = saveAssessmentWithFeedback(result);
        // Workaround to prevent the assessor or participant turning into a proxy object after saving
        savedResult.setAssessor(result.getAssessor());
        return savedResult;
    }

    private void prepareForSubmission(Result result, Exercise exercise) {
        // Exam results, manual programming results and example submissions are always rated.
        if (exercise.isExamExercise() || exercise instanceof ProgrammingExercise || Boolean.TRUE.equals(result.isExampleResult())) {
            result.setRated(true);
        }
        else {
            result.setRatedIfNotAfterDueDate();
        }

        result.setCompletionDate(ZonedDateTime.now());
        calculateScoreFromFeedback(result, exercise);
    }

    /**
     * Calculates the score without submitting the result or changing its completion date.
     *
     * @param result   the result with its feedback and grading instructions
     * @param exercise the exercise whose point limits and course rounding apply
     */
    default void calculateScoreFromFeedback(Result result, Exercise exercise) {
        double maxPoints = exercise.getMaxPoints();
        double bonusPoints = Objects.requireNonNullElse(exercise.getBonusPoints(), 0.0);
        double totalPoints = constrainToRange(calculateTotalPoints(result.getFeedbacks()), maxPoints + bonusPoints);
        // Bonus points raise the cap, but only the regular points count towards the denominator.
        result.setScore(totalPoints, maxPoints, exercise.getCourseViaExerciseGroupOrCourseMember());
    }

    /**
     * make sure the points are between 0 and maxPoints
     *
     * @param calculatedPoints the points which have been calculated
     * @param maxPoints        the upper bound (potentially including bonus points)
     * @return a value between [0, maxPoints]
     */
    default double constrainToRange(double calculatedPoints, double maxPoints) {
        double totalPoints = Math.max(0, calculatedPoints);
        return Math.min(totalPoints, maxPoints);
    }

    /**
     * Helper function to calculate the total points of a feedback list. It loops through all assessed model elements and sums the credits up.
     * The points of an assessment model is not summed up only in the case the usageCount limit is exceeded
     * meaning the structured grading instruction was applied on the assessment model more often than allowed
     *
     * @param assessments the collection of feedback items that are used to calculate the points
     * @return the total points
     */
    default double calculateTotalPoints(Collection<Feedback> assessments) {
        double totalPoints = 0.0;
        var gradingInstructions = new HashMap<Long, Integer>(); // { instructionId: noOfEncounters }

        for (Feedback feedback : assessments) {
            if (feedback.getGradingInstruction() != null) {
                totalPoints = feedback.computeTotalScore(totalPoints, gradingInstructions);
            }
            else {
                // in case no structured grading instruction was applied on the assessment model we just sum the feedback credit.
                // A comment-only feedback carries no credits (null); treat it as 0 so score calculation (e.g. during re-evaluation) does not fail.
                totalPoints += Objects.requireNonNullElse(feedback.getCredits(), 0.0);
            }
        }
        return totalPoints;
    }

    // Both fetch variants must use the same release rules. A multi-container build stays incomplete until its last container finishes.
    String LATEST_VISIBLE_RESULT_FILTER = """
            WHERE r.id = (
                SELECT MAX(r2.id) FROM Result r2
                    JOIN r2.submission s2 JOIN s2.participation p2 LEFT JOIN p2.exercise e2
                WHERE p2.id = :participationId AND (
                    (r2.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC AND r2.completionDate IS NOT NULL)
                    OR r2.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                    OR (r2.completionDate IS NOT NULL AND (e2.assessmentDueDate IS NULL OR e2.assessmentDueDate < :dateTime))
                )
            )
            """;

    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.feedbacks
            """ + LATEST_VISIBLE_RESULT_FILTER)
    Optional<Result> findLatestVisibleWithFeedbacks(@Param("participationId") long participationId, @Param("dateTime") ZonedDateTime dateTime);

    @Query("""
            SELECT r
            FROM Result r
                LEFT JOIN FETCH r.feedbacks
                LEFT JOIN FETCH r.submission
            """ + LATEST_VISIBLE_RESULT_FILTER)
    Optional<Result> findLatestVisibleWithSubmissionAndFeedbacks(@Param("participationId") long participationId, @Param("dateTime") ZonedDateTime dateTime);

    /**
     * Get the latest result a student may see for a participation, together with the list of feedback items, applying the course release gate.
     *
     * @param participationId the id of the participation to load from the database
     * @param withSubmission  determines whether the submission should also be fetched
     * @param dateTime        the reference time the assessment due date is compared against (usually now)
     * @return an optional result (might exist or not).
     */
    default Optional<Result> findLatestVisibleResultWithFeedbacksForParticipation(long participationId, boolean withSubmission, ZonedDateTime dateTime) {
        return withSubmission ? findLatestVisibleWithSubmissionAndFeedbacks(participationId, dateTime) : findLatestVisibleWithFeedbacks(participationId, dateTime);
    }

    default Result findWithBidirectionalSubmissionAndFeedbackAndAssessorAndAssessmentNoteAndTeamStudentsByIdElseThrow(long resultId) {
        return getValueElseThrow(findWithBidirectionalSubmissionAndFeedbackAndAssessorAndAssessmentNoteAndTeamStudentsById(resultId), resultId);
    }

    /**
     * Get a result from the database by its id together with the associated submission and the list of feedback items.
     *
     * @param resultId the id of the result to load from the database
     * @return the result with submission and feedback list
     */
    default Result findWithSubmissionAndFeedbackAndTeamStudentsByIdElseThrow(long resultId) {
        return getValueElseThrow(findWithSubmissionAndFeedbackAndTeamStudentsById(resultId), resultId);
    }

    /**
     * Load the saved programming assessment for delivery before completing it. A failed read leaves the
     * draft intact. The tutor's score is already calculated, so only the completion date changes here.
     *
     * @param resultId ID of the saved assessment
     * @return the completed assessment with submission, feedback and assessment note
     */
    @Transactional
    default Result completeProgrammingAssessment(long resultId) {
        Result assessment = findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(resultId);
        assessment.setCompletionDate(ZonedDateTime.now());
        return assessment;
    }

    default Result findByIdWithEagerSubmissionAndFeedbackAndAssessmentNoteElseThrow(long resultId) {
        return getValueElseThrow(findWithEagerSubmissionAndFeedbackAndAssessmentNoteById(resultId), resultId);
    }

    /**
     * Get the result with the given id from the database. The result is loaded together with its feedback. Throws an EntityNotFoundException if no
     * result could be found for the given id.
     *
     * @param resultId the id of the submission that should be loaded from the database
     * @return the result with the given id
     */
    default Result findByIdWithEagerFeedbacksElseThrow(long resultId) {
        return getValueElseThrow(findByIdWithEagerFeedbacks(resultId), resultId);
    }

    record ManagementResult(long submissionId, long id, Double score, Boolean successful, ZonedDateTime completionDate, AssessmentType assessmentType, String note,
            Integer testCaseCount, Integer passedTestCaseCount, Integer codeIssueCount) {
    }

    /**
     * Finds the latest completed results for the given submission IDs, including the assessment note. Results still being built or assessed have no completion date yet.
     *
     * @param submissionIds the submission IDs for which to find the latest results
     * @return a set of latest completed results with assessment notes
     */
    @Query("""
            SELECT r.submission.id, r.id, r.score, r.successful, r.completionDate, r.assessmentType, note.note, r.testCaseCount, r.passedTestCaseCount, r.codeIssueCount
            FROM Result r
                LEFT JOIN r.assessmentNote note
            WHERE r.submission.id IN :submissionIds
                AND r.id = (
                    SELECT MAX(r2.id)
                    FROM Result r2
                    WHERE r2.submission.id = r.submission.id
                    AND r2.completionDate IS NOT NULL AND (r2.assessmentType IS NULL OR r2.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA)
               )
            """)
    Set<ManagementResult> findLatestResultsWithAssessmentNoteBySubmissionIds(Set<Long> submissionIds);
}
