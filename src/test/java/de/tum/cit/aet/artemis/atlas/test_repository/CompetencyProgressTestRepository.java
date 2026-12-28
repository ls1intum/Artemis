package de.tum.cit.aet.artemis.atlas.test_repository;

import java.time.Instant;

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

    default CompetencyProgress findByCompetencyIdAndUserIdOrElseThrow(long competencyId, long userId) {
        return getValueElseThrow(findByCompetencyIdAndUserId(competencyId, userId));
    }

    // Saving the entity would set the date to now again
    @Transactional
    @Modifying
    @Query("UPDATE CompetencyProgress progress SET progress.lastModifiedDate = :date WHERE progress.user.id = :userId")
    void setLastModifiedDateForUser(@Param("userId") long userId, @Param("date") Instant date);
}
