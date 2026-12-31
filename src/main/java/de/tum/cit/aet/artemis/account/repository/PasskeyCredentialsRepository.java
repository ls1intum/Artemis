package de.tum.cit.aet.artemis.account.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.config.PasskeyEnabled;
import de.tum.cit.aet.artemis.account.domain.PasskeyCredential;
import de.tum.cit.aet.artemis.account.dto.PasskeyAdminDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(PasskeyEnabled.class)
@Lazy
@Repository
public interface PasskeyCredentialsRepository extends ArtemisJpaRepository<PasskeyCredential, String> {

    Optional<PasskeyCredential> findByCredentialId(String credentialId);

    @Query("""
            SELECT credential
            FROM PasskeyCredential credential
            WHERE credential.user.id = :userId
            """)
    List<PasskeyCredential> findByUser(@Param("userId") long userId);

    @Query("""
            SELECT COUNT(credential) > 0
            FROM PasskeyCredential credential
            WHERE credential.user.id = :userId
            """)
    boolean existsByUserId(@Param("userId") long userId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.account.dto.PasskeyAdminDTO(
                pc.credentialId,
                pc.label,
                pc.createdDate,
                pc.lastUsed,
                pc.isSuperAdminApproved,
                u.id,
                u.login,
                CONCAT(u.firstName, ' ', u.lastName)
            )
            FROM PasskeyCredential pc
                JOIN pc.user u
            WHERE :#{T(de.tum.cit.aet.artemis.account.domain.Authority).ADMIN_AUTHORITY} MEMBER OF u.authorities
            """)
    List<PasskeyAdminDTO> findPasskeysForAdminUsers();

    /**
     * Changes the label of a passkey and no other column, so that a login or an approval since the passkey was read is kept.
     *
     * @param id         the database id of the passkey
     * @param label      the new label
     * @param modifiedBy who changed the passkey, which saving the entity would record through auditing
     * @param modifiedAt when the passkey was changed
     * @return the number of updated rows, 0 if the passkey no longer exists
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE PasskeyCredential credential
            SET credential.label = :label,
                credential.lastModifiedBy = :modifiedBy,
                credential.lastModifiedDate = :modifiedAt
            WHERE credential.id = :id
            """)
    int updateLabel(@Param("id") long id, @Param("label") @Nullable String label, @Param("modifiedBy") String modifiedBy, @Param("modifiedAt") Instant modifiedAt);

    /**
     * Changes the super admin approval of a passkey and no other column.
     *
     * @param id         the database id of the passkey
     * @param isApproved whether the passkey is approved
     * @param modifiedBy who changed the passkey, which saving the entity would record through auditing
     * @param modifiedAt when the passkey was changed
     * @return the number of updated rows, 0 if the passkey no longer exists
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE PasskeyCredential credential
            SET credential.isSuperAdminApproved = :isApproved,
                credential.lastModifiedBy = :modifiedBy,
                credential.lastModifiedDate = :modifiedAt
            WHERE credential.id = :id
            """)
    int updateSuperAdminApproval(@Param("id") long id, @Param("isApproved") boolean isApproved, @Param("modifiedBy") String modifiedBy, @Param("modifiedAt") Instant modifiedAt);

    /**
     * Records a login with a passkey. These are the only values that a login changes, so a label or an approval that changed during the login is kept.
     *
     * @param id             the database id of the passkey
     * @param signatureCount the signature count that the authenticator reported
     * @param lastUsed       the time of the login
     * @return the number of updated rows, 0 if the passkey no longer exists
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE PasskeyCredential credential
            SET credential.signatureCount = :signatureCount,
                credential.lastUsed = :lastUsed
            WHERE credential.id = :id
            """)
    int updateAfterLogin(@Param("id") long id, @Param("signatureCount") long signatureCount, @Param("lastUsed") Instant lastUsed);
}
