package de.tum.cit.aet.artemis.programming.repository.settings;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.ide.Ide;

/**
 * Spring Data repository for the Ide entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface IdeRepository extends ArtemisJpaRepository<Ide, Long> {

    Optional<Ide> findByDeepLink(String deepLink);

    /**
     * Deletes the IDE, but only if no user has selected it for a programming language.
     *
     * @param ideId the id of the IDE
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Ide ide
            WHERE ide.id = :ideId
                AND NOT EXISTS (
                    SELECT mapping.id.userId
                    FROM UserIdeMapping mapping
                    WHERE mapping.ide.id = :ideId
                )
            """)
    void deleteIfUnused(@Param("ideId") long ideId);
}
