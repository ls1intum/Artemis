package de.tum.cit.aet.artemis.notification.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.security.SecureRandom;
import java.util.Date;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationApiType;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceType;
import de.tum.cit.aet.artemis.notification.repository.PushNotificationDeviceConfigurationRepository;

/**
 * Registers the devices of native clients for push notifications.
 * <p>
 * The notification payload is encrypted with a secret key that is specific to the registration of one user and device token. The device keeps the key it received in the
 * response of its latest registration, so the key that the server stores must never change under a key that was already handed out. Registering is therefore idempotent: a
 * registration that exists keeps its key and only refreshes its metadata.
 */
@Lazy
@Service
@Profile(PROFILE_CORE)
public class PushNotificationRegistrationService {

    // An AES-256 key is 256 random bits. SecureRandom is thread-safe, in contrast to a shared KeyGenerator.
    private static final int SECRET_KEY_LENGTH_IN_BYTES = 32;

    private static final SecureRandom secureRandom = new SecureRandom();

    private final PushNotificationDeviceConfigurationRepository deviceConfigurationRepository;

    public PushNotificationRegistrationService(PushNotificationDeviceConfigurationRepository deviceConfigurationRepository) {
        this.deviceConfigurationRepository = deviceConfigurationRepository;
    }

    /**
     * Creates the registration of the device for the user, or refreshes it if it already exists, and returns the secret key that is stored for it.
     * <p>
     * Overlapping registrations of the same device, for example on an app launch together with a token refresh, all return the same key. The first one to insert the row
     * decides the key: the registrations that lose that race hit the primary key of the insert and only refresh the metadata of the winner's row. The statements are
     * deliberately not wrapped in one transaction, so that the insert of the winner is visible to the refresh of the loser.
     *
     * @param user           the user who registers the device
     * @param token          the device token
     * @param deviceType     the type of the device token
     * @param apiType        the API type of the client
     * @param versionCode    the version of the client, may be null
     * @param expirationDate the date until which notifications are sent to the device
     * @return the secret key that the client must use to decrypt notifications
     */
    public byte[] registerDevice(User user, String token, PushNotificationDeviceType deviceType, PushNotificationApiType apiType, String versionCode, Date expirationDate) {
        long userId = user.getId();
        if (deviceConfigurationRepository.refreshRegistration(token, deviceType, userId, expirationDate, apiType, versionCode) == 0) {
            byte[] newKey = new byte[SECRET_KEY_LENGTH_IN_BYTES];
            secureRandom.nextBytes(newKey);
            try {
                deviceConfigurationRepository.insertRegistration(token, deviceType, user, expirationDate, newKey, apiType, versionCode);
            }
            catch (DataIntegrityViolationException e) {
                // Another request registered the same device between the refresh and the insert. Its key is the one that was or will be returned to the device, so keep it.
                if (deviceConfigurationRepository.refreshRegistration(token, deviceType, userId, expirationDate, apiType, versionCode) == 0) {
                    // The row is not there either, so the insert failed for another reason, e.g. the user does not exist anymore
                    throw e;
                }
            }
        }
        return deviceConfigurationRepository.findSecretKey(token, deviceType, userId).orElseThrow(() -> new IllegalStateException("Push notification registration vanished"));
    }
}
