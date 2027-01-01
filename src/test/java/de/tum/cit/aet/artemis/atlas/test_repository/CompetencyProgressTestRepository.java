package de.tum.cit.aet.artemis.atlas.test_repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;

@Lazy
@Repository
@Primary
public interface CompetencyProgressTestRepository extends CompetencyProgressRepository {

    @Query("""
            SELECT cp
            FROM CompetencyProgress cp
            WHERE cp.competency.id = :competencyId
                AND cp.user.id = :userId
            """)
    Optional<CompetencyProgress> findByCompetencyIdAndUserId(@Param("competencyId") long competencyId, @Param("userId") long userId);

    default CompetencyProgress findByCompetencyIdAndUserIdOrElseThrow(long competencyId, long userId) {
        return getValueElseThrow(findByCompetencyIdAndUserId(competencyId, userId));
    }

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE CompetencyProgress cp
            SET cp.lastModifiedDate = :lastModifiedDate
            WHERE cp.competency.id = :competencyId
                AND cp.user.id = :userId
            """)
    void updateLastModifiedDate(@Param("competencyId") long competencyId, @Param("userId") long userId, @Param("lastModifiedDate") Instant lastModifiedDate);
}
