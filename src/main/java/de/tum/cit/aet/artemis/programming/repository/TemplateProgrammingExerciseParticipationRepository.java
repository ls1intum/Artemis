package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.programming.repository.TemplateProgrammingExerciseParticipationRepository.TemplateParticipationFetchOptions;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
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
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation_;

/**
 * Spring Data JPA repository for the Participation entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TemplateProgrammingExerciseParticipationRepository
        extends DynamicSpecificationRepository<TemplateProgrammingExerciseParticipation, Long, TemplateParticipationFetchOptions> {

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
            UPDATE TemplateProgrammingExerciseParticipation p
            SET p.buildDownloads = :buildDownloads, p.buildDownloadsBuildDate = :buildDate
            WHERE p.id = :participationId
                AND (p.buildDownloadsBuildDate IS NULL OR p.buildDownloadsBuildDate < :buildDate
                    OR (p.buildDownloadsBuildDate = :buildDate AND (:grouped = FALSE OR p.buildDownloads IS NULL)))
            """)
    int updateBuildDownloads(@Param("participationId") long participationId, @Param("buildDownloads") @Nullable BuildDownloadsWarning buildDownloads,
            @Param("buildDate") ZonedDateTime buildDate, @Param("grouped") boolean grouped);

    @Query("""
            SELECT p
            FROM TemplateProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH p.exercise e
            WHERE p.buildPlanId = :buildPlanId
            """)
    Optional<TemplateProgrammingExerciseParticipation> findByBuildPlanIdWithResults(@Param("buildPlanId") String buildPlanId);

    @EntityGraph(type = LOAD, attributePaths = { "submissions" })
    Optional<TemplateProgrammingExerciseParticipation> findWithSubmissionsByRepositoryUri(String repositoryUri);

    default TemplateProgrammingExerciseParticipation findWithSubmissionsByRepositoryUriElseThrow(String repositoryUri) {
        return getValueElseThrow(findWithSubmissionsByRepositoryUri(repositoryUri));
    }

    Optional<TemplateProgrammingExerciseParticipation> findByRepositoryUri(String repositoryUri);

    default TemplateProgrammingExerciseParticipation findByRepositoryUriElseThrow(String repositoryUri) {
        return getValueElseThrow(findByRepositoryUri(repositoryUri));
    }

    /**
     * The id of the template participation a repository uri belongs to.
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
            FROM TemplateProgrammingExerciseParticipation participation
            WHERE participation.repositoryUri = :repositoryUri
            """)
    Optional<Long> findIdByRepositoryUri(@Param("repositoryUri") String repositoryUri);

    @Query("""
            SELECT p
            FROM TemplateProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions s
                LEFT JOIN FETCH s.results r
                LEFT JOIN FETCH r.feedbacks
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<TemplateProgrammingExerciseParticipation> findWithEagerResultsAndFeedbacksAndSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT tp
            FROM TemplateProgrammingExerciseParticipation tp
                JOIN FETCH tp.exercise exercise
                LEFT JOIN FETCH tp.submissions s
            WHERE exercise.id IN :exerciseIds
                AND (
                    s.id = (
                        SELECT MAX(s2.id)
                        FROM Submission s2
                        WHERE s2.participation.id = tp.id
                  )
                    OR s.id IS NULL
                )
            """)
    Set<TemplateProgrammingExerciseParticipation> findAllWithLatestSubmissionByExerciseIds(@Param("exerciseIds") Set<Long> exerciseIds);

    @NonNull
    default TemplateProgrammingExerciseParticipation findByExerciseIdElseThrow(final Specification<TemplateProgrammingExerciseParticipation> specification, long exerciseId) {
        final Specification<TemplateProgrammingExerciseParticipation> hasExerciseIdSpec = (root, query, criteriaBuilder) -> criteriaBuilder
                .equal(root.get(TemplateProgrammingExerciseParticipation_.EXERCISE).get(DomainObject_.ID), exerciseId);
        return getValueElseThrow(findOneBySpec(specification.and(hasExerciseIdSpec)));
    }

    /**
     * Finds a {@link TemplateProgrammingExerciseParticipation} by the ID of its associated programming exercise with optional dynamic fetching of associated entities.
     *
     * @param exerciseId   the ID of the associated programming exercise.
     * @param fetchOptions a collection of {@link TemplateParticipationFetchOptions} indicating which associated entities to fetch.
     * @return the {@link TemplateProgrammingExerciseParticipation} associated with the specified programming exercise ID and the associated entities fetched according to the
     *         provided options.
     * @throws EntityNotFoundException if the template programming exercise participation with the specified exercise ID does not exist.
     */
    @NonNull
    default TemplateProgrammingExerciseParticipation findByExerciseIdWithDynamicFetchElseThrow(long exerciseId, Collection<TemplateParticipationFetchOptions> fetchOptions)
            throws EntityNotFoundException {
        var specification = getDynamicSpecification(fetchOptions);
        return findByExerciseIdElseThrow(specification, exerciseId);
    }

    @Query("""
            SELECT p
            FROM TemplateProgrammingExerciseParticipation p
                LEFT JOIN FETCH p.submissions
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<TemplateProgrammingExerciseParticipation> findWithEagerSubmissionsByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT p
            FROM TemplateProgrammingExerciseParticipation p
            WHERE p.exercise.id = :exerciseId
            """)
    Optional<TemplateProgrammingExerciseParticipation> findByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    default TemplateProgrammingExerciseParticipation findByProgrammingExerciseIdElseThrow(long programmingExerciseId) {
        return getValueElseThrow(findByProgrammingExerciseId(programmingExerciseId));
    }

    /**
     * Fetch options for the {@link TemplateProgrammingExerciseParticipation} entity.
     * Each option specifies an entity or a collection of entities to fetch eagerly when using a dynamic fetching query.
     */
    enum TemplateParticipationFetchOptions implements FetchOptions {

        // @formatter:off
        Submissions(TemplateProgrammingExerciseParticipation_.SUBMISSIONS),
        SubmissionsAndResults(TemplateProgrammingExerciseParticipation_.SUBMISSIONS, Submission_.RESULTS);
        // @formatter:on

        private final String fetchPath;

        TemplateParticipationFetchOptions(String... fetchPath) {
            this.fetchPath = String.join(".", fetchPath);
        }

        public String getFetchPath() {
            return fetchPath;
        }
    }
}
