package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.dto.ComplaintRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.ExerciseComplaintCountDTO;
import de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardAnsweredMoreFeedbackRequestsDTO;
import de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardComplaintResponsesDTO;
import de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardComplaintsDTO;
import de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardMoreFeedbackRequestsDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the Complaint entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ComplaintRepository extends ArtemisJpaRepository<Complaint, Long> {

    /** Selects the values of {@link ComplaintRowDTO}. Each complaint has one result, at most one response, and either a student or a team. */
    String COMPLAINT_ROWS = """
            SELECT new de.tum.cit.aet.artemis.assessment.dto.ComplaintRowDTO(c.id, c.complaintText, c.submittedTime, c.complaintType, c.accepted,
                r.id, r.completionDate, r.score, r.rated, r.successful, r.assessmentType, s.id, p.id,
                new de.tum.cit.aet.artemis.exercise.dto.ExerciseDTO(e.id, TYPE(e)), e.title,
                assessor.id, assessor.login, assessor.firstName, assessor.lastName, assessor.imageUrl,
                response.id, response.responseText, response.submittedTime, response.createdDate,
                reviewer.id, reviewer.login, reviewer.firstName, reviewer.lastName, reviewer.imageUrl,
                student.id, student.login, student.firstName, student.lastName, team.id, team.name, team.shortName)
            FROM Complaint c
                JOIN c.result r
                JOIN r.submission s
                JOIN s.participation p
                JOIN p.exercise e
                LEFT JOIN r.assessor assessor
                LEFT JOIN c.complaintResponse response
                LEFT JOIN response.reviewer reviewer
                LEFT JOIN c.student student
                LEFT JOIN c.team team
            """;

    /**
     * Reads the complaint about the result of a submission.
     *
     * @param submissionId the id of the submission
     * @return the complaint, or empty if there is none
     */
    @Query(COMPLAINT_ROWS + """
            WHERE s.id = :submissionId
            """)
    Optional<ComplaintRowDTO> findRowBySubmissionId(@Param("submissionId") long submissionId);

    @Query("""
            SELECT c
            FROM Complaint c
                LEFT JOIN c.result r
                LEFT JOIN r.submission s
                LEFT JOIN FETCH c.complaintResponse
            WHERE s.id = :submissionId
            """)
    Optional<Complaint> findWithEagerComplaintResponseByResultSubmissionId(@Param("submissionId") long submissionId);

    Optional<Complaint> findByResultId(Long resultId);

    @Query("""
            SELECT c
            FROM Complaint c
                LEFT JOIN FETCH c.result r
                LEFT JOIN FETCH r.assessor
            WHERE c.id = :complaintId
            """)
    Optional<Complaint> findByIdWithEagerAssessor(@Param("complaintId") Long complaintId);

    /**
     * Counts the complaints and more feedback requests of the given exercises.
     *
     * @param exerciseIds the ids of the exercises
     * @return the number of complaints of any type
     */
    @Query("""
            SELECT COUNT(c)
            FROM Complaint c
            WHERE c.exerciseId IN :exerciseIds
            """)
    long countByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT COUNT(c)
            FROM Complaint c
            WHERE c.exerciseId IN :exerciseIds
                AND c.complaintType = :complaintType
            """)
    long countByExerciseIdsAndComplaintType(@Param("exerciseIds") Set<Long> exerciseIds, @Param("complaintType") ComplaintType complaintType);

    /**
     * Reads the complaints of one type about results of the given exercises.
     * Filters the denormalized complaint.exerciseId, so the exercise predicate needs no join at all.
     *
     * @param exerciseIds   the ids of the exercises
     * @param complaintType the type of complaint
     * @param assessorId    the id of the assessor of the results, or null for the results of all assessors
     * @return the complaints, ordered by id
     */
    @Query(COMPLAINT_ROWS + """
            WHERE c.exerciseId IN :exerciseIds
                AND c.complaintType = :complaintType
                AND (:assessorId IS NULL OR assessor.id = :assessorId)
            ORDER BY c.id
            """)
    List<ComplaintRowDTO> findRowsByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds, @Param("complaintType") ComplaintType complaintType,
            @Param("assessorId") @Nullable Long assessorId);

    /**
     * Count the number of unaccepted complaints of a student in a given course. Unaccepted means that they are either open/unhandled or rejected. We use this to limit the number
     * of complaints for a student in a course. Requests for more feedback are not counted here.
     * Uses the denormalized complaint.exerciseId to avoid expensive joins through submission -> participation -> exercise -> course.
     *
     * @param studentId the id of the student
     * @param courseId  the id of the course
     * @return the number of unaccepted complaints
     */
    @Query("""
            SELECT COUNT(c)
            FROM Complaint c
            WHERE c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.COMPLAINT
                AND c.student.id = :studentId
                AND c.exerciseId IN (SELECT e.id FROM Exercise e WHERE e.course.id = :courseId)
                AND (c.accepted = FALSE OR c.accepted IS NULL)
            """)
    long countUnacceptedComplaintsByStudentIdAndCourseId(@Param("studentId") Long studentId, @Param("courseId") long courseId);

    /**
     * Count the number of unaccepted complaints of a team in a given course. Unaccepted means that they are either open/unhandled or rejected. We use this to limit the number
     * of complaints for a team in a course. Requests for more feedback are not counted here.
     * Uses the denormalized complaint.exerciseId to avoid expensive joins through submission -> participation -> exercise -> course.
     *
     * @param teamShortName the short name of the team
     * @param courseId      the id of the course
     * @return the number of unaccepted complaints
     */
    @Query("""
            SELECT COUNT(c)
            FROM Complaint c
            WHERE c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.COMPLAINT
                AND c.team.shortName = :teamShortName
                AND c.exerciseId IN (SELECT e.id FROM Exercise e WHERE e.course.id = :courseId)
                AND (c.accepted = FALSE OR c.accepted IS NULL)
            """)
    long countUnacceptedComplaintsByTeamShortNameAndCourseId(@Param("teamShortName") String teamShortName, @Param("courseId") long courseId);

    record DashboardCounts(long complaints, long answeredComplaints, long feedbackRequests, long answeredFeedbackRequests) {
    }

    // Only the complaint total excludes exam test runs. A draft response never closes a request.
    @Query("""
            SELECT COUNT(*) FILTER (WHERE c.complaintType = COMPLAINT AND (:examMode = FALSE OR p.testRun = FALSE)),
                   COUNT(response.submittedTime) FILTER (WHERE c.complaintType = COMPLAINT),
                   COUNT(*) FILTER (WHERE c.complaintType = MORE_FEEDBACK),
                   COUNT(response.submittedTime) FILTER (WHERE c.complaintType = MORE_FEEDBACK)
            FROM Complaint c
                LEFT JOIN c.complaintResponse response
                LEFT JOIN c.result r ON :examMode = TRUE
                LEFT JOIN r.submission s
                LEFT JOIN s.participation p
            WHERE c.exerciseId IN :exerciseIds
            """)
    DashboardCounts countForDashboard(Set<Long> exerciseIds, boolean examMode);

    // Keep unassigned requests and those assessed by the requesting tutor. Filter before loading submissions.
    @Query(COMPLAINT_ROWS + """
            WHERE c.exerciseId = :exerciseId AND c.complaintType = MORE_FEEDBACK
                AND (assessor.id IS NULL OR assessor.login = :login)
            ORDER BY c.id
            """)
    List<ComplaintRowDTO> findFeedbackRequestsForTutor(long exerciseId, String login);

    /**
     * Count complaints and requests for more feedback together, including requests without a submitted response.
     *
     * @param exerciseIds exercises displayed on the dashboard
     * @return total requests and submitted responses by exercise and request type
     */
    @Query("""
            SELECT c.exerciseId, c.complaintType, COUNT(c.id), COUNT(response.submittedTime)
            FROM Complaint c
                LEFT JOIN c.complaintResponse response
            WHERE c.exerciseId IN :exerciseIds
            GROUP BY c.exerciseId, c.complaintType
            """)
    List<ExerciseComplaintCountDTO> countForCourseDashboard(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Exams only allow complaints. Test runs do not contribute to the dashboard.
     *
     * @param exerciseIds exercises displayed on the dashboard
     * @return total complaints and submitted responses by exercise
     */
    @Query("""
            SELECT c.exerciseId, c.complaintType, COUNT(c.id), COUNT(response.submittedTime)
            FROM Complaint c
                LEFT JOIN c.complaintResponse response
            WHERE c.exerciseId IN :exerciseIds
                AND c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.COMPLAINT
                AND c.result.submission.participation.testRun = FALSE
            GROUP BY c.exerciseId, c.complaintType
            """)
    List<ExerciseComplaintCountDTO> countForExamDashboard(@Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT COUNT(c)
            FROM Complaint c
            WHERE c.complaintType = :complaintType
                AND c.result.submission.participation.testRun = FALSE
                AND c.exerciseId IN :exerciseIds
            """)
    long countByExerciseIdsAndComplaintTypeIgnoreTestRuns(@Param("exerciseIds") Set<Long> exerciseIds, @Param("complaintType") ComplaintType complaintType);

    /**
     * Delete all complaints that belong to the given result.
     * <p>
     * Bulk JPQL delete (rather than a Spring Data derived {@code deleteBy...}) so that no {@link Complaint} entity is
     * loaded into the session during exercise/result deletion; see the matching note on
     * {@code ComplaintResponseRepository#deleteByComplaint_Result_Id}. Complaint responses must already have been
     * removed (the response holds the FK to the complaint), which the caller guarantees by deleting them first.
     *
     * @param resultId the id of the result where the complaints should be deleted
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Complaint c
            WHERE c.result.id = :resultId
            """)
    void deleteByResult_Id(@Param("resultId") long resultId);

    /**
     * Get the number of Complaints for all tutors of a course.
     * Uses the denormalized complaint.exerciseId to avoid expensive joins through submission -> participation.
     *
     * @param exerciseIds - ids of the exercises in the course
     * @return list of TutorLeaderboardComplaints
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardComplaintsDTO(
                r.assessor.id,
                COUNT(c),
                SUM(CASE WHEN c.accepted = TRUE THEN 1L ELSE 0L END),
                CAST(SUM(CASE WHEN c.accepted = TRUE THEN e.maxPoints ELSE 0.0 END) AS double)
            )
            FROM Complaint c
                JOIN c.result r
                JOIN Exercise e ON c.exerciseId = e.id
            WHERE c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.COMPLAINT
                AND c.exerciseId IN :exerciseIds
                AND r.completionDate IS NOT NULL
                AND r.assessor.id IS NOT NULL
            GROUP BY r.assessor.id
            """)
    List<TutorLeaderboardComplaintsDTO> findTutorLeaderboardComplaintsByCourseId(@Param("exerciseIds") Collection<Long> exerciseIds);

    record AssessorCounts(Long userId, long complaints, long accepted, long feedbackRequests, long unanswered) {
    }

    @Query("""
            SELECT r.assessor.id,
                   COUNT(*) FILTER (WHERE c.complaintType = COMPLAINT),
                   COUNT(*) FILTER (WHERE c.complaintType = COMPLAINT AND c.accepted = TRUE),
                   COUNT(*) FILTER (WHERE c.complaintType = MORE_FEEDBACK),
                   COUNT(*) FILTER (WHERE c.complaintType = MORE_FEEDBACK AND c.accepted IS NULL)
            FROM Complaint c
                JOIN c.result r
            WHERE c.exerciseId = :exerciseId AND r.completionDate IS NOT NULL AND r.assessor.id IS NOT NULL
            GROUP BY r.assessor.id
            """)
    List<AssessorCounts> countByAssessorForExercise(long exerciseId);

    record ReviewerCounts(Long userId, long complaints, long feedbackRequests) {
    }

    @Query("""
            SELECT response.reviewer.id,
                   COUNT(*) FILTER (WHERE c.complaintType = COMPLAINT AND c.accepted IS NOT NULL),
                   COUNT(*) FILTER (WHERE c.complaintType = MORE_FEEDBACK AND c.accepted = TRUE)
            FROM Complaint c
                JOIN c.complaintResponse response
            WHERE c.exerciseId = :exerciseId AND c.result.completionDate IS NOT NULL AND response.reviewer.id IS NOT NULL
            GROUP BY response.reviewer.id
            """)
    List<ReviewerCounts> countByReviewerForExercise(long exerciseId);

    /**
     * Get the number of Complaints for all tutors of an exam.
     * Uses the denormalized complaint.exerciseId to avoid expensive joins through submission -> participation.
     *
     * @param exerciseIds - ids of the exercises to consider
     * @return list of TutorLeaderboardComplaints
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardComplaintsDTO(
                r.assessor.id,
                COUNT(c),
                SUM(CASE WHEN c.accepted = TRUE THEN 1L ELSE 0L END),
                CAST(SUM(CASE WHEN c.accepted = TRUE THEN e.maxPoints ELSE 0.0 END) AS double)
            )
            FROM Complaint c
                JOIN c.result r
                JOIN Exercise e ON c.exerciseId = e.id
            WHERE c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.COMPLAINT
                AND c.exerciseId IN :exerciseIds
                AND r.completionDate IS NOT NULL
                AND r.assessor.id IS NOT NULL
            GROUP BY r.assessor.id
            """)
    List<TutorLeaderboardComplaintsDTO> findTutorLeaderboardComplaintsByExerciseIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * Get the number of complaintResponses for all tutors assessments of a course.
     * Uses the denormalized complaint.exerciseId to avoid expensive joins through submission -> participation.
     *
     * @param exerciseIds - ids of the exercises in the course
     * @return list of TutorLeaderboardComplaintResponses
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardComplaintResponsesDTO(
                cr.reviewer.id,
                COUNT(c),
                SUM(CAST(e.maxPoints AS double))
            )
            FROM Complaint c
                JOIN c.complaintResponse cr
                JOIN c.result r
                JOIN Exercise e ON c.exerciseId = e.id
            WHERE c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.COMPLAINT
                AND c.exerciseId IN :exerciseIds
                AND r.completionDate IS NOT NULL
                AND c.accepted IS NOT NULL
            GROUP BY cr.reviewer.id
            """)
    List<TutorLeaderboardComplaintResponsesDTO> findTutorLeaderboardComplaintResponsesByCourseId(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * Get the number of complaintResponses for all tutors assessments of an exam.
     * Uses the denormalized complaint.exerciseId to avoid expensive joins through submission -> participation.
     *
     * @param exerciseIds - ids of the exercises to consider
     * @return list of TutorLeaderboardComplaintResponses
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardComplaintResponsesDTO(
                cr.reviewer.id,
                COUNT(c),
                SUM(e.maxPoints)
            )
            FROM Complaint c
                JOIN c.complaintResponse cr
                JOIN c.result r
                JOIN Exercise e ON c.exerciseId = e.id
            WHERE c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.COMPLAINT
                AND c.exerciseId IN :exerciseIds
                AND r.completionDate IS NOT NULL
                AND c.accepted IS NOT NULL
            GROUP BY cr.reviewer.id
            """)
    List<TutorLeaderboardComplaintResponsesDTO> findTutorLeaderboardComplaintResponsesByExerciseIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    // Valid JPQL syntax. Only SCA fails to properly detect the types.
    /**
     * Get the number of Feedback Requests for all tutors assessments of a course.
     * Uses the denormalized complaint.exerciseId to avoid expensive joins through submission -> participation.
     *
     * @param exerciseIds - ids of the exercises in the course (should be filtered to only include exercises with manual assessment)
     * @return list of TutorLeaderboardMoreFeedbackRequests
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardMoreFeedbackRequestsDTO(
                r.assessor.id,
                COUNT(c),
                SUM(CASE WHEN c.accepted IS NULL THEN 1L ELSE 0L END),
                CAST(SUM(CASE WHEN c.accepted IS NULL THEN e.maxPoints ELSE 0.0 END) AS double)
            )
            FROM Complaint c
                JOIN c.result r
                JOIN Exercise e ON c.exerciseId = e.id
            WHERE c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.MORE_FEEDBACK
                AND c.exerciseId IN :exerciseIds
                AND r.completionDate IS NOT NULL
            GROUP BY r.assessor.id
            """)
    List<TutorLeaderboardMoreFeedbackRequestsDTO> findTutorLeaderboardMoreFeedbackRequestsByCourseId(@Param("exerciseIds") Collection<Long> exerciseIds);

    // Valid JPQL syntax. Only SCA fails to properly detect the types.

    /**
     * Get the number of Feedback Request Responses for all tutors assessments of a course.
     * Uses the denormalized complaint.exerciseId to avoid expensive joins through submission -> participation.
     *
     * @param exerciseIds - ids of the exercises in the course (should be filtered to only include exercises with manual assessment)
     * @return list of TutorLeaderboardAnsweredMoreFeedbackRequests
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.tutor.TutorLeaderboardAnsweredMoreFeedbackRequestsDTO(
                cr.reviewer.id,
                COUNT(c),
                SUM(e.maxPoints)
            )
            FROM Complaint c
                JOIN c.complaintResponse cr
                JOIN c.result r
                JOIN Exercise e ON c.exerciseId = e.id
            WHERE c.complaintType = de.tum.cit.aet.artemis.assessment.domain.ComplaintType.MORE_FEEDBACK
                AND c.exerciseId IN :exerciseIds
                AND r.completionDate IS NOT NULL
                AND c.accepted = TRUE
            GROUP BY cr.reviewer.id
            """)
    List<TutorLeaderboardAnsweredMoreFeedbackRequestsDTO> findTutorLeaderboardAnsweredMoreFeedbackRequestsByCourseId(@Param("exerciseIds") Collection<Long> exerciseIds);

    default Complaint findWithEagerAssessorByIdElseThrow(Long complaintId) {
        return getValueElseThrow(findByIdWithEagerAssessor(complaintId), complaintId);
    }
}
