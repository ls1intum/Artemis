package de.tum.cit.aet.artemis.admin.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.admin.domain.SecurityAuditEvent;

/**
 * Spring Data JPA repository for {@link SecurityAuditEvent} (the security audit log).
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SecurityAuditEventRepository extends AuditLogRepository<SecurityAuditEvent> {
}
