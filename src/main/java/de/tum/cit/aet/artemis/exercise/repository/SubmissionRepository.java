package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository.JOIN_PARTICIPATION_ROW;
import static de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository.PARTICIPATION_ROW;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.assessment.dto.dashboard.ExerciseSubmissionCountsDTO;
import de.tum.cit.aet.artemis.core.dto.DueDateStat;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.dto.ExampleSubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.LockedSubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionAssessmentContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDateRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDetailRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionOwnerDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultWithAssessorRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionStaffAccessDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithParticipationRowDTO;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Spring Data repository for the Submission entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SubmissionRepository extends ArtemisJpaRepository<Submission, Long> {

    /** Constructs the columns of a submission {@code s} whose exercise is joined as {@code e}. */
    String SUBMISSION_ROW = """
            new de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO(s.id, s.submitted, s.type, s.submissionDate, TYPE(e),
                s.text, s.language, s.model, s.explanationText, s.filePath, s.commitHash, s.buildFailed)
            """;

    /** Selects the columns of a result {@code r} and its assessor. */
    String RESULT_ROW = """
            new de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO(
                r.submission.id, r.id, r.completionDate, r.successful, r.score, r.rated, r.assessmentType, r.correctionRound,
                r.hasComplaint, r.testCaseCount, r.passedTestCaseCount, r.codeIssueCount, r.exerciseId,
                assessor.id, assessor.login, assessor.firstName, assessor.lastName, assessor.imageUrl)
            """;

    /** Selects the results {@code r} with their assessors. */
    String SELECT_RESULT_ROW = "SELECT " + RESULT_ROW + """
            FROM Result r
                LEFT JOIN r.assessor assessor
            """;

    /**
     * Selects all results of the given submissions.
     *
     * @param submissionIds the submission ids
     * @return the results, ordered by id
     */
    @Query(SELECT_RESULT_ROW + """
            WHERE r.submission.id IN :submissionIds
            ORDER BY r.id
            """)
    List<SubmissionResultRowDTO> findResultRowsBySubmissionIds(@Param("submissionIds") Collection<Long> submissionIds);

    /**
     * Reads who a submission belongs to, without loading the submission entity.
     * <p>
     * Returns a row whenever the submission exists, so an empty result means "no such submission". Both fields are null
     * when the submission has no student participation, which mirrors the previous entity-based check skipping the
     * ownership comparison in that case.
     *
     * @param submissionId the id of the submission
     * @return the owning student login and team short name, if the submission exists
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.SubmissionOwnerDTO(student.login, team.shortName)
            FROM Submission submission
                LEFT JOIN StudentParticipation participation ON participation.id = submission.participation.id
                LEFT JOIN participation.student student
                LEFT JOIN participation.team team
            WHERE submission.id = :submissionId
            """)
    Optional<SubmissionOwnerDTO> findOwnerBySubmissionId(@Param("submissionId") long submissionId);

    /**
     * Reads what decides which staff members may read the assessment of a submission.
     *
     * @param submissionId the id of the submission
     * @return the course and the owner of the team, or empty if the submission does not exist
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.SubmissionStaffAccessDTO(COALESCE(exam.course.id, exercise.course.id), teamOwner.login)
            FROM Submission submission
                LEFT JOIN submission.participation participation
                LEFT JOIN participation.exercise exercise
                LEFT JOIN exercise.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
                LEFT JOIN StudentParticipation studentParticipation ON studentParticipation.id = participation.id
                LEFT JOIN studentParticipation.team team
                LEFT JOIN team.owner teamOwner
            WHERE submission.id = :submissionId
            """)
    Optional<SubmissionStaffAccessDTO> findStaffAccessById(@Param("submissionId") long submissionId);

    /**
     * Count the number of submissions for a given set of exercises.
     *
     * @param exerciseIds the ids of the exercises (e.g. all in a course)
     * @return the number of submissions in the exercises
     */
    @Query("""
            SELECT COUNT(s)
            FROM Submission s
            WHERE s.participation.exercise.id IN :exerciseIds
                AND TYPE(s.participation) IN (StudentParticipation, ProgrammingExerciseStudentParticipation)
            """)
    long countByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Count the number of submissions for a given exercise.
     *
     * @param exerciseId the id of the exercise
     * @return the number of submissions in the exercise
     */
    @Query("""
            SELECT COUNT(s)
            FROM Submission s
            WHERE s.participation.exercise.id = :exerciseId
                AND TYPE(s.participation) IN (StudentParticipation, ProgrammingExerciseStudentParticipation)
            """)
    long countByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Load submission with eager Results
     *
     * @param submissionId the submissionId
     * @return optional submission
     */
    @EntityGraph(type = LOAD, attributePaths = { "results", "results.assessor" })
    Optional<Submission> findWithEagerResultsAndAssessorById(long submissionId);

    /**
     * Reads a submission that belongs to an example participation.
     *
     * @param submissionId the id of the submission
     * @return the submission, empty if it does not exist or does not belong to an example
     */
    @Query("SELECT new de.tum.cit.aet.artemis.exercise.dto.ExampleSubmissionRowDTO(p.id, p.initializationState, " + SUBMISSION_ROW + """
            )
            FROM Submission s
                JOIN ExampleParticipation p ON p.id = s.participation.id
                JOIN p.exercise e
            WHERE s.id = :submissionId
            """)
    Optional<ExampleSubmissionRowDTO> findExampleRowById(@Param("submissionId") long submissionId);

    /**
     * Get all submissions of a participation
     *
     * @param participationId the id of the participation
     * @return a list of the participation's submissions
     */
    List<Submission> findAllByParticipationId(long participationId);

    Long countByParticipationId(long participationId);

    /**
     * Get all submissions of a participation and eagerly load results ordered by submission date in ascending order
     *
     * @param participationId the id of the participation
     * @return a list of the participation's submissions
     */
    @EntityGraph(type = LOAD, attributePaths = { "results" })
    List<Submission> findAllWithResultsByParticipationIdOrderBySubmissionDateAsc(Long participationId);

    /**
     * Get the number of currently locked submissions for a specific user in the given course. These are all submissions for which the user started, but has not yet finished the
     * assessment.
     *
     * @param userId   the id of the user
     * @param courseId the id of the course
     * @return the number of currently locked submissions for a specific user in the given course
     */
    @Query("""
            SELECT COUNT(DISTINCT s)
            FROM Submission s
                LEFT JOIN s.results r
            WHERE r.assessor.id = :userId
                AND r.completionDate IS NULL
                AND s.participation.exercise.course.id = :courseId
                AND TYPE(s.participation) IN (StudentParticipation, ProgrammingExerciseStudentParticipation)
            """)
    long countLockedSubmissionsByUserIdAndCourseId(@Param("userId") Long userId, @Param("courseId") Long courseId);

    /**
     * Get the number of currently locked submissions for a specific user in the given exam. These are all submissions for which the user started, but has not yet finished the
     * assessment.
     *
     * @param userId      the id of the user
     * @param exerciseIds the ids of the exercises
     * @return the number of currently locked submissions for a specific user in the given course
     */
    @Query("""
            SELECT COUNT(DISTINCT s)
            FROM Submission s
                LEFT JOIN s.results r
            WHERE r.assessor.id = :userId
                AND r.completionDate IS NULL
                AND s.participation.exercise.id IN :exerciseIds
                AND TYPE(s.participation) IN (StudentParticipation, ProgrammingExerciseStudentParticipation)
            """)
    long countLockedSubmissionsByUserIdAndExerciseIds(@Param("userId") Long userId, @Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * Get the number of currently locked submissions across the given exercises (used for both a course and an exam). These are all submissions for which some tutor started an
     * assessment, but has not yet finished it, i.e. an assessor is set while the completion date is still missing.
     * <p>
     * Counts via the denormalized {@code result.exerciseId} so no join through submission → participation → exercise is needed. Submissions without any result are not locked and
     * are therefore not counted. The assessments of examples have the same exercise id, so they are left out explicitly.
     *
     * @param exerciseIds the ids of the exercises
     * @return the number of currently locked submissions across the given exercises
     */
    @Query("""
            SELECT COUNT(DISTINCT r.submission.id)
            FROM Result r
            WHERE r.assessor.id IS NOT NULL
                AND r.completionDate IS NULL
                AND r.exerciseId IN :exerciseIds
                AND r.submission.id NOT IN (
                    SELECT s.id
                    FROM Submission s
                    WHERE TYPE(s.participation) = ExampleParticipation
                        AND s.participation.exercise.id IN :exerciseIds
                )
            """)
    long countLockedSubmissionsByExerciseIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * Get the number of currently locked submissions for a given exam. These are all submissions for which users started, but have not yet finished the
     * assessments.
     *
     * @param exerciseId the id of the exam
     * @return the number of currently locked submissions for a specific user in the given course
     */
    @Query("""
            SELECT COUNT(DISTINCT s)
            FROM Submission s
                LEFT JOIN s.results r
            WHERE r.assessor.id IS NOT NULL
                AND r.completionDate IS NULL
                AND s.participation.exercise.id = :exerciseId
                AND TYPE(s.participation) IN (StudentParticipation, ProgrammingExerciseStudentParticipation)
            """)
    long countLockedSubmissionsByExerciseId(@Param("exerciseId") Long exerciseId);

    /**
     * Get currently locked submissions for a specific user in the given course.
     * These are all submissions for which the user started, but has not yet finished the assessment.
     *
     * @param userId   the id of the user
     * @param courseId the id of the course
     * @return the unfinished assessments of the user in the given course together with the submissions they lock, ordered by submission
     */
    @Query("""
            SELECT submission.id, submission.submissionDate, participation.id,
                (SELECT COUNT(other.id) FROM Submission other WHERE other.participation.id = participation.id),
                exercise.id, TYPE(exercise), exercise.title, exercise.exerciseGroup.id, r.id, r.score, r.completionDate, r.correctionRound
            FROM Result r
                JOIN r.submission submission
                JOIN StudentParticipation participation ON participation.id = submission.participation.id
                JOIN participation.exercise exercise
            WHERE r.assessor.id = :userId
                AND r.completionDate IS NULL
                AND exercise.course.id = :courseId
            ORDER BY submission.id, r.id
            """)
    List<LockedSubmissionRowDTO> findLockedSubmissionsByUserIdAndCourseId(@Param("userId") long userId, @Param("courseId") long courseId);

    /**
     * Get all currently locked submissions across the given exercises (used for an exam).
     * These are all submissions for which users started, but did not yet finish the assessment.
     * <p>
     * Filters the denormalized {@code result.exerciseId} instead of walking exercise → exercise group → exam, mirroring {@link #countLockedSubmissionsByExerciseIds}.
     * The assessments of examples have the same exercise id. They do not belong to a student participation, so the join leaves them out.
     *
     * @param exerciseIds the ids of the exam's exercises
     * @return the unfinished assessments of the given exercises together with the submissions they lock, ordered by submission
     */
    @Query("""
            SELECT submission.id, submission.submissionDate, participation.id,
                (SELECT COUNT(other.id) FROM Submission other WHERE other.participation.id = participation.id),
                exercise.id, TYPE(exercise), exercise.title, exercise.exerciseGroup.id, r.id, r.score, r.completionDate, r.correctionRound
            FROM Result r
                JOIN r.submission submission
                JOIN StudentParticipation participation ON participation.id = submission.participation.id
                JOIN participation.exercise exercise
            WHERE r.assessor.id IS NOT NULL
                AND r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                AND r.completionDate IS NULL
                AND r.exerciseId IN :exerciseIds
            ORDER BY submission.id, r.id
            """)
    List<LockedSubmissionRowDTO> findLockedSubmissionsByExerciseIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * Checks if a submission for the given participation exists.
     *
     * @param participationId the id of the participation to check
     * @return true if a submission for the given participation exists, false otherwise
     */
    boolean existsByParticipationId(long participationId);

    // Each submission has exactly one participation and exercise. Count the two disjoint buckets in one pass.
    @Query("""
            SELECT COUNT(s.id) FILTER (WHERE s.submissionDate <= e.dueDate OR e.dueDate IS NULL),
                   COUNT(s.id) FILTER (WHERE e.dueDate IS NOT NULL AND s.submissionDate > e.dueDate)
            FROM Submission s
                JOIN s.participation p
                JOIN p.exercise e
            WHERE TYPE(s) IN (ModelingSubmission, TextSubmission, FileUploadSubmission)
                AND e.id IN :exerciseIds
                AND TYPE(p) IN (StudentParticipation, ProgrammingExerciseStudentParticipation)
                AND s.submitted = TRUE
                AND p.testRun = FALSE
            """)
    DueDateStat countCourseSubmissions(Set<Long> exerciseIds);

    /**
     * Count the number of in-time submissions for an exam. Only submissions for Text, Modeling and File Upload exercises are included.
     *
     * @param exerciseIds - the exercise ids for which the submissions should be counted
     * @return the number of submissions belonging to the exam id, which have the submitted flag set to true and the submission date before the exercise due date, or no exercise
     *         due date at all
     */
    @Query("""
            SELECT COUNT(DISTINCT submission)
            FROM Submission submission
            WHERE TYPE(submission) IN (ModelingSubmission, TextSubmission, FileUploadSubmission)
                AND submission.participation.exercise.id IN :exerciseIds
                AND TYPE(submission.participation) IN (StudentParticipation, ProgrammingExerciseStudentParticipation)
                AND submission.submitted = TRUE
                AND submission.participation.testRun = FALSE
            """)
    long countByExerciseIdsSubmittedSubmissionsIgnoreTestRuns(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * @param exerciseId the exercise id we are interested in
     * @return the number of submissions belonging to the exercise id, which have the submitted flag set to true and the submission date before the exercise due date, or no
     *         exercise due date at all
     */
    @Query("""
            SELECT COUNT(DISTINCT p)
            FROM StudentParticipation p
                JOIN p.exercise e
                JOIN p.submissions s
            WHERE e.id = :exerciseId
                AND s.submitted = TRUE
                AND (e.dueDate IS NULL OR s.submissionDate <= e.dueDate)
            """)
    long countByExerciseIdSubmittedBeforeDueDate(@Param("exerciseId") long exerciseId);

    /**
     * Should be used for exam dashboard to ignore test run submissions
     *
     * @param exerciseId the exercise id we are interested in
     * @return the number of submissions belonging to the exercise id, which have the submitted flag set to true and the submission date before the exercise due date, or no
     *         exercise due date at all
     */
    @Query("""
            SELECT COUNT(DISTINCT p)
            FROM StudentParticipation p
                JOIN p.submissions s
                JOIN p.exercise e
            WHERE e.id = :exerciseId
                AND p.testRun = FALSE
                AND s.submitted = TRUE
                AND (e.dueDate IS NULL OR s.submissionDate <= e.dueDate)
            """)
    long countByExerciseIdSubmittedBeforeDueDateIgnoreTestRuns(@Param("exerciseId") long exerciseId);

    // ProgrammingExercise defaults a missing assessment type to AUTOMATIC. Other non-quiz exercises do not.
    @Query("""
            SELECT COUNT(DISTINCT p)
            FROM StudentParticipation p
                JOIN p.submissions s
                JOIN p.exercise e
            WHERE e.id IN :exerciseIds
                AND TYPE(e) <> QuizExercise
                AND (e.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                    OR (e.assessmentType IS NULL AND TYPE(e) <> ProgrammingExercise))
                AND p.testRun = FALSE
                AND s.submitted = TRUE
                AND (e.dueDate IS NULL OR s.submissionDate <= e.dueDate)
            """)
    long countSubmittedForManualAssessment(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * A participation can count once on time and once late, regardless of how many attempts it contains.
     *
     * @param exerciseIds non-programming exercises in the dashboard
     * @return distinct participation counts per exercise with submitted attempts
     */
    @Query("""
            SELECT e.id, COUNT(DISTINCT p.id) FILTER (WHERE e.dueDate IS NULL OR s.submissionDate <= e.dueDate),
                   COUNT(DISTINCT p.id) FILTER (WHERE s.submissionDate > e.dueDate)
            FROM StudentParticipation p
                JOIN p.submissions s
                JOIN p.exercise e
            WHERE e.id IN :exerciseIds AND p.testRun = FALSE AND s.submitted = TRUE
            GROUP BY e.id
            """)
    List<ExerciseSubmissionCountsDTO> countSubmittedParticipationsByExercise(Set<Long> exerciseIds);

    /**
     * Selects the submissions of all participations in an exercise, only with the columns that decide which one is the latest.
     *
     * @param exerciseId      the exercise id
     * @param includeTestRuns whether to include the submissions of test runs
     * @return one row per submission, ordered by participation
     */
    @Query("""
            SELECT p.id, s.id, s.submissionDate, s.submitted
            FROM StudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.id = :exerciseId
                AND (:includeTestRuns = TRUE OR p.testRun = FALSE)
            ORDER BY p.id, s.id
            """)
    List<SubmissionDateRowDTO> findSubmissionDatesByExerciseId(@Param("exerciseId") long exerciseId, @Param("includeTestRuns") boolean includeTestRuns);

    /**
     * Selects submissions with their content, their participation and its student or team.
     *
     * @param submissionIds the ids of submissions of student participations
     * @return the submissions, ordered by id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.SubmissionWithParticipationRowDTO(
            """ + SUBMISSION_ROW + ", " + PARTICIPATION_ROW + """
            )
            FROM Submission s
                JOIN StudentParticipation p ON p.id = s.participation.id
                JOIN p.exercise e
            """ + JOIN_PARTICIPATION_ROW + """
            WHERE s.id IN :submissionIds
            ORDER BY s.id
            """)
    List<SubmissionWithParticipationRowDTO> findRowsWithParticipationByIds(@Param("submissionIds") Collection<Long> submissionIds);

    /**
     * Selects the submissions of the given participations, only with the columns that decide which one is the latest.
     *
     * @param participationIds the participation ids
     * @return one row per submission, ordered by participation
     */
    @Query("""
            SELECT s.participation.id, s.id, s.submissionDate, s.submitted
            FROM Submission s
            WHERE s.participation.id IN :participationIds
            ORDER BY s.participation.id, s.id
            """)
    List<SubmissionDateRowDTO> findSubmissionDatesByParticipationIds(@Param("participationIds") Collection<Long> participationIds);

    /**
     * Selects all submissions of the given student participations with their content.
     *
     * @param participationIds the ids of student participations
     * @return the submissions, ordered by id
     */
    @Query("SELECT new de.tum.cit.aet.artemis.exercise.dto.SubmissionDetailRowDTO(p.id, " + SUBMISSION_ROW + """
            , s.scoreInPoints, s.quizBatch)
            FROM Submission s
                JOIN StudentParticipation p ON p.id = s.participation.id
                JOIN p.exercise e
            WHERE p.id IN :participationIds
            ORDER BY s.id
            """)
    List<SubmissionDetailRowDTO> findDetailRowsByParticipationIds(@Param("participationIds") Collection<Long> participationIds);

    /**
     * Selects all submissions of a student participation.
     *
     * @param participationId the id of the participation
     * @return the submissions, ordered by id
     */
    @Query("SELECT " + SUBMISSION_ROW + """
            FROM Submission s
                JOIN StudentParticipation p ON p.id = s.participation.id
                JOIN p.exercise e
            WHERE p.id = :participationId
            ORDER BY s.id
            """)
    List<SubmissionRowDTO> findRowsByParticipationId(@Param("participationId") long participationId);

    /**
     * Selects one submission of a student participation.
     *
     * @param submissionId the id of the submission
     * @return the submission
     */
    @Query("SELECT " + SUBMISSION_ROW + """
            FROM Submission s
                JOIN StudentParticipation p ON p.id = s.participation.id
                JOIN p.exercise e
            WHERE s.id = :submissionId
            """)
    Optional<SubmissionRowDTO> findRowById(@Param("submissionId") long submissionId);

    /**
     * Selects all results of the given submissions with everything the submission details report about the assessors.
     *
     * @param submissionIds the submission ids
     * @return the results, ordered by id
     */
    @Query("SELECT new de.tum.cit.aet.artemis.exercise.dto.SubmissionResultWithAssessorRowDTO(" + RESULT_ROW + """
            , new de.tum.cit.aet.artemis.exercise.dto.ParticipantUserDTO(assessor.id, assessor.createdDate, assessor.login, assessor.firstName, assessor.lastName, assessor.email,
                    assessor.imageUrl, assessor.activated, assessor.langKey, assessor.internal, assessor.isTestUser, assessor.deleted))
            FROM Result r
                LEFT JOIN r.assessor assessor
            WHERE r.submission.id IN :submissionIds
            ORDER BY r.id
            """)
    List<SubmissionResultWithAssessorRowDTO> findResultRowsWithAssessorBySubmissionIds(@Param("submissionIds") Collection<Long> submissionIds);

    /**
     * Selects the results a tutor has assessed in an exercise, without the assessments of test runs.
     *
     * @param exerciseId the exercise id
     * @param assessorId the id of the assessor
     * @return the results of the assessor, ordered by id
     */
    @Query(SELECT_RESULT_ROW + """
                JOIN StudentParticipation p ON p.id = r.submission.participation.id
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND assessor.id = :assessorId
            ORDER BY r.id
            """)
    List<SubmissionResultRowDTO> findResultRowsByExerciseIdAndAssessorId(@Param("exerciseId") long exerciseId, @Param("assessorId") long assessorId);

    /**
     * Selects the results of the latest submissions in an exam exercise that either belong to the given assessor or have no assessor, such as the results of builds.
     * Participations without any submitted submission and test runs are left out.
     *
     * @param exerciseId the exercise id
     * @param assessorId the id of the assessor
     * @return the results, ordered by id
     */
    @Query(SELECT_RESULT_ROW + """
                JOIN r.submission s
                JOIN StudentParticipation p ON p.id = s.participation.id
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND s.id = (SELECT MAX(latest.id) FROM Submission latest WHERE latest.participation.id = p.id)
                AND EXISTS (SELECT 1 FROM Submission submitted WHERE submitted.participation.id = p.id AND submitted.submitted = TRUE)
                AND (assessor.id = :assessorId OR assessor.id IS NULL)
            ORDER BY r.id
            """)
    List<SubmissionResultRowDTO> findExamResultRowsByExerciseIdAndAssessorId(@Param("exerciseId") long exerciseId, @Param("assessorId") long assessorId);

    @Query("""
            SELECT DISTINCT submission
            FROM Submission submission
                LEFT JOIN FETCH submission.results r
                LEFT JOIN FETCH r.feedbacks f
                LEFT JOIN FETCH r.assessor
                LEFT JOIN FETCH r.assessmentNote
            WHERE submission.id = :submissionId
            """)
    Optional<Submission> findWithEagerResultAndFeedbackAndAssessmentNoteById(@Param("submissionId") long submissionId);

    /**
     * Initializes a new text, modeling or file upload submission (depending on the type of the given exercise), connects it with the given participation and stores it in the
     * database.
     *
     * @param participation  the participation for which the submission should be initialized
     * @param exercise       the corresponding exercise, should be either a text, modeling or file upload exercise, otherwise it will instantly return and not do anything
     * @param submissionType type for the submission to be initialized
     * @return a new submission for the given type connected to the given participation
     */
    default Submission initializeSubmission(Participation participation, Exercise exercise, SubmissionType submissionType) {
        Submission submission = switch (exercise) {
            case ProgrammingExercise ignored -> new ProgrammingSubmission();
            case ModelingExercise ignored -> new ModelingSubmission();
            case TextExercise ignored -> new TextSubmission();
            case FileUploadExercise ignored -> new FileUploadSubmission();
            case QuizExercise ignored -> new QuizSubmission();
            case null, default -> throw new RuntimeException("Unsupported exercise type: " + exercise);
        };

        submission.setType(submissionType);
        submission.setParticipation(participation);
        submission = save(submission);
        participation.addSubmission(submission);
        return submission;
    }

    /**
     * Count number of submissions for exercise.
     *
     * @param exerciseId the exercise id we are interested in
     * @return the number of submissions belonging to the exercise id, which have the submitted flag set to true, separated into before and after the due date
     */
    default DueDateStat countSubmissionsForExercise(long exerciseId) {
        return new DueDateStat(countByExerciseIdSubmittedBeforeDueDateIgnoreTestRuns(exerciseId), 0L);
    }

    /**
     * Get the submission with the given id from the database. The submission is loaded together with its result, the feedback of the result, the assessor of the
     * result and the assessment note of the result.
     *
     * @param submissionId the id of the submission that should be loaded from the database
     * @return the submission with the given id
     * @throws EntityNotFoundException if no submission could be found for the given id
     */
    default Submission findOneWithEagerResultAndFeedbackAndAssessmentNote(long submissionId) {
        return getValueElseThrow(this.findWithEagerResultAndFeedbackAndAssessmentNoteById(submissionId), submissionId);
    }

    /**
     * Get the submission with the given id from the database. The submission is loaded together with its results and the assessors.
     *
     * @param submissionId the id of the submission that should be loaded from the database
     * @return the submission with the given id
     * @throws EntityNotFoundException if no submission could be found for the given id
     */
    default Submission findByIdWithResultsElseThrow(long submissionId) {
        return getValueElseThrow(findWithEagerResultsAndAssessorById(submissionId), submissionId);
    }

    /**
     * Gets all latest submitted Submissions, only one per participation
     *
     * @param exerciseId the ID of the exercise
     * @param pageable   the pagination information for the query
     * @return Page of Submissions
     */
    @Query("""
            SELECT s
            FROM Submission s
            WHERE s.participation.exercise.id = :exerciseId
                AND TYPE(s.participation) IN (StudentParticipation, ProgrammingExerciseStudentParticipation)
                AND s.submitted = TRUE
                AND s.submissionDate = (
                    SELECT MAX(s2.submissionDate)
                    FROM Submission s2
                    WHERE s2.participation.id = s.participation.id
                        AND s2.submitted = TRUE
                )
            """)
    Page<Submission> findLatestSubmittedSubmissionsByExerciseId(@Param("exerciseId") long exerciseId, Pageable pageable);

    /**
     * GChecks if unassessed Quiz Submissions exist for the given exam
     *
     * @param examId the ID of the exam
     * @return boolean indicating if there are unassessed Quiz Submission
     */
    @Query("""
            SELECT COUNT(p.exercise) > 0
            FROM StudentParticipation p
                JOIN p.submissions s
                LEFT JOIN s.results r
            WHERE p.exercise.exerciseGroup.exam.id = :examId
                AND p.testRun IS FALSE
                AND TYPE(s) = QuizSubmission
                AND s.submitted IS TRUE
                AND r.id IS NULL
            """)
    boolean existsUnassessedQuizzesByExamId(@Param("examId") long examId);

    /**
     * Checks if unsubmitted text and modeling submissions exist for the exam with the given id
     *
     * @param examId the ID of the exam
     * @return boolean indicating if there are unsubmitted text and modelling submissions
     */
    @Query("""
            SELECT COUNT(p.exercise) > 0
            FROM StudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.exerciseGroup.exam.id = :examId
                AND p.testRun IS FALSE
                AND TYPE(s) IN (TextSubmission, ModelingSubmission)
                AND (s.submitted IS NULL OR s.submitted IS FALSE)
                AND s.submissionDate IS NULL
            """)
    boolean existsUnsubmittedExercisesByExamId(@Param("examId") long examId);

    /**
     * Find the manual exercises for which a student or one of their teams has submitted work.
     *
     * @param exerciseIds manual exercises to consider
     * @param userId      student whose individual and team submissions to check
     * @return exercise IDs with at least one submitted attempt
     */
    @Query("""
            SELECT p.exercise.id
            FROM StudentParticipation p
            WHERE p.student.id = :userId AND p.exercise.id IN :exerciseIds
                AND EXISTS (SELECT 1 FROM Submission s WHERE s.participation = p AND s.submitted = TRUE)
            UNION
            SELECT p.exercise.id
            FROM StudentParticipation p
                JOIN p.team.students student
            WHERE student.id = :userId AND p.exercise.id IN :exerciseIds
                AND EXISTS (SELECT 1 FROM Submission s WHERE s.participation = p AND s.submitted = TRUE)
            """)
    Set<Long> findSubmittedExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds, @Param("userId") long userId);

    @Query("""
            SELECT MAX(s.id)
            FROM Submission s
            WHERE s.participation.id = :participationId
            """)
    Optional<Long> findLatestSubmissionIdByParticipationId(long participationId);

    @Query("""
            SELECT p.id, p.exercise.id, TYPE(s) = ProgrammingSubmission, EXISTS (SELECT r.id FROM Result r WHERE r.submission.id = s.id),
                   COALESCE(TREAT(p AS StudentParticipation).testRun, FALSE)
            FROM Submission s
                LEFT JOIN s.participation p
            WHERE s.id = :submissionId
            """)
    Optional<SubmissionAssessmentContextDTO> findAssessmentContext(long submissionId);

    @EntityGraph(attributePaths = { "results" })
    List<Submission> findExamSubmissionsByIdIn(Set<Long> ids);

    /**
     * Selects a submission with the ids of its participation and exercise.
     *
     * @param submissionId the submission id
     * @return the submission, or empty if it does not exist or does not belong to an exercise
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.SubmissionWithParticipationDTO(s.id,
                new de.tum.cit.aet.artemis.exercise.dto.ParticipationWithExerciseDTO(p.id, new de.tum.cit.aet.artemis.exercise.dto.ExerciseDTO(e.id, TYPE(e))))
            FROM Submission s
                JOIN s.participation p
                JOIN p.exercise e
            WHERE s.id = :submissionId
            """)
    Optional<SubmissionWithParticipationDTO> findWithParticipationById(@Param("submissionId") long submissionId);
}
