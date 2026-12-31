package de.tum.cit.aet.artemis.admin.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.admin.domain.ApplicationAuditEvent;

/**
 * Spring Data JPA repository for {@link ApplicationAuditEvent} (the application audit log).
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ApplicationAuditEventRepository extends AuditLogRepository<ApplicationAuditEvent> {
}
