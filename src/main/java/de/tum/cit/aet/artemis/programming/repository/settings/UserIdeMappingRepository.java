package de.tum.cit.aet.artemis.programming.repository.settings;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ide.UserIdeMapping;
import de.tum.cit.aet.artemis.programming.dto.IdeMappingDTO;

/**
 * Spring Data repository for the UserIdeMapping entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface UserIdeMappingRepository extends ArtemisJpaRepository<UserIdeMapping, UserIdeMapping.UserIdeMappingId> {

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.IdeMappingDTO(mapping.id.programmingLanguage, ide.name, ide.deepLink)
            FROM UserIdeMapping mapping
                JOIN mapping.ide ide
            WHERE mapping.user.id = :userId
            """)
    List<IdeMappingDTO> findAllByUserId(@Param("userId") long userId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM UserIdeMapping mapping
            WHERE mapping.id.userId = :userId
                AND mapping.id.programmingLanguage = :programmingLanguage
            """)
    void deleteByUserIdAndProgrammingLanguage(@Param("userId") long userId, @Param("programmingLanguage") ProgrammingLanguage programmingLanguage);
}
