package de.tum.cit.aet.artemis.atlas.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyRefreshCursor;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface CompetencyRefreshCursorRepository extends ArtemisJpaRepository<CompetencyRefreshCursor, Long> {

    record Change(long id, Instant modified) {
    }

    // Page before joining. Even a burst of results without competency links must have bounded scan cost.
    @Query("""
            SELECT r.id, r.lastModifiedDate
            FROM Result r
            WHERE r.lastModifiedDate >= :after AND r.lastModifiedDate < :until
                AND (r.lastModifiedDate > :after OR r.id > :lastId)
            ORDER BY r.lastModifiedDate, r.id
            """)
    List<Change> findChanges(@Param("after") Instant after, @Param("lastId") long lastId, @Param("until") Instant until, Pageable page);

    record Target(long competencyId, long userId) {
    }

    // Pending assessments and failed suggestions must not create progress. An existing row still
    // needs a refresh when its previous score becomes ineligible.
    @Query("""
            SELECT DISTINCT link.competency.id, COALESCE(p.student.id, teammate.id)
            FROM Result r
                JOIN r.submission s
                JOIN StudentParticipation p ON p.id = s.participation.id
                JOIN p.exercise e
                JOIN CompetencyExerciseLink link ON link.exercise = e
                LEFT JOIN p.team team
                LEFT JOIN team.students teammate
            WHERE r.id IN :ids
                AND ((e.mode <> TEAM AND p.student.id IS NOT NULL) OR (e.mode = TEAM AND teammate.id IS NOT NULL))
                AND ((r.score IS NOT NULL AND r.completionDate IS NOT NULL
                        AND (r.assessmentType IS NULL OR r.assessmentType <> AUTOMATIC_ATHENA OR (TYPE(e) <> ProgrammingExercise AND r.successful = TRUE)))
                    OR EXISTS (
                        SELECT 1 FROM CompetencyProgress cp
                        WHERE cp.competency = link.competency AND cp.user.id = COALESCE(p.student.id, teammate.id)
                    ))
            """)
    List<Target> findTargets(@Param("ids") List<Long> ids);

    @Query("""
            SELECT COUNT(r)
            FROM Result r
            WHERE r.id IN :ids
            """)
    long countRemainingResults(@Param("ids") List<Long> ids);

    // Advance only after both projection writes succeeded. A stale scheduler must not overwrite a newer checkpoint.
    @Transactional
    @Modifying
    @Query("""
            UPDATE CompetencyRefreshCursor c
            SET c.modifiedAt = :next, c.lastResultId = :nextId
            WHERE c.id = 1 AND c.modifiedAt = :previous AND c.lastResultId = :previousId
            """)
    int advance(@Param("previous") Instant previous, @Param("previousId") long previousId, @Param("next") Instant next, @Param("nextId") long nextId);
}
