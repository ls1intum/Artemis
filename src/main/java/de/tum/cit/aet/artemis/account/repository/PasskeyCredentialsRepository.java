package de.tum.cit.aet.artemis.account.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.security.web.webauthn.api.AuthenticatorTransport;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;
import org.springframework.security.web.webauthn.api.PublicKeyCose;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialType;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.config.PasskeyEnabled;
import de.tum.cit.aet.artemis.account.domain.PasskeyCredential;
import de.tum.cit.aet.artemis.account.domain.PasskeyType;
import de.tum.cit.aet.artemis.account.dto.PasskeyAdminDTO;
import de.tum.cit.aet.artemis.account.dto.PasskeyDTO;
import de.tum.cit.aet.artemis.core.domain.converter.BytesConverter;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(PasskeyEnabled.class)
@Lazy
@Repository
public interface PasskeyCredentialsRepository extends ArtemisJpaRepository<PasskeyCredential, String> {

    /** The columns of a passkey that the WebAuthn authentication reads. */
    record PasskeyCredentialRow(long userId, @Nullable String label, PasskeyType credentialType, String credentialId, PublicKeyCose publicKeyCose, long signatureCount,
            boolean uvInitialized, Set<AuthenticatorTransport> transports, boolean backupEligible, boolean backupState, @Nullable Bytes attestationObject,
            @Nullable Instant lastUsed, Instant createdDate) {

        /**
         * @return the credential in the form in which Spring Security verifies it
         */
        public CredentialRecord toCredentialRecord() {
            // @formatter:off
            return ImmutableCredentialRecord.builder()
                .userEntityUserId(BytesConverter.longToBytes(userId))
                .label(label)
                .credentialType(PublicKeyCredentialType.valueOf(credentialType.label()))
                .credentialId(Bytes.fromBase64(credentialId))
                .publicKey(publicKeyCose)
                .signatureCount(signatureCount)
                .uvInitialized(uvInitialized)
                .transports(transports)
                .backupEligible(backupEligible)
                .backupState(backupState)
                .attestationObject(attestationObject)
                .lastUsed(lastUsed)
                .created(createdDate)
                .build();
            // @formatter:on
        }
    }

    Optional<PasskeyCredential> findByCredentialId(String credentialId);

    /**
     * Reads the owner of a passkey without loading the passkey and the user.
     *
     * @param credentialId the credential ID of the passkey
     * @return the ID of the user, empty if the passkey does not exist
     */
    @Query("""
            SELECT credential.user.id
            FROM PasskeyCredential credential
            WHERE credential.credentialId = :credentialId
            """)
    Optional<Long> findUserIdByCredentialId(@Param("credentialId") String credentialId);

    /**
     * Deletes a passkey.
     *
     * @param credentialId the credential ID of the passkey
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM PasskeyCredential credential
            WHERE credential.credentialId = :credentialId
            """)
    void deleteByCredentialId(@Param("credentialId") String credentialId);

    @Query("""
            SELECT credential.user.id, credential.label, credential.credentialType, credential.credentialId, credential.publicKeyCose, credential.signatureCount,
                credential.uvInitialized, credential.transports, credential.backupEligible, credential.backupState, credential.attestationObject, credential.lastUsed,
                credential.createdDate
            FROM PasskeyCredential credential
            WHERE credential.credentialId = :credentialId
            """)
    Optional<PasskeyCredentialRow> findCredentialByCredentialId(@Param("credentialId") String credentialId);

    @Query("""
            SELECT credential.user.id, credential.label, credential.credentialType, credential.credentialId, credential.publicKeyCose, credential.signatureCount,
                credential.uvInitialized, credential.transports, credential.backupEligible, credential.backupState, credential.attestationObject, credential.lastUsed,
                credential.createdDate
            FROM PasskeyCredential credential
            WHERE credential.user.id = :userId
            """)
    List<PasskeyCredentialRow> findCredentialsByUserId(@Param("userId") long userId);

    @Query("""
            SELECT credential.credentialId, credential.label, credential.createdDate, credential.lastUsed, credential.isSuperAdminApproved
            FROM PasskeyCredential credential
            WHERE credential.user.id = :userId
            """)
    List<PasskeyDTO> findPasskeysByUserId(@Param("userId") long userId);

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
            WHERE EXISTS (SELECT authority.name FROM u.authorities authority WHERE authority.name = 'ROLE_ADMIN')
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
