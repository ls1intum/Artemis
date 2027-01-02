package de.tum.cit.aet.artemis.atlas.repository;

import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile;
import de.tum.cit.aet.artemis.atlas.dto.LearnerProfileDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface LearnerProfileRepository extends ArtemisJpaRepository<LearnerProfile, Long> {

    Optional<LearnerProfile> findByUser(User user);

    /**
     * Reads the preferences of a user as they are stored.
     *
     * @param userId the user the profile belongs to
     * @return the profile, if the user has one
     */
    @Query("""
            SELECT profile.id, profile.feedbackDetail, profile.feedbackFormality, profile.hasSetupFeedbackPreferences
            FROM LearnerProfile profile
            WHERE profile.user.id = :userId
            """)
    Optional<LearnerProfileDTO> findDTOByUserId(long userId);

    Set<LearnerProfile> findAllByUserIn(Set<User> users);

    /**
     * Deletes the learner profile of a user. The database also deletes the profiles for the courses.
     *
     * @param userId the id of the user
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM LearnerProfile profile
            WHERE profile.user.id = :userId
            """)
    void deleteByUserId(@Param("userId") long userId);
}
