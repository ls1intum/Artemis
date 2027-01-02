package de.tum.cit.aet.artemis.lti.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.lti.config.LtiEnabled;
import de.tum.cit.aet.artemis.lti.domain.LtiPlatformConfiguration;
import de.tum.cit.aet.artemis.lti.dto.LtiPlatformConfigurationDTO;

/**
 * Repository for managing LtiPlatformConfiguration entities.
 */
@Conditional(LtiEnabled.class)
@Lazy
@Repository
public interface LtiPlatformConfigurationRepository extends ArtemisJpaRepository<LtiPlatformConfiguration, Long> {

    /**
     * Finds an LTI platform configuration by its registration ID.
     *
     * @param registrationId The registration ID.
     * @return Optional of LtiPlatformConfiguration.
     */
    Optional<LtiPlatformConfiguration> findByRegistrationId(String registrationId);

    List<LtiPlatformConfigurationDTO> findAllBy();

    Page<LtiPlatformConfigurationDTO> findAllBy(Pageable pageable);

    @Query("""
            SELECT platform.registrationId
            FROM LtiPlatformConfiguration platform
            WHERE platform.id = :platformId
            """)
    Optional<String> findRegistrationIdById(@Param("platformId") long platformId);

    /**
     * Deletes the platform configuration. The database unlinks the online courses and the launches that use it.
     *
     * @param platformId the id of the platform configuration
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM LtiPlatformConfiguration platform
            WHERE platform.id = :platformId
            """)
    void deletePlatform(@Param("platformId") long platformId);
}
