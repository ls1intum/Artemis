package de.tum.cit.aet.artemis.localci.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobResultCountDTO;
import de.tum.cit.aet.artemis.buildagent.dto.DockerImageBuild;
import de.tum.cit.aet.artemis.buildagent.dto.ResultBuildJob;
import de.tum.cit.aet.artemis.core.domain.DomainObject_;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.dto.BuildJobStatisticsDTO;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface BuildJobRepository extends ArtemisJpaRepository<BuildJob, Long>, JpaSpecificationExecutor<BuildJob> {

    /**
     * @param participationId the id of the participation
     * @param commitHash      the commit the build job builds
     * @param buildStatuses   the statuses to leave out
     * @return whether a build job of the participation for the commit exists whose status is none of the given ones
     */
    boolean existsByParticipationIdAndCommitHashAndBuildStatusNotIn(long participationId, String commitHash, Collection<BuildStatus> buildStatuses);

    /** The job itself has no eager associations. Project only the fields displayed for its optional result. */
    record FinishedJobRow(BuildJob job, Long resultId, ZonedDateTime completionDate, Boolean successful, Double score, Boolean rated, AssessmentType assessmentType,
            Integer testCaseCount, Integer passedTestCaseCount, Integer codeIssueCount, Long submissionId, Boolean submitted, SubmissionType submissionType,
            Boolean exampleSubmission, ZonedDateTime submissionDate, String commitHash, Boolean buildFailed, Long participationId, Boolean testRun, String participationType,
            InitializationState state, Long exerciseId, AssessmentType exerciseAssessmentType, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Double maxPoints,
            Long courseId, Integer accuracyOfScores) {
    }

    /**
     * Use the result's exercise id for student, template and solution jobs. Only student participations store a direct exercise reference.
     *
     * @param ids the ids in this page of finished jobs
     * @return the jobs with their result summaries in database order
     */
    @Query("""
            SELECT job, r.id, r.completionDate, r.successful, r.score, r.rated, r.assessmentType, r.testCaseCount, r.passedTestCaseCount, r.codeIssueCount,
                s.id, s.submitted, s.type, s.exampleSubmission, s.submissionDate, s.commitHash, s.buildFailed,
                p.id, p.testRun, CASE TYPE(p) WHEN TemplateProgrammingExerciseParticipation THEN 'template'
                    WHEN SolutionProgrammingExerciseParticipation THEN 'solution' ELSE 'programming' END, p.initializationState,
                e.id, e.assessmentType, e.dueDate, e.assessmentDueDate, e.maxPoints, c.id, c.accuracyOfScores
            FROM BuildJob job
                LEFT JOIN job.result r
                LEFT JOIN ProgrammingSubmission s ON s.id = r.submission.id
                LEFT JOIN s.participation p
                LEFT JOIN ProgrammingExercise e ON e.id = r.exerciseId
                LEFT JOIN e.exerciseGroup g
                LEFT JOIN g.exam exam
                LEFT JOIN Course c ON c.id = COALESCE(e.course.id, exam.course.id)
            WHERE job.id IN :ids
            """)
    List<FinishedJobRow> findWithDataByIdIn(@Param("ids") List<Long> ids);

    /**
     * Retrieves all build job ids that were submitted before the given date.
     *
     * @param date the date before which build jobs should be deleted
     * @return a set of ids of build jobs submitted before the date
     */
    @Query("""
            SELECT b.id
            FROM BuildJob b
            WHERE b.buildSubmissionDate < :date
            """)
    Set<Long> findAllIdsBeforeDate(@Param("date") ZonedDateTime date);

    /**
     * Finds the ids of finished build jobs matching the given optional filters, ordered and paged according to {@code pageable}.
     * <p>
     * Built with the Criteria API rather than JPQL on purpose. The previous implementation expressed every optional filter as {@code (:param IS NULL OR column = :param)} in one
     * statement; MySQL cannot fold those branches away, so it could not estimate the selectivity of any filter and instead satisfied the {@code ORDER BY} by scanning
     * {@code idx_build_job_build_submission_date} in reverse over the whole table, so a course-scoped call examined most of it only to return nothing.
     * With {@link BuildJobSpecs} an absent filter contributes no SQL at all, so the optimizer sees a real {@code course_id = ?} and can use {@code idx_build_job_course_id}.
     * <p>
     * Uses {@code findBy(...).slice(...)} rather than {@code findAll(spec, pageable)} because the latter returns a {@code Page} and issues an additional {@code COUNT(*)} over
     * the filtered set, which on a 1.8 M-row table would be a new slow query. Only the id is projected; callers load the job summaries via {@link #findWithDataByIdIn(List)}.
     *
     * @param buildStatus       filter by build status, or null
     * @param buildAgentAddress filter by build agent address, or null
     * @param startDate         earliest build submission date, or null
     * @param endDate           latest build submission date, or null
     * @param searchTerm        free-text match on repository name or course title, or null
     * @param courseId          filter by course, or null
     * @param durationLower     minimum build duration, or null
     * @param durationUpper     maximum build duration, or null
     * @param pageable          paging and sorting information
     * @return a slice of matching build job ids
     */
    default Slice<Long> findFinishedIdsByFilterCriteria(@Nullable BuildStatus buildStatus, @Nullable String buildAgentAddress, @Nullable ZonedDateTime startDate,
            @Nullable ZonedDateTime endDate, @Nullable String searchTerm, @Nullable Long courseId, @Nullable Duration durationLower, @Nullable Duration durationUpper,
            Pageable pageable) {
        // Specification.allOf rejects null elements, so absent filters are filtered out here rather than contributing an always-true predicate.
        List<Specification<BuildJob>> specifications = Stream
                .of(BuildJobSpecs.isFinished(), BuildJobSpecs.hasBuildStatus(buildStatus), BuildJobSpecs.hasBuildAgentAddress(buildAgentAddress),
                        BuildJobSpecs.submittedFrom(startDate), BuildJobSpecs.submittedUntil(endDate), BuildJobSpecs.inCourse(courseId),
                        BuildJobSpecs.matchesSearchTerm(searchTerm), BuildJobSpecs.durationAtLeast(durationLower), BuildJobSpecs.durationAtMost(durationUpper))
                .filter(Objects::nonNull).toList();
        return findBy(Specification.allOf(specifications), query -> query.project(DomainObject_.ID).slice(pageable)).map(BuildJob::getId);
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.buildagent.dto.DockerImageBuild(
                b.dockerImage,
                MAX(b.buildStartDate)
            )
            FROM BuildJob b
            GROUP BY b.dockerImage
            """)
    Set<DockerImageBuild> findAllLastBuildDatesForDockerImages();

    // The next three queries walk idx_build_job_docker_image_build_start_date one image at a time. Neither PostgreSQL nor MySQL
    // skips ahead to the next distinct value in a grouped scan on its own, but both answer a MIN above a value and a MAX for one value
    // with a single index probe, however many build jobs there are.
    @Query("""
            SELECT MIN(b.dockerImage)
            FROM BuildJob b
            """)
    @Nullable
    String findFirstDockerImage();

    @Query("""
            SELECT MIN(b.dockerImage)
            FROM BuildJob b
            WHERE b.dockerImage > :dockerImage
            """)
    @Nullable
    String findNextDockerImage(@Param("dockerImage") String dockerImage);

    @Query("""
            SELECT MAX(b.buildStartDate)
            FROM BuildJob b
            WHERE b.dockerImage = :dockerImage
            """)
    @Nullable
    ZonedDateTime findLastBuildStartDate(@Param("dockerImage") String dockerImage);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.buildagent.dto.ResultBuildJob(
                b.result.id,
                b.exerciseId,
                b.buildJobId
            )
            FROM BuildJob b
            WHERE b.participationId = :participationId
                AND b.result.id IS NOT NULL
            """)
    Set<ResultBuildJob> findBuildJobIdsWithResultForParticipationId(@Param("participationId") long participationId);

    /**
     * Counts the build jobs submitted since the given date per build status, across all courses.
     * <p>
     * Deliberately a separate method from {@link #getBuildJobsResultsStatisticsForCourse}: expressing both in one
     * statement requires a {@code (:courseId IS NULL OR b.courseId = :courseId)} guard, which MySQL cannot fold away,
     * so it can estimate neither predicate - the same defect described on {@link #findFinishedIdsByFilterCriteria}.
     *
     * @param fromDateTime earliest build submission date to count
     * @return the number of build jobs per build status
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.buildagent.dto.BuildJobResultCountDTO(
                b.buildStatus,
                COUNT(b.buildStatus)
            )
            FROM BuildJob b
            WHERE b.buildSubmissionDate >= :fromDateTime
            GROUP BY b.buildStatus
            """)
    List<BuildJobResultCountDTO> getBuildJobsResultsStatistics(@Param("fromDateTime") ZonedDateTime fromDateTime);

    /**
     * Counts the build jobs of one course submitted since the given date per build status.
     *
     * @param fromDateTime earliest build submission date to count
     * @param courseId     the course whose build jobs are counted
     * @return the number of build jobs per build status
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.buildagent.dto.BuildJobResultCountDTO(
                b.buildStatus,
                COUNT(b.buildStatus)
            )
            FROM BuildJob b
            WHERE b.buildSubmissionDate >= :fromDateTime
                AND b.courseId = :courseId
            GROUP BY b.buildStatus
            """)
    List<BuildJobResultCountDTO> getBuildJobsResultsStatisticsForCourse(@Param("fromDateTime") ZonedDateTime fromDateTime, @Param("courseId") long courseId);

    Optional<BuildJob> findByBuildJobId(String buildJobId);

    /**
     * Finds a build job by its build job ID with all related data eagerly fetched.
     * This includes the result, submission, participation, and exercise relationships
     * needed to convert the entity to a DTO without lazy initialization issues.
     *
     * @param buildJobId the unique build job identifier
     * @return an Optional containing the build job with all related data, or empty if not found
     */
    @EntityGraph(type = LOAD, attributePaths = { "result", "result.submission", "result.submission.participation", "result.submission.participation.exercise" })
    Optional<BuildJob> findWithDataByBuildJobId(String buildJobId);

    default BuildJob findByBuildJobIdElseThrow(String buildJobId) {
        return getValueElseThrow(findByBuildJobId(buildJobId));
    }

    /**
     * Get the number of build jobs for a list of exercise ids.
     *
     * @param courseId the id of the course
     * @return the number of build jobs
     */
    @Query("""
            SELECT COUNT(b)
            FROM BuildJob b
            WHERE b.courseId = :courseId
            """)
    long countBuildJobsByCourseId(@Param("courseId") long courseId);

    /**
     * Get the number of build jobs for a list of exercise ids (used for exams).
     *
     * @param exerciseIds the list of exercise ids
     * @return the number of build jobs
     */
    @Query("""
            SELECT COUNT(b)
            FROM BuildJob b
            WHERE b.exerciseId IN :exerciseIds
            """)
    long countBuildJobsByExerciseIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    // COUNT(*) can use the covering index for this aggregate because it does not read the primary key.
    @Query("""
            SELECT new de.tum.cit.aet.artemis.localci.dto.BuildJobStatisticsDTO(
                ROUND(AVG((b.buildCompletionDate - b.buildStartDate) BY SECOND)),
                COUNT(*),
                b.exerciseId
            )
            FROM BuildJob b
            WHERE b.exerciseId = :exerciseId
                AND b.buildStatus = de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.SUCCESSFUL
            GROUP BY b.exerciseId
            """)
    BuildJobStatisticsDTO findBuildJobStatisticsByExerciseId(@Param("exerciseId") Long exerciseId);

    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE BuildJob b
            SET b.buildStatus = :newStatus
            WHERE b.buildJobId = :buildJobId
            """)
    void updateBuildJobStatus(@Param("buildJobId") String buildJobId, @Param("newStatus") BuildStatus newStatus);

    /**
     * Update the build job status and set the build start date if it is not set yet. The buildStartDate is required to calculate the statistics and the correctly display in the
     * build overview.
     * This is used to update missing jobs that do not have a build start date yet.
     *
     * @param buildJobId     the build job id
     * @param newStatus      the new build status
     * @param buildStartDate the build start date
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE BuildJob b
            SET b.buildStatus = :newStatus,
                b.buildStartDate = CASE WHEN b.buildStartDate IS NULL THEN :buildStartDate ELSE b.buildStartDate END
            WHERE b.buildJobId = :buildJobId
            """)
    void updateBuildJobStatusWithBuildStartDate(@Param("buildJobId") String buildJobId, @Param("newStatus") BuildStatus newStatus,
            @Param("buildStartDate") ZonedDateTime buildStartDate);

    /**
     * Find all build jobs with the given build status.
     *
     * @param statuses the list of build statuses
     * @return the list of build jobs
     */
    List<BuildJob> findAllByBuildStatusIn(List<BuildStatus> statuses);

    /**
     * Returns a slice of missing build jobs submitted within the given time range for whose participation no newer job exists, ordered by submission date descending.
     *
     * @param startTime earliest build submission time
     * @param endTime   latest build submission time
     * @param pageable  pagination information
     * @return slice of matching build jobs
     */
    @Query("""
            SELECT b
            FROM BuildJob b
            WHERE b.buildStatus = de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.MISSING
                AND b.buildSubmissionDate >= :startTime
                AND b.buildSubmissionDate <= :endTime
                AND NOT EXISTS (
                    SELECT 1
                    FROM BuildJob b2
                    WHERE b2.participationId = b.participationId
                    AND b2.buildSubmissionDate > b.buildSubmissionDate
              )
            ORDER BY b.buildSubmissionDate DESC
            """)
    Slice<BuildJob> findMissingJobsToRetryInTimeRange(@Param("startTime") ZonedDateTime startTime, @Param("endTime") ZonedDateTime endTime, Pageable pageable);

    /**
     * Increment the retry count of a build job by 1
     *
     * @param buildJobId the ID of the build job
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE BuildJob b
            SET b.retryCount = b.retryCount + 1
            WHERE b.buildJobId = :buildJobId
            """)
    void incrementRetryCount(@Param("buildJobId") String buildJobId);
}
