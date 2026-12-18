package de.tum.cit.aet.artemis.atlas.test_repository;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.atlas.repository.PracticeLogRepository;

@Lazy
@Repository
@Primary
public interface PracticeLogTestRepository extends PracticeLogRepository {

    @Query("""
            SELECT log.competencyId
            FROM PracticeLog log
            WHERE log.practiceSession.id = :sessionId
            """)
    List<Long> findAllCompetencyIdsByPracticeSessionId(@Param("sessionId") long sessionId);

    @Query("""
            SELECT DISTINCT log.isAdaptive
            FROM PracticeLog log
            WHERE log.practiceSession.id = :sessionId
            """)
    List<Boolean> findDistinctAdaptiveFlagsByPracticeSessionId(@Param("sessionId") long sessionId);
}
