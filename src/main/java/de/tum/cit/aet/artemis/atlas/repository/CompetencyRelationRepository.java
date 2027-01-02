package de.tum.cit.aet.artemis.atlas.repository;

import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyRelation;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyRelationDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the Competency Relation entity.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface CompetencyRelationRepository extends ArtemisJpaRepository<CompetencyRelation, Long> {

    @Query("""
            SELECT r.id, r.tailCompetency.id, r.headCompetency.id, r.type
            FROM CompetencyRelation r
            WHERE r.headCompetency.course.id = :courseId
                AND r.tailCompetency.course.id = :courseId
            """)
    Set<CompetencyRelationDTO> findRelationDTOsByCourseId(@Param("courseId") long courseId);

    /**
     * Counts the relations whose head or tail references a competency, i.e. the relations that deleting it removes.
     *
     * @param headCompetencyId competency identifier to match at the head
     * @param tailCompetencyId competency identifier to match at the tail
     * @return number of relations referencing either identifier
     */
    long countByHeadCompetencyIdOrTailCompetencyId(long headCompetencyId, long tailCompetencyId);

    record RelationCourses(long tailCourseId, long headCourseId) {
    }

    /**
     * Reads only the courses of both competencies of a relation, to check whether it belongs to a course.
     *
     * @param relationId the id of the relation
     * @return the courses of the tail and the head competency, or empty if the relation does not exist
     */
    @Query("""
            SELECT relation.tailCompetency.course.id, relation.headCompetency.course.id
            FROM CompetencyRelation relation
            WHERE relation.id = :relationId
            """)
    Optional<RelationCourses> findCoursesByRelationId(@Param("relationId") long relationId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CompetencyRelation relation
            WHERE relation.id = :relationId
            """)
    void deleteRelation(@Param("relationId") long relationId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CompetencyRelation relation
            WHERE relation.headCompetency.id = :competencyId
                OR relation.tailCompetency.id = :competencyId
            """)
    void deleteAllByCompetencyId(@Param("competencyId") long competencyId);

    @Query("""
            SELECT relation
            FROM CompetencyRelation relation
                LEFT JOIN FETCH relation.headCompetency
                LEFT JOIN FETCH relation.tailCompetency
            WHERE relation.headCompetency.course.id = :courseId
                AND relation.tailCompetency.course.id = :courseId
            """)
    Set<CompetencyRelation> findAllWithHeadAndTailByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT COUNT(cr)
            FROM CompetencyRelation cr
            WHERE cr.headCompetency.course.id = :courseId
                OR cr.tailCompetency.course.id = :courseId
            """)
    long countByCourseId(@Param("courseId") long courseId);

    /**
     * Load outgoing prerequisites and both directions of matching edges for a set of competencies.
     * A path may contain only part of a matching cluster.
     *
     * @param competencyIds competencies in the path or newly discovered matches
     * @return the edges needed for recommendations
     */
    @Query("""
            SELECT r.id, r.tailCompetency.id, r.headCompetency.id, r.type
            FROM CompetencyRelation r
            WHERE r.tailCompetency.id IN :competencyIds
                OR (r.type = MATCHES AND r.headCompetency.id IN :competencyIds)
            """)
    Set<CompetencyRelationDTO> findForRecommendations(Set<Long> competencyIds);

    Set<CompetencyRelation> findAllByHeadCompetencyIdInAndTailCompetencyIdIn(Set<Long> headCompetencyIds, Set<Long> tailCompetencyIds);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CompetencyRelation cr
            WHERE cr.headCompetency.course.id = :courseId
                OR cr.tailCompetency.course.id = :courseId
            """)
    void deleteAllByCourseId(@Param("courseId") long courseId);
}
