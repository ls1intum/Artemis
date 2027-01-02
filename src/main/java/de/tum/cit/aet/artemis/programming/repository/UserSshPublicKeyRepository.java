package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.repository.UserCreationLockRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.UserSshPublicKey;
import de.tum.cit.aet.artemis.programming.dto.ExpiredSshKeyDTO;
import de.tum.cit.aet.artemis.programming.dto.GetUserSshPublicKeyDTO;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface UserSshPublicKeyRepository extends ArtemisJpaRepository<UserSshPublicKey, Long>, UserCreationLockRepository {

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.GetUserSshPublicKeyDTO(sshKey.id, sshKey.label, sshKey.publicKey, sshKey.keyHash, sshKey.creationDate,
                sshKey.lastUsedDate, sshKey.expiryDate)
            FROM UserSshPublicKey sshKey
            WHERE sshKey.userId = :userId
            """)
    List<GetUserSshPublicKeyDTO> findAllByUserId(@Param("userId") long userId);

    long countByUserId(Long userId);

    Optional<UserSshPublicKey> findByKeyHash(String keyHash);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.GetUserSshPublicKeyDTO(sshKey.id, sshKey.label, sshKey.publicKey, sshKey.keyHash, sshKey.creationDate,
                sshKey.lastUsedDate, sshKey.expiryDate)
            FROM UserSshPublicKey sshKey
            WHERE sshKey.id = :keyId
                AND sshKey.userId = :userId
            """)
    Optional<GetUserSshPublicKeyDTO> findByIdAndUserId(@Param("keyId") long keyId, @Param("userId") long userId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ExpiredSshKeyDTO(sshKey.userId, sshKey.label, sshKey.keyHash, sshKey.expiryDate)
            FROM UserSshPublicKey sshKey
            WHERE sshKey.expiryDate BETWEEN :from AND :to
            """)
    List<ExpiredSshKeyDTO> findByExpiryDateBetween(@Param("from") ZonedDateTime from, @Param("to") ZonedDateTime to);

    /**
     * Counts and inserts under the user's row lock so concurrent requests on any node share the same limit.
     *
     * @param key         the new SSH public key
     * @param maximumKeys the maximum number of keys for the user
     * @return the persisted key
     */
    @Transactional
    default UserSshPublicKey saveWithUserLimit(UserSshPublicKey key, int maximumKeys) {
        lockUserForCreation(key.getUserId());
        if (countByUserId(key.getUserId()) >= maximumKeys) {
            throw new BadRequestAlertException("The maximum number of " + maximumKeys + " keys is reached", "SSH key", "tooManyKeys");
        }
        return save(key);
    }

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM UserSshPublicKey sshKey
            WHERE sshKey.userId = :userId
            """)
    void deleteAllByUserId(@Param("userId") long userId);

    /**
     * Deletes the key with the given id, but only if it belongs to the given user.
     *
     * @param keyId  the id of the key to delete
     * @param userId the id of the user the key must belong to
     * @return the number of deleted rows (0 if the user has no such key)
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM UserSshPublicKey sshKey
            WHERE sshKey.id = :keyId
                AND sshKey.userId = :userId
            """)
    int deleteByIdAndUserId(@Param("keyId") long keyId, @Param("userId") long userId);
}
