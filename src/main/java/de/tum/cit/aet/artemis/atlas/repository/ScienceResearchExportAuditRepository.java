package de.tum.cit.aet.artemis.atlas.repository;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.science.ScienceResearchExportAudit;
import de.tum.cit.aet.artemis.atlas.dto.ScienceResearchExportAuditDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface ScienceResearchExportAuditRepository extends ArtemisJpaRepository<ScienceResearchExportAudit, Long> {

    @Query("""
            SELECT audit.id, audit.createdDate, audit.createdBy, audit.purpose, audit.filter, audit.fileChecksum
            FROM ScienceResearchExportAudit audit
            ORDER BY audit.createdDate DESC
            """)
    List<ScienceResearchExportAuditDTO> findHistory();
}
