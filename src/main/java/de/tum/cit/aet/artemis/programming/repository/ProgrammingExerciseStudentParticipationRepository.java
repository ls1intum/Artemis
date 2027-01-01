package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationAccessDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.dto.ArchiveParticipationDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildConfigAdvancedSettingsProjectionDTO;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.dto.ParticipationBuildTriggerDTO;
import de.tum.cit.aet.artemis.programming.dto.ParticipationRepositoryUriDTO;
import de.tum.cit.aet.artemis.programming.dto.ParticipationSubmissionDateDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseDetailsDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingResultRowDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionRowDTO;
import de.tum.cit.aet.artemis.programming.dto.RepoNameProgrammingStudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.dto.StudentParticipationRowDTO;
import de.tum.cit.aet.artemis.programming.dto.StudentRepositoryExportDTO;

/**
 * Spring Data JPA repository for the Participation entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ProgrammingExerciseStudentParticipationRepository extends ArtemisJpaRepository<ProgrammingExerciseStudentParticipation, Long> {

    record CommitResult(String commitHash, long submissionId, SubmissionType submissionType, Boolean submitted, ZonedDateTime submissionDate, boolean buildFailed, long resultId,
            ZonedDateTime completionDate, Boolean successful, Double score, Boolean rated, AssessmentType assessmentType, Integer testCaseCount, Integer passedTestCaseCount,
            Integer codeIssueCount) {
    }

    // Only completed builds, Athena feedback and released assessments can supply a badge. Use Athena only when the commit has no released grade or completed build.
    @Query("""
            SELECT s.commitHash, s.id, s.type, s.submitted, s.submissionDate, s.buildFailed,
                r.id, r.completionDate, r.successful, r.score, r.rated, r.assessmentType, r.testCaseCount, r.passedTestCaseCount, r.codeIssueCount
            FROM ProgrammingSubmission s
                JOIN s.results r
            WHERE s.participation.id = :participationId AND s.commitHash IS NOT NULL
                AND (r.assessmentType = AUTOMATIC_ATHENA OR (r.completionDate IS NOT NULL AND (r.assessmentType = AUTOMATIC OR :assessmentReleased = TRUE)))
            ORDER BY CASE WHEN r.assessmentType = AUTOMATIC_ATHENA THEN 1 ELSE 0 END, r.id DESC
            """)
    List<CommitResult> findCommitResults(long participationId, boolean assessmentReleased);

    record VisibleTestCount(long resultId, long total, long passed) {
    }

    // Match FeedbackItemDTO.filterForStudents for typed tests and legacy automatic test feedback, without loading messages.
    @Query("""
            SELECT tests.resultId, COUNT(*), SUM(CASE WHEN tests.positive = TRUE THEN 1L ELSE 0L END)
            FROM (
                SELECT f.result.id AS resultId, f.positive AS positive, (tc.visibility = AFTER_DUE_DATE) AS delayed, f.result.assessmentType AS assessmentType
                FROM TestCaseFeedback f LEFT JOIN f.testCase tc
                WHERE f.result.id IN :resultIds AND (tc.visibility IS NULL OR tc.visibility <> NEVER)
                UNION ALL
                SELECT f.result.id AS resultId, f.positive AS positive, (f.visibility = AFTER_DUE_DATE) AS delayed, f.result.assessmentType AS assessmentType
                FROM Feedback f
                WHERE f.result.id IN :resultIds AND f.type = AUTOMATIC AND (f.visibility IS NULL OR f.visibility <> NEVER)
                    AND (f.text IS NULL OR (f.text NOT LIKE :scaPattern AND f.text NOT LIKE :policyPattern))
            ) tests
            WHERE tests.delayed IS NOT TRUE
                OR CASE WHEN tests.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC THEN :hideAutomatic ELSE :hideManual END = FALSE
            GROUP BY tests.resultId
            """)
    List<VisibleTestCount> countVisibleTests(Collection<Long> resultIds, boolean hideAutomatic, boolean hideManual, String scaPattern, String policyPattern);

    record BuildAccess(Long courseId, boolean owner) {
    }

    @Query("""
            SELECT COALESCE(e.course.id, exam.course.id), ((student.id IS NOT NULL AND student.login = :login) OR (student.id IS NULL AND teammate.id IS NOT NULL))
            FROM ProgrammingExerciseStudentParticipation p
                JOIN p.exercise e
                LEFT JOIN e.exerciseGroup eg
                LEFT JOIN eg.exam exam
                LEFT JOIN p.student student
                LEFT JOIN p.team team
                LEFT JOIN team.students teammate ON teammate.login = :login
            WHERE p.id = :participationId
            """)
    Optional<BuildAccess> findBuildAccess(long participationId, String login);

    /**
     * Reads what the archiving needs to know about the repositories of the participations of an exercise, without loading the participations.
     *
     * @param exerciseId the exercise
     * @return the repository URI, practice flag and individual due date of each participation that has a repository
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ArchiveParticipationDTO(p.id, p.repositoryUri, p.testRun, p.individualDueDate)
            FROM ProgrammingExerciseStudentParticipation p
            WHERE p.exercise.id = :exerciseId
                AND p.repositoryUri IS NOT NULL
            """)
    List<ArchiveParticipationDTO> findArchiveParticipationsByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Rechecks the participations whose repositories were just archived.
     *
     * @param exerciseId the exercise to which the participations must belong
     * @param ids        the participation IDs to recheck
     * @return the current archive data for matching participations that still have a repository
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ArchiveParticipationDTO(p.id, p.repositoryUri, p.testRun, p.individualDueDate)
            FROM ProgrammingExerciseStudentParticipation p
            WHERE p.exercise.id = :exerciseId AND p.id IN :ids AND p.repositoryUri IS NOT NULL
            """)
    List<ArchiveParticipationDTO> findArchiveParticipationsByIds(long exerciseId, Collection<Long> ids);

    @EntityGraph(type = LOAD, attributePaths = { "submissions.results", "exercise", "team.students" })
    List<ProgrammingExerciseStudentParticipation> findWithResultsAndExerciseAndTeamStudentsByBuildPlanId(String buildPlanId);

    @Query("""
            SELECT DISTINCT p
            FROM ProgrammingExerciseStudentParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
            WHERE p.buildPlanId IS NOT NULL
                AND (p.student IS NOT NULL OR p.team IS NOT NULL)
            """)
    List<ProgrammingExerciseStudentParticipation> findAllWithBuildPlanIdWithResults();

    @EntityGraph(type = LOAD, attributePaths = { "submissions" })
    Optional<ProgrammingExerciseStudentParticipation> findWithSubmissionsById(long participationId);

    @EntityGraph(type = LOAD, attributePaths = { "submissions" })
    Optional<ProgrammingExerciseStudentParticipation> findWithSubmissionsByRepositoryUri(String repositoryUri);

    default ProgrammingExerciseStudentParticipation findWithSubmissionsByRepositoryUriElseThrow(String repositoryUri) {
        return getValueElseThrow(findWithSubmissionsByRepositoryUri(repositoryUri));
    }

    /**
     * Reads the participation behind a repository for the access checks. This runs on every fetch and every push.
     *
     * @param repositoryUri the uri of the repository, without the git service suffix
     * @return the participation, or empty if no student repository has that uri
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ParticipationAccessDTO(p.id, p.testRun, p.individualDueDate, s.id, s.login, t.id)
            FROM ProgrammingExerciseStudentParticipation p
                LEFT JOIN p.student s
                LEFT JOIN p.team t
            WHERE p.repositoryUri = :repositoryUri
            """)
    Optional<ParticipationAccessDTO> findAccessByRepositoryUri(@Param("repositoryUri") String repositoryUri);

    /**
     * The participation behind a repository as a client shows it, with the values the access checks need.
     *
     * @param access         the owner of the participation
     * @param exerciseAccess the course, the dates and the assessment of the exercise
     * @param participation  the response
     */
    record ParticipationOfRepository(ParticipationAccessDTO access, GitRepositoryAccessDTO exerciseAccess, RepoNameProgrammingStudentParticipationDTO participation) {
    }

    /**
     * Reads the participation behind a repository with its exercise and course.
     *
     * @param repositoryUri the uri of the repository, without the git service suffix
     * @return the participation, or empty if no student repository has that uri
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository$ParticipationOfRepository(
                new de.tum.cit.aet.artemis.exercise.dto.ParticipationAccessDTO(p.id, p.testRun, p.individualDueDate, s.id, s.login, t.id),
                new de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO(
                    e.id, c.id, c.endDate, e.mode, e.allowOfflineIde, e.startDate, e.releaseDate, e.dueDate, e.assessmentType, exam.id, exam.startDate, exam.examMode),
                new de.tum.cit.aet.artemis.programming.dto.RepoNameProgrammingStudentParticipationDTO(
                    p.id, p.individualDueDate, s.firstName, s.lastName, s.login, t.name, t.shortName, p.repositoryUri, p.buildPlanId, p.branch,
                    new de.tum.cit.aet.artemis.programming.dto.RepoNameProgrammingStudentParticipationDTO$RepoNameProgrammingExerciseDTO(
                        e.id, e.problemStatement, e.title, e.shortName, e.releaseDate, e.startDate, e.dueDate, e.assessmentDueDate, e.maxPoints, e.bonusPoints, e.assessmentType,
                        e.allowComplaintsForAutomaticAssessments, e.difficulty, e.mode, e.includedInOverallScore, e.exampleSolutionPublicationDate,
                        new de.tum.cit.aet.artemis.programming.dto.RepoNameProgrammingStudentParticipationDTO$RepoNameCourseDTO(c.id, c.title, c.shortName),
                        e.projectKey, e.programmingLanguage, e.showTestNamesToStudents)))
            FROM ProgrammingExerciseStudentParticipation p
                JOIN ProgrammingExercise e ON e.id = p.exercise.id
                LEFT JOIN e.exerciseGroup g
                LEFT JOIN g.exam exam
                JOIN Course c ON c.id = COALESCE(e.course.id, exam.course.id)
                LEFT JOIN p.student s
                LEFT JOIN p.team t
            WHERE p.repositoryUri = :repositoryUri
            """)
    Optional<ParticipationOfRepository> findWithExerciseByRepositoryUri(@Param("repositoryUri") String repositoryUri);

    /**
     * The id of the student participation a repository uri belongs to.
     *
     * <p>
     * Reads one column and loads no entity, for callers that only have to point at the participation, such as an access
     * log entry being attributed to a repository.
     *
     * @param repositoryUri the uri of the repository, without the git service suffix
     * @return the id of the participation, or empty if no repository has that uri
     */
    @Query("""
            SELECT participation.id
            FROM ProgrammingExerciseStudentParticipation participation
            WHERE participation.repositoryUri = :repositoryUri
            """)
    Optional<Long> findIdByRepositoryUri(@Param("repositoryUri") String repositoryUri);

    @Query("""
            SELECT DISTINCT participation
            FROM ProgrammingExerciseStudentParticipation participation
                LEFT JOIN FETCH participation.team team
                LEFT JOIN FETCH team.students student
            WHERE participation.exercise.id = :exerciseId
                AND student.id = :studentId
            """)
    Optional<ProgrammingExerciseStudentParticipation> findTeamParticipationByExerciseIdAndStudentId(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    @EntityGraph(type = LOAD, attributePaths = { "submissions", "team.students" })
    List<ProgrammingExerciseStudentParticipation> findWithSubmissionsAndTeamStudentsByExerciseId(long exerciseId);

    /**
     * Returns what a build trigger reads off every participation of the exercise that has something to build.
     * <p>
     * Only the newest submission of each participation is considered, and a participation without any submission is
     * left out entirely because triggering it is a no-op.
     * <p>
     * The projection is deliberate. Loading the participations as entities makes Hibernate resolve their eager student
     * association with one query per participation, so an exercise with a thousand participations costs a thousand and
     * two queries and ships a full user row, password hash included, for each of them. This is one query and holds only
     * the columns the trigger looks at.
     *
     * @param exerciseId the exercise whose participations should be triggered
     * @return the trigger inputs of every participation of the exercise that has a submission
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ParticipationBuildTriggerDTO(
                participation.id, participation.repositoryUri, participation.buildPlanId, participation.branch,
                participation.initializationState, participation.individualDueDate, participation.testRun,
                student.id, student.login, team.id,
                submission.id, submission.type, submission.submissionDate, submission.commitHash,
                submission.submitted, submission.buildFailed)
            FROM ProgrammingExerciseStudentParticipation participation
                LEFT JOIN participation.student student
                LEFT JOIN participation.team team
                JOIN TREAT (participation.submissions AS ProgrammingSubmission) submission
            WHERE participation.exercise.id = :exerciseId
                AND submission.id = (SELECT MAX(s2.id)
                                     FROM participation.submissions s2)
            """)
    List<ParticipationBuildTriggerDTO> findBuildTriggerDataByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Returns what a build trigger reads off the given participations, but only for those that belong to the given
     * exercise and have something to build.
     * <p>
     * Only the newest submission of each participation is considered. The caller triggers a build for that one, so
     * fetching every submission a student ever pushed in order to read the last one is a lot of rows for nothing: on
     * the "trigger all failed builds" path that would be every push of every selected participation. Participations
     * without any submission are left out because triggering them is a no-op.
     * <p>
     * Newest means the highest id, which is how the exercise-wide query above has always picked it. This path used to
     * load every submission and pick the newest in memory, where {@link de.tum.cit.aet.artemis.exercise.domain.Submission}
     * orders by submission date and falls back to the id. The two only disagree when a submission carries a date that
     * is older than that of a submission inserted before it, which is why the id is the more direct answer to "the
     * commit that was pushed last".
     *
     * @param exerciseId       is used as a filter for the found participations
     * @param participationIds the participations to retrieve
     * @return the trigger inputs of the requested participations that belong to the exercise and have a submission
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ParticipationBuildTriggerDTO(
                participation.id, participation.repositoryUri, participation.buildPlanId, participation.branch,
                participation.initializationState, participation.individualDueDate, participation.testRun,
                student.id, student.login, team.id,
                submission.id, submission.type, submission.submissionDate, submission.commitHash,
                submission.submitted, submission.buildFailed)
            FROM ProgrammingExerciseStudentParticipation participation
                LEFT JOIN participation.student student
                LEFT JOIN participation.team team
                JOIN TREAT (participation.submissions AS ProgrammingSubmission) submission
            WHERE participation.exercise.id = :exerciseId
                AND participation.id IN :participationIds
                AND submission.id = (SELECT MAX(s2.id)
                                     FROM participation.submissions s2)
            """)
    List<ParticipationBuildTriggerDTO> findBuildTriggerDataByExerciseIdAndParticipationIds(@Param("exerciseId") long exerciseId,
            @Param("participationIds") Collection<Long> participationIds);

    /**
     * Finds the next batch of assignment repositories of the exercises with a due date in the given range, ordered by participation id.
     * <p>
     * The batches are read with keyset pagination: the next call passes the id of the last participation of the previous batch. Offset pagination without an order
     * could return a participation twice or skip it between two pages, needed a count query for every full page, and read and discarded all rows of the earlier pages.
     * The participation is the root of the query and not reached with {@code TREAT} from the exercise: {@code TREAT} wraps the id in a discriminator {@code CASE}, which
     * keeps PostgreSQL from reading the primary key index in order.
     *
     * @param earliestDate the start of the due date range
     * @param latestDate   the end of the due date range
     * @param afterId      only participations with a greater id are returned, 0 for the first batch
     * @param pageable     only used to limit the size of the batch
     * @return at most {@code pageable.getPageSize()} repositories, ordered by participation id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ParticipationRepositoryUriDTO(pa.id, pa.repositoryUri)
            FROM ProgrammingExerciseStudentParticipation pa
                JOIN pa.exercise pe
            WHERE pa.repositoryUri IS NOT NULL
                AND pe.dueDate BETWEEN :earliestDate AND :latestDate
                AND pa.id > :afterId
            ORDER BY pa.id ASC
            """)
    List<ParticipationRepositoryUriDTO> findRepositoryUrisByCourseExerciseDueDateBetween(@Param("earliestDate") ZonedDateTime earliestDate,
            @Param("latestDate") ZonedDateTime latestDate, @Param("afterId") long afterId, Pageable pageable);

    /**
     * Finds the next batch of assignment repositories of the exams that ended in the given range, ordered by participation id, with the keyset pagination described at
     * {@link #findRepositoryUrisByCourseExerciseDueDateBetween}.
     *
     * @param earliestDate the start of the exam end date range
     * @param latestDate   the end of the exam end date range
     * @param afterId      only participations with a greater id are returned, 0 for the first batch
     * @param pageable     only used to limit the size of the batch
     * @return at most {@code pageable.getPageSize()} repositories, ordered by participation id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ParticipationRepositoryUriDTO(pa.id, pa.repositoryUri)
            FROM ProgrammingExerciseStudentParticipation pa
                JOIN pa.exercise pe
                JOIN pe.exerciseGroup eg
                JOIN eg.exam exam
            WHERE pa.repositoryUri IS NOT NULL
                AND exam.endDate BETWEEN :earliestDate AND :latestDate
                AND pa.id > :afterId
            ORDER BY pa.id ASC
            """)
    List<ParticipationRepositoryUriDTO> findRepositoryUrisByExamExercisesEndDateBetween(@Param("earliestDate") ZonedDateTime earliestDate,
            @Param("latestDate") ZonedDateTime latestDate, @Param("afterId") long afterId, Pageable pageable);

    @Query("""
            SELECT participation
            FROM ProgrammingExerciseStudentParticipation participation
                LEFT JOIN FETCH participation.submissions
            WHERE participation.exercise.id = :exerciseId
                AND participation.student.id = :studentId
            ORDER BY participation.testRun ASC
            """)
    List<ProgrammingExerciseStudentParticipation> findAllWithSubmissionsByExerciseIdAndStudentId(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    @Query("""
            SELECT p.id, s.id, s.submissionDate
            FROM ProgrammingExerciseStudentParticipation p
                LEFT JOIN p.submissions s
            WHERE p.exercise.id = :exerciseId
                AND p.student.id = :studentId
            ORDER BY p.testRun ASC, p.id ASC
            """)
    List<ParticipationSubmissionDateDTO> findSubmissionDatesForStudent(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    @Query("""
            SELECT p.id, s.id, s.submissionDate
            FROM ProgrammingExerciseStudentParticipation p
                JOIN p.team.students student
                LEFT JOIN p.submissions s
            WHERE p.exercise.id = :exerciseId
                AND student.id = :studentId
            ORDER BY p.testRun ASC, p.id ASC
            """)
    List<ParticipationSubmissionDateDTO> findSubmissionDatesForTeamMember(@Param("exerciseId") long exerciseId, @Param("studentId") long studentId);

    /**
     * Pick the preferred participation before considering its submissions. Only the selected submission needs its graph loaded.
     *
     * @param exerciseId exercise being discussed
     * @param studentId  student chatting about the exercise
     * @param teamMode   whether to resolve participation through team membership
     * @return the latest submission id, empty if the selected participation has no submissions
     */
    default Optional<Long> findLatestSubmissionIdForStudent(long exerciseId, long studentId, boolean teamMode) {
        var dates = teamMode ? findSubmissionDatesForTeamMember(exerciseId, studentId) : findSubmissionDatesForStudent(exerciseId, studentId);
        if (dates.isEmpty()) {
            return Optional.empty();
        }
        long participationId = dates.getLast().participationId();
        return dates.stream().filter(row -> row.participationId() == participationId && row.submissionId() != null)
                .max((a, b) -> Submission.compareSubmissionDates(a.submissionDate(), a.submissionId(), b.submissionDate(), b.submissionId()))
                .map(ParticipationSubmissionDateDTO::submissionId);
    }

    @EntityGraph(type = LOAD, attributePaths = "team.students")
    Optional<ProgrammingExerciseStudentParticipation> findWithTeamStudentsById(long participationId);

    default ProgrammingExerciseStudentParticipation findWithTeamStudentsByIdElseThrow(long participationId) {
        return getValueElseThrow(findWithTeamStudentsById(participationId), participationId);
    }

    /**
     * Remove the build plan id from all participations of the given exercise.
     * This is used when the build plan is changed for an exercise, and we want to remove the old build plan id from all participations.
     * By deleting the build plan in the CI platform and unsetting the build plan id in the participations, the build plan is effectively removed
     * and will be regenerated/recreated on the next submission.
     *
     * @param exerciseId the id of the exercise for which the build plan id should be removed
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ProgrammingExerciseStudentParticipation p
            SET p.buildPlanId = NULL, p.initializationState = de.tum.cit.aet.artemis.exercise.domain.InitializationState.INACTIVE
            WHERE p.exercise.id = :#{#exerciseId}
                AND p.initializationState = de.tum.cit.aet.artemis.exercise.domain.InitializationState.INITIALIZED
            """)
    void unsetBuildPlanIdForExercise(@Param("exerciseId") Long exerciseId);

    @Query("""
            SELECT p.id
            FROM ProgrammingExerciseStudentParticipation p
                LEFT JOIN p.student s
                LEFT JOIN p.team t
            WHERE p.exercise.id = :exerciseId
                AND (s.login IN :participantIdentifierList OR t.shortName IN :participantIdentifierList)
            """)
    Set<Long> findIdsByExerciseIdAndParticipantIdentifier(@Param("exerciseId") long exerciseId, @Param("participantIdentifierList") Set<String> participantIdentifierList);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.StudentRepositoryExportDTO(
                p.id,
                p.exercise.id,
                p.repositoryUri,
                p.testRun,
                p.individualDueDate,
                t.shortName,
                s.login,
                s.firstName,
                s.lastName,
                s.email
            )
            FROM ProgrammingExerciseStudentParticipation p
                LEFT JOIN p.student s
                LEFT JOIN p.team t
            WHERE p.exercise.id = :exerciseId
            ORDER BY p.id
            """)
    List<StudentRepositoryExportDTO> findRepositoryExportsByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.StudentRepositoryExportDTO(
                p.id,
                p.exercise.id,
                p.repositoryUri,
                p.testRun,
                p.individualDueDate,
                t.shortName,
                s.login,
                s.firstName,
                s.lastName,
                s.email
            )
            FROM ProgrammingExerciseStudentParticipation p
                LEFT JOIN p.student s
                LEFT JOIN p.team t
            WHERE p.id IN :participationIds
            ORDER BY p.id
            """)
    List<StudentRepositoryExportDTO> findRepositoryExportsByIds(@Param("participationIds") Collection<Long> participationIds);

    /**
     * A student participation with its exercise and its latest submission.
     *
     * @param participation    the participation
     * @param exercise         its exercise
     * @param buildSettings    the rarely used build settings of the exercise
     * @param latestSubmission the latest submission, null if there is none
     */
    record DetailedParticipation(StudentParticipationRowDTO participation, ProgrammingExerciseDetailsDTO exercise, BuildConfigAdvancedSettingsProjectionDTO buildSettings,
            @Nullable ProgrammingSubmissionRowDTO latestSubmission) {

        /** Constructor for the query. The values of the submission are null if there is none. */
        public DetailedParticipation(StudentParticipationRowDTO participation, ProgrammingExerciseDetailsDTO exercise, BuildConfigAdvancedSettingsProjectionDTO buildSettings,
                Long submissionId, SubmissionType type, Boolean submitted, ZonedDateTime submissionDate, String commitHash, Boolean buildFailed) {
            this(participation, exercise, buildSettings, submissionId == null ? null
                    : new ProgrammingSubmissionRowDTO(participation.access().participationId(), submissionId, type, submitted, submissionDate, commitHash, buildFailed));
        }
    }

    /**
     * Selects a participation with its exercise, the build settings of the exercise and its latest submission.
     *
     * @param participationId the id of the participation
     * @return the participation, or empty if there is no student participation in a programming exercise with that id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository$DetailedParticipation(
                new de.tum.cit.aet.artemis.programming.dto.StudentParticipationRowDTO(
                    new de.tum.cit.aet.artemis.exercise.dto.ParticipationAccessDTO(p.id, p.testRun, p.individualDueDate, s.id, s.login, t.id),
                    p.initializationState, p.initializationDate, p.repositoryUri, p.branch, p.buildPlanId, s.firstName, s.lastName, t.name, t.shortName),
                """ + ProgrammingExerciseRepository.DETAILS + """
                , new de.tum.cit.aet.artemis.programming.dto.BuildConfigAdvancedSettingsProjectionDTO(config.advancedSettings),
                sub.id, sub.type, sub.submitted, sub.submissionDate, sub.commitHash, sub.buildFailed)
            FROM ProgrammingExerciseStudentParticipation p
                JOIN ProgrammingExercise e ON e.id = p.exercise.id
                LEFT JOIN e.exerciseGroup g
                LEFT JOIN g.exam exam
                JOIN Course c ON c.id = COALESCE(e.course.id, exam.course.id)
                LEFT JOIN e.exerciseVariantGroup v
                LEFT JOIN ProgrammingExerciseBuildConfig config ON config.programmingExercise.id = e.id
                LEFT JOIN p.student s
                LEFT JOIN p.team t
                LEFT JOIN ProgrammingSubmission sub ON sub.participation.id = p.id
                AND sub.id = (SELECT MAX(latest.id) FROM Submission latest WHERE latest.participation.id = p.id)
            WHERE p.id = :participationId
            """)
    Optional<DetailedParticipation> findDetailsById(@Param("participationId") long participationId);

    /**
     * Selects the latest official result and the latest Athena result of a submission that students may see.
     *
     * @param submissionId the id of the submission
     * @param dateTime     the time at which to check whether assessments are visible
     * @return at most two results, the official one first
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ProgrammingResultRowDTO(
                s.id, r.id, r.completionDate, r.successful, r.score, r.rated, r.assessmentType, r.correctionRound, r.hasComplaint, r.testCaseCount, r.passedTestCaseCount,
                r.codeIssueCount)
            FROM Submission s
                JOIN s.results r
            WHERE s.id = :submissionId
                AND r.id IN (
                    SELECT MAX(r2.id)
                    FROM Submission s2
                        JOIN s2.results r2
                    WHERE s2.id = :submissionId
                        AND (
                            (r2.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC AND r2.completionDate IS NOT NULL)
                            OR r2.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA
                            OR (
                                r2.completionDate IS NOT NULL
                                AND (
                                    s2.participation.exercise.assessmentDueDate IS NULL
                                    OR s2.participation.exercise.assessmentDueDate < :dateTime
                                )
                            )
                        )
                    GROUP BY CASE WHEN r2.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA THEN 1 ELSE 0 END
                )
            ORDER BY CASE WHEN r.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA THEN 1 ELSE 0 END
            """)
    List<ProgrammingResultRowDTO> findLatestOfficialAndAthenaResultsBySubmissionId(@Param("submissionId") long submissionId, @Param("dateTime") ZonedDateTime dateTime);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE ProgrammingExerciseStudentParticipation p
            SET p.repositoryUri = :repositoryUri, p.branch = :branch, p.buildPlanId = :buildPlanId, p.initializationState = :state
            WHERE p.id = :id
            """)
    int updatePracticeProvisioning(long id, @Nullable String repositoryUri, @Nullable String branch, @Nullable String buildPlanId, InitializationState state);
}
