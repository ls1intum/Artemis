package de.tum.cit.aet.artemis.notification.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationApiType;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceConfiguration;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceConfigurationId;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceType;

/**
 * The Repository used for PushNotificationDeviceConfiguration
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface PushNotificationDeviceConfigurationRepository extends ArtemisJpaRepository<PushNotificationDeviceConfiguration, PushNotificationDeviceConfigurationId> {

    /**
     * @param userIds    the ids of the users you want the deviceTokens for.
     * @param deviceType the device type you want the deviceTokens to be found for. Either Firebase or APNS.
     * @return Finds all the deviceTokens for a specific deviceType for a set of user ids.
     */
    @Query("""
            SELECT p
            FROM PushNotificationDeviceConfiguration p
            WHERE p.expirationDate > CURRENT_TIMESTAMP()
                AND p.owner.id IN :userIds
                AND p.deviceType = :deviceType
            """)
    List<PushNotificationDeviceConfiguration> findByUserIdIn(@Param("userIds") Set<Long> userIds, @Param("deviceType") PushNotificationDeviceType deviceType);

    /**
     * Cleans up the old/expired push notifications device configurations
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM PushNotificationDeviceConfiguration p
            WHERE p.expirationDate <= CURRENT_TIMESTAMP()
            """)
    void deleteExpiredDeviceConfigurations();

    /**
     * Refreshes the metadata of an existing registration and keeps its secret key.
     * <p>
     * This is a single UPDATE that never touches the key, so it cannot replace a key that was already handed to the device.
     *
     * @param token          the device token
     * @param deviceType     the type of the device token
     * @param ownerId        the id of the user the registration belongs to
     * @param expirationDate the new expiration date
     * @param apiType        the API type of the client
     * @param versionCode    the version of the client, may be null
     * @return 1 if the registration exists and was refreshed, 0 if it does not exist
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE PushNotificationDeviceConfiguration p
            SET p.expirationDate = :expirationDate,
                p.apiType = :apiType,
                p.versionCode = :versionCode
            WHERE p.token = :token
                AND p.deviceType = :deviceType
                AND p.owner.id = :ownerId
            """)
    int refreshRegistration(@Param("token") String token, @Param("deviceType") PushNotificationDeviceType deviceType, @Param("ownerId") long ownerId,
            @Param("expirationDate") Date expirationDate, @Param("apiType") PushNotificationApiType apiType, @Param("versionCode") String versionCode);

    /**
     * Creates a registration. This is a plain INSERT, never an update: if the registration already exists, the statement fails with a primary key violation instead of
     * replacing the stored key. The caller treats that failure as "another request created the registration first" and keeps the key that is stored.
     * <p>
     * It is deliberately not {@code save}, which merges an entity with an assigned id and would overwrite the key of a registration that appeared in the meantime. It is also not
     * {@code ON CONFLICT} or {@code ON DUPLICATE KEY UPDATE}, because Artemis runs on PostgreSQL and on MySQL.
     *
     * @param token          the device token
     * @param deviceType     the type of the device token
     * @param owner          the user the registration belongs to
     * @param expirationDate the expiration date
     * @param secretKey      the secret key for the encryption of the notifications
     * @param apiType        the API type of the client
     * @param versionCode    the version of the client, may be null
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            INSERT INTO PushNotificationDeviceConfiguration (token, deviceType, owner, expirationDate, secretKey, apiType, versionCode)
                VALUES (:token, :deviceType, :owner, :expirationDate, :secretKey, :apiType, :versionCode)
            """)
    void insertRegistration(@Param("token") String token, @Param("deviceType") PushNotificationDeviceType deviceType, @Param("owner") User owner,
            @Param("expirationDate") Date expirationDate, @Param("secretKey") byte[] secretKey, @Param("apiType") PushNotificationApiType apiType,
            @Param("versionCode") String versionCode);

    /**
     * Deletes the registration of a device of a user.
     *
     * @param token      the device token
     * @param deviceType the type of the device token
     * @param ownerId    the id of the user the registration belongs to
     * @return 1 if the registration was deleted, 0 if it does not exist
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM PushNotificationDeviceConfiguration p
            WHERE p.token = :token
                AND p.deviceType = :deviceType
                AND p.owner.id = :ownerId
            """)
    int deleteRegistration(@Param("token") String token, @Param("deviceType") PushNotificationDeviceType deviceType, @Param("ownerId") long ownerId);

    /**
     * @param token      the device token
     * @param deviceType the type of the device token
     * @param ownerId    the id of the user the registration belongs to
     * @return the secret key that is stored for the registration, empty if there is none
     */
    @Query("""
            SELECT p.secretKey
            FROM PushNotificationDeviceConfiguration p
            WHERE p.token = :token
                AND p.deviceType = :deviceType
                AND p.owner.id = :ownerId
            """)
    Optional<byte[]> findSecretKey(@Param("token") String token, @Param("deviceType") PushNotificationDeviceType deviceType, @Param("ownerId") long ownerId);
}
