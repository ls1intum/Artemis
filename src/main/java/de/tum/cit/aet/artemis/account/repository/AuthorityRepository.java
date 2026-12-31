package de.tum.cit.aet.artemis.account.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.account.domain.Authority;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Spring Data JPA repository for the Authority entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface AuthorityRepository extends ArtemisJpaRepository<Authority, String> {

    /**
     * @return the names of all authorities
     */
    @Query("""
            SELECT authority.name
            FROM Authority authority
            """)
    List<String> getAuthorities();
}
