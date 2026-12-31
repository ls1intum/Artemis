package de.tum.cit.aet.artemis.atlas.repository;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.Source;
import de.tum.cit.aet.artemis.atlas.dto.standardizedCompetency.SourceDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the {@link Source} entity.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface SourceRepository extends ArtemisJpaRepository<Source, Long> {

    @Query("""
            SELECT source.id, source.title, source.author, source.uri
            FROM Source source
            ORDER BY source.id
            """)
    List<SourceDTO> findAllForDisplay();
}
