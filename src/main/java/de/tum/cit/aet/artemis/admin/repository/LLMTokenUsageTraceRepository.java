package de.tum.cit.aet.artemis.admin.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.domain.LLMTokenUsageTrace;
import de.tum.cit.aet.artemis.admin.dto.LLMTokenUsageExportDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface LLMTokenUsageTraceRepository extends ArtemisJpaRepository<LLMTokenUsageTrace, Long> {

    /**
     * Count the number of LLM token usage traces for a given course.
     *
     * @param courseId the id of the course
     * @return the number of LLM token usage traces in the course
     */
    @Query("""
            SELECT COUNT(t)
            FROM LLMTokenUsageTrace t
            WHERE t.courseId = :courseId
            """)
    long countByCourseId(@Param("courseId") long courseId);

    /**
     * @param courseId course being archived
     * @return request rows, retaining a row with no request ID for empty traces
     */
    @Query("""
            SELECT t.id, t.serviceType, t.userId, t.exerciseId, t.time,
                r.id, r.model, r.servicePipelineId, r.numInputTokens, r.numOutputTokens, r.numCachedInputTokens, r.numCacheWriteInputTokens, r.totalCostUsd
            FROM LLMTokenUsageTrace t
                LEFT JOIN t.llmRequests r
            WHERE t.courseId = :courseId
            """)
    List<LLMTokenUsageExportDTO> findRequestsForCourseExport(@Param("courseId") long courseId);

    @Query("""
            SELECT COALESCE(SUM(req.totalCostUsd), 0.0)
            FROM LLMTokenUsageRequest req
            WHERE req.trace.courseId = :courseId
            """)
    Double calculateTotalLlmCostInUsdForCourse(@Param("courseId") Long courseId);

    @Query("""
            SELECT COUNT(req)
            FROM LLMTokenUsageRequest req
            WHERE req.trace.courseId = :courseId AND req.totalCostUsd IS NULL
            """)
    long countUnpricedRequestsForCourse(@Param("courseId") Long courseId);

    @Query("""
            SELECT COALESCE(SUM(req.numInputTokens + req.numOutputTokens), 0)
            FROM LLMTokenUsageRequest req
            WHERE req.trace.serviceType = :serviceType
                AND req.servicePipelineId = :pipelineId
                AND req.trace.userId = :userId
                AND req.trace.time >= :since
            """)
    long sumTokensSinceForUser(@Param("serviceType") LLMServiceType serviceType, @Param("pipelineId") String pipelineId, @Param("userId") Long userId,
            @Param("since") ZonedDateTime since);

    @Query("""
            SELECT COALESCE(SUM(req.numInputTokens + req.numOutputTokens), 0)
            FROM LLMTokenUsageRequest req
            WHERE req.trace.serviceType = :serviceType
                AND req.servicePipelineId = :pipelineId
                AND req.trace.courseId = :courseId
                AND req.trace.time >= :since
            """)
    long sumTokensSinceForCourse(@Param("serviceType") LLMServiceType serviceType, @Param("pipelineId") String pipelineId, @Param("courseId") Long courseId,
            @Param("since") ZonedDateTime since);

    @Query("""
            SELECT COALESCE(SUM(req.numInputTokens + req.numOutputTokens), 0)
            FROM LLMTokenUsageRequest req
            WHERE req.trace.serviceType = :serviceType
                AND req.servicePipelineId = :pipelineId
                AND req.trace.time >= :since
            """)
    long sumTokensSince(@Param("serviceType") LLMServiceType serviceType, @Param("pipelineId") String pipelineId, @Param("since") ZonedDateTime since);

    /**
     * Deletes all LLM token usage traces for a given course.
     *
     * @param courseId The ID of the course.
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM LLMTokenUsageTrace t
            WHERE t.courseId = :courseId
            """)
    void deleteAllByCourseId(@Param("courseId") Long courseId);
}
