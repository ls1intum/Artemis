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
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobResultCountDTO;
import de.tum.cit.aet.artemis.buildagent.dto.DockerImageBuild;
import de.tum.cit.aet.artemis.buildagent.dto.ResultBuildJob;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.dto.BuildJobStatisticsDTO;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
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

    /** The id of a finished job, for the query that filters, sorts and pages. */
    record FinishedJobId(Long id) {
    }

    /** The fields displayed for a finished job and for its optional result. The fields of the job itself start with {@code job}. */
    record FinishedJobRow(Long jobId, String jobBuildJobId, String jobName, String jobBuildAgentAddress, String jobBuildAgentDisplayName, Long jobParticipationId, Long jobCourseId,
            Long jobExerciseId, BuildStatus jobBuildStatus, RepositoryType jobRepositoryType, String jobRepositoryName, RepositoryType jobTriggeredByPushTo,
            ZonedDateTime jobBuildSubmissionDate, ZonedDateTime jobBuildStartDate, ZonedDateTime jobBuildCompletionDate, String jobCommitHash, Long resultId,
            ZonedDateTime completionDate, Boolean successful, Double score, Boolean rated, AssessmentType assessmentType, Integer testCaseCount, Integer passedTestCaseCount,
            Integer codeIssueCount, Long submissionId, Boolean submitted, SubmissionType submissionType, ZonedDateTime submissionDate, String commitHash, Boolean buildFailed,
            Long participationId, Boolean testRun, String participationType, InitializationState state, Long exerciseId, AssessmentType exerciseAssessmentType,
            ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, Double maxPoints, Long courseId, Integer accuracyOfScores) {
    }

    /**
     * Use the result's exercise id for student, template and solution jobs. Only student participations store a direct exercise reference.
     *
     * @param ids the ids in this page of finished jobs
     * @return the jobs with their result summaries in database order
     */
    @Query("""
            SELECT job.id, job.buildJobId, job.name, job.buildAgentAddress, job.buildAgentDisplayName, job.participationId, job.courseId,
                job.exerciseId, job.buildStatus, job.repositoryType, job.repositoryName, job.triggeredByPushTo,
                job.buildSubmissionDate, job.buildStartDate, job.buildCompletionDate, job.commitHash, r.id, r.completionDate, r.successful, r.score, r.rated, r.assessmentType, r.testCaseCount, r.passedTestCaseCount, r.codeIssueCount,
                s.id, s.submitted, s.type, s.submissionDate, s.commitHash, s.buildFailed,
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
     * Finds the ids of the results the jobs of a build group link to; the first is the group's aggregated result.
     *
     * @param buildGroupId the id of the build group
     * @param pageable     limits the query, typically to the first linked result
     * @return the ids of the results linked to the group's jobs, ordered by job id
     */
    @Query("""
            SELECT b.result.id
            FROM BuildJob b
            WHERE b.buildGroupId = :buildGroupId
                AND b.result IS NOT NULL
            ORDER BY b.id ASC
            """)
    List<Long> findResultIdsOfBuildGroup(@Param("buildGroupId") String buildGroupId, Pageable pageable);

    /**
     * Finds the candidates for closing a build group: its aggregated result is still in progress and none of its jobs is
     * queued or building. A job may still be missing; whether it will be retried is decided when the group is closed, see
     * LocalCIResultProcessingService#finalizeCompletedBuildGroups. Only automatic results count: once merged into a tutor's
     * assessment, the jobs link to it, and a draft has no completion date either. The oldest groups come first: they have
     * left the retry window, so groups still waiting for a retry do not keep them out of the page.
     *
     * @param finishedStatuses the statuses in which a job counts as finished
     * @param completedBefore  only groups with a linked job that finished before this date
     * @param pageable         limits the number of groups
     * @return the ids of the build groups, oldest first
     */
    @Query("""
            SELECT b.buildGroupId
            FROM BuildJob b
            WHERE b.buildGroupId IS NOT NULL
                AND b.result IS NOT NULL
                AND b.result.completionDate IS NULL
                AND b.result.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                AND b.buildCompletionDate < :completedBefore
                AND NOT EXISTS (
                    SELECT o
                    FROM BuildJob o
                    WHERE o.buildGroupId = b.buildGroupId
                        AND o.buildStatus NOT IN :finishedStatuses
                        AND o.buildStatus <> de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.MISSING)
            GROUP BY b.buildGroupId
            ORDER BY MIN(b.buildSubmissionDate) ASC, b.buildGroupId ASC
            """)
    List<String> findBuildGroupsWithResultInProgressAndNoRunningJob(@Param("finishedStatuses") Collection<BuildStatus> finishedStatuses,
            @Param("completedBefore") ZonedDateTime completedBefore, Pageable pageable);

    /**
     * Finds the exercise of a build group, which all of its jobs share.
     *
     * @param buildGroupId the id of the build group
     * @return the id of the exercise, or null if no job of the group names one
     */
    @Query("""
            SELECT MIN(b.exerciseId)
            FROM BuildJob b
            WHERE b.buildGroupId = :buildGroupId
            """)
    @Nullable
    Long findExerciseIdOfBuildGroup(@Param("buildGroupId") String buildGroupId);

    /**
     * Checks whether a job of the participation was submitted after the given date, in which case
     * {@link #findMissingJobsToRetryInTimeRange} does not retry an older missing job any more.
     *
     * @param participationId the id of the participation
     * @param submittedAfter  only jobs submitted after this date
     * @return true if such a job exists
     */
    boolean existsByParticipationIdAndBuildSubmissionDateAfter(long participationId, ZonedDateTime submittedAfter);

    /**
     * Checks whether a job of the build group links to an automatic result that is still in progress, see
     * {@link #findBuildGroupsWithResultInProgressAndNoRunningJob}.
     *
     * @param buildGroupId the id of the build group
     * @return true if a job of the group links to an automatic result without a completion date
     */
    @Query("""
            SELECT COUNT(b) > 0
            FROM BuildJob b
            WHERE b.buildGroupId = :buildGroupId
                AND b.result IS NOT NULL
                AND b.result.completionDate IS NULL
                AND b.result.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
            """)
    boolean existsResultInProgressOfBuildGroup(@Param("buildGroupId") String buildGroupId);

    /**
     * Checks whether a build of the aggregated result's submission that was triggered after the given date has already
     * finalized: one of its jobs links to a completed result of the submission or to the assessment its feedback was
     * merged into.
     *
     * @param aggregatedResultId the id of an aggregated result of the submission
     * @param submittedAfter     only builds triggered after this date
     * @return true if such a build has finalized
     */
    @Query("""
            SELECT COUNT(b) > 0
            FROM BuildJob b, Result aggregate
            WHERE aggregate.id = :aggregatedResultId
                AND b.result.submission = aggregate.submission
                AND b.buildSubmissionDate > :submittedAfter
                AND (b.result.completionDate IS NOT NULL OR b.result.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC)
            """)
    boolean existsFinalizedBuildOfSubmissionTriggeredAfter(@Param("aggregatedResultId") long aggregatedResultId, @Param("submittedAfter") ZonedDateTime submittedAfter);

    /**
     * Checks whether a build of the submission that was triggered after the given date has already finalized, like
     * {@link #existsFinalizedBuildOfSubmissionTriggeredAfter}, for a container that has no aggregated result yet.
     *
     * @param submissionId   the id of the submission
     * @param submittedAfter only builds triggered after this date
     * @return true if such a build has finalized
     */
    @Query("""
            SELECT COUNT(b) > 0
            FROM BuildJob b
            WHERE b.result.submission.id = :submissionId
                AND b.buildSubmissionDate > :submittedAfter
                AND (b.result.completionDate IS NOT NULL OR b.result.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC)
            """)
    boolean existsFinalizedBuildOfSubmissionIdTriggeredAfter(@Param("submissionId") long submissionId, @Param("submittedAfter") ZonedDateTime submittedAfter);

    /**
     * Finds the completed automatic results of the aggregated result's submission that builds triggered before the given
     * date produced, but that were created after the aggregated result and would therefore be taken for the latest result.
     *
     * @param aggregatedResultId the id of an aggregated result of the submission
     * @param submittedBefore    only builds triggered before this date
     * @return the ids of these results
     */
    @Query("""
            SELECT DISTINCT b.result.id
            FROM BuildJob b, Result aggregate
            WHERE aggregate.id = :aggregatedResultId
                AND b.result.submission = aggregate.submission
                AND b.result.id > :aggregatedResultId
                AND b.buildSubmissionDate < :submittedBefore
                AND b.result.completionDate IS NOT NULL
                AND b.result.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
            """)
    List<Long> findLaterCreatedResultsOfSubmissionTriggeredBefore(@Param("aggregatedResultId") long aggregatedResultId, @Param("submittedBefore") ZonedDateTime submittedBefore);

    /**
     * Links the build jobs that link to one result to another result instead.
     *
     * @param resultId  the id of the result the jobs link to now
     * @param newResult the result the jobs link to afterwards
     */
    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE BuildJob b
            SET b.result = :newResult
            WHERE b.result.id = :resultId
            """)
    void relinkJobsOfResult(@Param("resultId") long resultId, @Param("newResult") Result newResult);

    /**
     * Commits the new job links only if the aggregate is deleted. Otherwise the next finalization finds it through the original links.
     *
     * @param aggregateId     the aggregate to replace
     * @param assessment      the assessment that received its feedback
     * @param deleteAggregate deletes the aggregate and its dependent data
     */
    @Transactional
    default void relinkJobsAndDeleteAggregate(long aggregateId, Result assessment, Runnable deleteAggregate) {
        relinkJobsOfResult(aggregateId, assessment);
        deleteAggregate.run();
    }

    /**
     * Checks whether a job of the participation that builds the given commit was submitted after the given date.
     *
     * @param participationId the id of the participation
     * @param commitHash      the commit the job builds
     * @param submittedAfter  only jobs submitted after this date
     * @return true if such a job exists
     */
    boolean existsByParticipationIdAndCommitHashAndBuildSubmissionDateAfter(long participationId, String commitHash, ZonedDateTime submittedAfter);

    /**
     * Finds the next build so a retry can be distinguished from an independent push without a triggering commit.
     *
     * @param participationId the id of the participation
     * @param submittedAfter  the submission time of the build that lost a container
     * @return the first job of the next build, if any
     */
    Optional<BuildJob> findFirstByParticipationIdAndBuildSubmissionDateAfterOrderByBuildSubmissionDateAscIdAsc(long participationId, ZonedDateTime submittedAfter);

    /**
     * Finds the three jobs of a participation that were submitted last, newest first.
     *
     * @param participationId the id of the participation
     * @param buildStatuses   the statuses to leave out
     * @return up to three jobs
     */
    List<BuildJob> findTop3ByParticipationIdAndBuildStatusNotInOrderByBuildSubmissionDateDescIdDesc(long participationId, Collection<BuildStatus> buildStatuses);

    /**
     * Finds the jobs of a build group, one per container of a multi-container build.
     *
     * @param buildGroupId the id of the build group
     * @return the group's jobs
     */
    List<BuildJob> findAllByBuildGroupId(String buildGroupId);

    /**
     * Checks whether a build job links to the given result.
     *
     * @param resultId the id of the result
     * @return true if at least one build job links to the result
     */
    boolean existsByResultId(long resultId);

    /**
     * The jobs of a build group together with the result they link to and its submission, participation and exercise, as the build overview shows them.
     *
     * @param buildGroupId the id of the build group
     * @return the group's jobs with all related data
     */
    @EntityGraph(type = LOAD, attributePaths = { "result", "result.submission", "result.submission.participation", "result.submission.participation.exercise" })
    List<BuildJob> findWithDataByBuildGroupId(String buildGroupId);

    /**
     * Retrieves expired jobs except those of groups whose automatic result is still in progress. Keep even the
     * unlinked siblings since the sweep needs the whole group to distinguish a complete build from a lost container.
     *
     * @param date the date before which build jobs should be deleted
     * @return a set of ids of build jobs submitted before the date
     */
    @Query("""
            SELECT b.id
            FROM BuildJob b
            WHERE b.buildSubmissionDate < :date
                AND NOT EXISTS (
                    SELECT sibling.id
                    FROM BuildJob sibling
                        JOIN sibling.result r
                    WHERE sibling.buildGroupId = b.buildGroupId
                        AND r.completionDate IS NULL
                        AND r.assessmentType = de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC)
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
        return findBy(Specification.allOf(specifications), query -> query.as(FinishedJobId.class).slice(pageable)).map(FinishedJobId::id);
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

    record GradleImageDemand(String image, long recentBuilds) {
    }

    /**
     * Rank configured images by Java Gradle submissions over the full window.
     *
     * @param since    start of the ranking window, inclusive
     * @param recent   start of the shorter window used to size the pool, inclusive
     * @param images   image references approved by the scheduling core
     * @param pageable limits the number of images in the ranking
     * @return the ranked images and their recent submission counts
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.localci.repository.BuildJobRepository$GradleImageDemand(
                b.dockerImage, SUM(CASE WHEN b.buildSubmissionDate >= :recent THEN 1 ELSE 0 END)
            )
            FROM BuildJob b
                JOIN ProgrammingExercise e ON e.id = b.exerciseId
            WHERE b.buildSubmissionDate >= :since
                AND b.dockerImage IN :images
                AND e.programmingLanguage = de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.JAVA
                AND e.projectType IN (de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_GRADLE, de.tum.cit.aet.artemis.programming.domain.ProjectType.GRADLE_GRADLE)
            GROUP BY b.dockerImage
            ORDER BY COUNT(b.id) DESC, MAX(b.buildSubmissionDate) DESC, b.dockerImage
            """)
    List<GradleImageDemand> findPopularGradleImages(@Param("since") ZonedDateTime since, @Param("recent") ZonedDateTime recent, @Param("images") Collection<String> images,
            Pageable pageable);

    record GradleBuildTime(String image, String memberAddress, double averageNanos) {
    }

    /**
     * Compare completed Gradle executions on the same image, excluding queue delays and compilation failures.
     *
     * @param since  earliest submission time to include
     * @param images active image references to compare
     * @return average execution time in nanoseconds per image and agent process
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.localci.repository.BuildJobRepository$GradleBuildTime(
                b.dockerImage, b.buildAgentAddress, AVG((b.buildCompletionDate - b.buildStartDate) BY NANOSECOND)
            )
            FROM BuildJob b
                JOIN ProgrammingExercise e ON e.id = b.exerciseId
            WHERE b.buildSubmissionDate >= :since
                AND b.dockerImage IN :images
                AND b.buildStatus = de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.SUCCESSFUL
                AND b.buildFailed = FALSE
                AND b.buildCompletionDate > b.buildStartDate
                AND b.buildAgentAddress IS NOT NULL
                AND e.programmingLanguage = de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage.JAVA
                AND e.projectType IN (de.tum.cit.aet.artemis.programming.domain.ProjectType.PLAIN_GRADLE, de.tum.cit.aet.artemis.programming.domain.ProjectType.GRADLE_GRADLE)
            GROUP BY b.dockerImage, b.buildAgentAddress
            """)
    List<GradleBuildTime> findGradleBuildTimes(@Param("since") ZonedDateTime since, @Param("images") Collection<String> images);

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

    /**
     * Updates the status of a build job that has not finished yet. A finished job is left alone: callers act on a job they
     * read earlier, and reopening one whose result was processed since would make its build group look incomplete.
     *
     * @param buildJobId the build job id
     * @param newStatus  the new build status
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE BuildJob b
            SET b.buildStatus = :newStatus
            WHERE b.buildJobId = :buildJobId
                AND b.buildStatus NOT IN (
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.SUCCESSFUL,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.FAILED,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.ERROR,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.CANCELLED,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.TIMEOUT
                )
            """)
    void updateBuildJobStatus(@Param("buildJobId") String buildJobId, @Param("newStatus") BuildStatus newStatus);

    /**
     * Update the build job status and set the build start date if it is not set yet. The buildStartDate is required to calculate the statistics and the correctly display in the
     * build overview.
     * This is used to update missing jobs that do not have a build start date yet.
     * <p>
     * A finished job is left alone, as in {@link #updateBuildJobStatus}: the processing-map event that marks a job as
     * building is asynchronous and can arrive after the job's result was processed.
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
                AND b.buildStatus NOT IN (
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.SUCCESSFUL,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.FAILED,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.ERROR,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.CANCELLED,
                    de.tum.cit.aet.artemis.programming.domain.build.BuildStatus.TIMEOUT
                )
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
