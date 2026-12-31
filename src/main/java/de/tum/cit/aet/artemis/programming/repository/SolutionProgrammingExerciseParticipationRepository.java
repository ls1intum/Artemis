package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository.SolutionParticipationFetchOptions;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.domain.DomainObject_;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.DynamicSpecificationRepository;
import de.tum.cit.aet.artemis.core.repository.base.FetchOptions;
import de.tum.cit.aet.artemis.exercise.domain.Submission_;
import de.tum.cit.aet.artemis.programming.domain.BuildDownloadsWarning;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation_;

/**
 * Spring Data JPA repository for the Participation entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SolutionProgrammingExerciseParticipationRepository
        extends DynamicSpecificationRepository<SolutionProgrammingExerciseParticipation, Long, SolutionParticipationFetchOptions> {

    /**
     * Stores what the latest build of the repository downloaded although the Docker image does not contain it, or removes it. Only the columns of the warning are written, so
     * that a build result that is processed at the same time does not lose its own changes to the participation. A build that predates the one that wrote the
     * current value is ignored, because the follow-ups of builds run apart from each other and may arrive in any order.
     *
     * @param participationId the id of the participation
     * @param buildDownloads  what the build downloaded, null if it downloaded nothing
     * @param buildDate       the completion time for a single job or the common submission time of a container group
     * @param grouped         whether a sibling at this same time may already have stored a warning to preserve
     * @return 1 if the value was written, 0 if a newer build or a sibling with a warning won
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE SolutionProgrammingExerciseParticipation p
            SET p.buildDownloads = :buildDownloads, p.buildDownloadsBuildDate = :buildDate
            WHERE p.id = :participationId
                AND (p.buildDownloadsBuildDate IS NULL OR p.buildDownloadsBuildDate < :buildDate
                    OR (p.buildDownloadsBuildDate = :buildDate AND (:grouped = FALSE OR p.buildDownloads IS NULL)))
            """)
    int updateBuildDownloads(@Param("participationId") long participationId, @Param("buildDownloads") @Nullable BuildDownloadsWarning buildDownloads,
            @Param("buildDate") ZonedDateTime buildDate, @Param("grouped") boolean grouped);

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
                LEFT JOIN FETCH TREAT(p.exercise AS ProgrammingExercise) e
                LEFT JOIN FETCH e.templateParticipations
            WHERE p.buildPlanId = :buildPlanId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findByBuildPlanIdWithResults(@Param("buildPlanId") String buildPlanId);

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findWithEagerResultsAndSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    default SolutionProgrammingExerciseParticipation findWithEagerResultsAndSubmissionsByProgrammingExerciseIdElseThrow(long exerciseId) {
        return getValueElseThrow(findWithEagerResultsAndSubmissionsByProgrammingExerciseId(exerciseId));
    }

    /**
     * The id of the solution participation of the exercise a project key identifies.
     *
     * <p>
     * Reads one column and loads no entity, for callers that only have to point at the participation, such as an access
     * log entry being attributed to a repository. The solution repository and the test repository of an exercise share
     * this participation, and the test repository has none of its own, which is why this resolves by project key rather
     * than by repository uri.
     *
     * @param projectKey the project key of the programming exercise
     * @return the id of the solution participation, or empty if the project key matches no exercise
     */
    @Query("""
            SELECT participation.id
            FROM SolutionProgrammingExerciseParticipation participation
                JOIN ProgrammingExercise exercise ON exercise.id = participation.exercise.id
            WHERE exercise.projectKey = :projectKey
            """)
    Optional<Long> findIdByProjectKey(@Param("projectKey") String projectKey);

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks f
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findWithEagerResultsAndFeedbacksAndSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findWithEagerSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT sp
            FROM SolutionProgrammingExerciseParticipation sp
                LEFT JOIN FETCH sp.submissions s
            WHERE sp.exercise.id = :exerciseId
                AND (
                    s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation.id = sp.id
                 )
                    OR s.id IS NULL
               )
            """)
    Optional<SolutionProgrammingExerciseParticipation> findWithLatestSubmissionByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT sp
            FROM SolutionProgrammingExerciseParticipation sp
                JOIN FETCH sp.exercise exercise
                LEFT JOIN FETCH sp.submissions s
            WHERE exercise.id IN :exerciseIds
                AND (
                    s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation.id = sp.id
                 )
                    OR s.id IS NULL
               )
            """)
    Set<SolutionProgrammingExerciseParticipation> findAllWithLatestSubmissionByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds);

    @NonNull
    default SolutionProgrammingExerciseParticipation findByExerciseIdElseThrow(final Specification<SolutionProgrammingExerciseParticipation> specification, long exerciseId) {
        final Specification<SolutionProgrammingExerciseParticipation> hasExerciseIdSpec = (root, query, criteriaBuilder) -> criteriaBuilder
                .equal(root.get(SolutionProgrammingExerciseParticipation_.EXERCISE).get(DomainObject_.ID), exerciseId);
        return getValueElseThrow(findOneBySpec(specification.and(hasExerciseIdSpec)));
    }

    /**
     * Finds a {@link SolutionProgrammingExerciseParticipation} by the ID of its associated programming exercise with optional dynamic fetching of associated entities.
     *
     * @param exerciseId   the ID of the associated programming exercise.
     * @param fetchOptions a collection of {@link SolutionParticipationFetchOptions} indicating which associated entities to fetch.
     * @return the {@link SolutionProgrammingExerciseParticipation} associated with the specified programming exercise ID and the associated entities fetched according to the
     *         provided options.
     * @throws EntityNotFoundException if the solution programming exercise participation with the specified exercise ID does not exist.
     */
    @NonNull
    default SolutionProgrammingExerciseParticipation findByExerciseIdWithDynamicFetchElseThrow(long exerciseId, Collection<SolutionParticipationFetchOptions> fetchOptions)
            throws EntityNotFoundException {
        var specification = getDynamicSpecification(fetchOptions);
        return findByExerciseIdElseThrow(specification, exerciseId);
    }

    @Query("""
            SELECT p
            FROM SolutionProgrammingExerciseParticipation p
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<SolutionProgrammingExerciseParticipation> findByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    default SolutionProgrammingExerciseParticipation findByProgrammingExerciseIdElseThrow(long programmingExerciseId) {
        return getValueElseThrow(findByProgrammingExerciseId(programmingExerciseId));
    }

    default SolutionProgrammingExerciseParticipation findWithLatestSubmissionByExerciseIdElseThrow(long programmingExerciseId) {
        return getValueElseThrow(findWithLatestSubmissionByExerciseId(programmingExerciseId));
    }

    /**
     * Fetch options for the {@link SolutionProgrammingExerciseParticipation} entity.
     * Each option specifies an entity or a collection of entities to fetch eagerly when using a dynamic fetching query.
     */
    enum SolutionParticipationFetchOptions implements FetchOptions {

        // @formatter:off
        Submissions(SolutionProgrammingExerciseParticipation_.SUBMISSIONS),
        SubmissionsAndResults(SolutionProgrammingExerciseParticipation_.SUBMISSIONS, Submission_.RESULTS);
        // @formatter:on

        private final String fetchPath;

        SolutionParticipationFetchOptions(String... fetchPath) {
            this.fetchPath = String.join(".", fetchPath);
        }

        public String getFetchPath() {
            return fetchPath;
        }
    }
}
