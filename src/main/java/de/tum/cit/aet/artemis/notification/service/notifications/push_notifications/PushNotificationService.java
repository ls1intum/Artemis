package de.tum.cit.aet.artemis.notification.service.notifications.push_notifications;

import java.nio.charset.StandardCharsets;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.NoSuchPaddingException;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.retry.RetryCallback;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceConfiguration;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceType;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationRecipientDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationSerializedDTO;
import de.tum.cit.aet.artemis.notification.repository.PushNotificationDeviceConfigurationRepository;

/**
 * Wraps the sending of iOS and Android Notifications to the Relay Service
 * Implements the encryption of the payload
 */
public abstract class PushNotificationService {

    private static final SecureRandom random = new SecureRandom();

    private static final int RELAY_MAX_ATTEMPTS = 4;

    protected final JsonMapper mapper = JsonObjectMapper.get();

    private static final Logger log = LoggerFactory.getLogger(PushNotificationService.class);

    private final RestClient restClient;

    protected final Executor taskExecutor;

    protected PushNotificationService(RestClient restClient, Executor taskExecutor) {
        this.restClient = restClient;
        this.taskExecutor = taskExecutor;
    }

    /**
     * Send all the notifications requests to the endpoint. Potentially, optimize the sending using a batched request.
     *
     * @param requests           the requests previously built using buildSendRequest
     * @param relayServerBaseUrl the url of the relay
     */
    void sendNotificationRequestsToEndpoint(List<RelayNotificationRequest> requests, String relayServerBaseUrl) {
        // Dispatch on the application task executor, not the common ForkJoinPool. sendRelayRequest retries up to four
        // times with a backoff that reaches a minute, so a batch of notifications would otherwise occupy common-pool
        // threads for minutes, and the common pool is shared with every parallel stream in the JVM.
        // execute() rather than CompletableFuture.runAsync(..., taskExecutor): the future would be discarded, and a
        // discarded future swallows the throwable. taskExecutor is an ExceptionHandlingAsyncTaskExecutor, so handing
        // it the task directly means a relay failure is logged instead of vanishing.
        requests.forEach(request -> taskExecutor.execute(() -> sendSpecificNotificationRequestsToEndpoint(List.of(request), relayServerBaseUrl)));
    }

    /**
     * Sends the actual request to the Hermes Relay Service (see here: <a href="https://github.com/ls1intum/Hermes">...</a>)
     * It uses exponential backoff to retry once the request fails
     *
     * @param body               to be sent to Hermes. Differs between iOS and Android
     * @param relayServerBaseUrl the url where Hermes is hosted
     */
    void sendRelayRequest(String body, String relayServerBaseUrl) {
        RetryTemplate template = RetryTemplate.builder().exponentialBackoff(1000, 4, 60L * 1000).retryOn(RestClientException.class).maxAttempts(RELAY_MAX_ATTEMPTS).build();

        try {
            template.execute((RetryCallback<Void, RestClientException>) context -> {
                restClient.post().uri(relayServerBaseUrl + getRelayPath()).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity();

                return null;
            });
        }
        catch (RestClientException e) {
            // The message names the cause (connection error or status of the relay) without the notification, which is in the request body
            log.error("Could not send {} notifications to the relay server after {} attempts: {}", getDeviceType(), RELAY_MAX_ATTEMPTS, e.getMessage());
        }
    }

    /**
     * Encrypts and sends the course notification to the hermes service.
     *
     * @param courseNotification DTO to be sent via the channel the implementing service is responsible for
     * @param recipients         who should be contacted
     */
    @Async
    public void sendCourseNotification(CourseNotificationDTO courseNotification, Set<CourseNotificationRecipientDTO> recipients) {
        final var recipientIds = recipients.stream().map(CourseNotificationRecipientDTO::id).collect(Collectors.toSet());
        final var userDeviceConfigurations = getRepository().findByUserIdIn(recipientIds, getDeviceType());
        if (userDeviceConfigurations.isEmpty()) {
            return;
        }

        var serializedNotification = new CourseNotificationSerializedDTO(courseNotification);
        var notificationData = new PushNotificationDataDTO(serializedNotification);

        encryptAndSendPushNotifications(notificationData, userDeviceConfigurations);
    }

    /**
     * Encrypts and sends the data to the hermes service.
     *
     * @param notificationData         DTO to be sent via the channel the implementing service is responsible for
     * @param userDeviceConfigurations devices to be contacted
     */
    private void encryptAndSendPushNotifications(PushNotificationDataDTO notificationData, List<PushNotificationDeviceConfiguration> userDeviceConfigurations) {
        final String relayServerBaseUrl = getRelayBaseUrl();

        if (relayServerBaseUrl.isEmpty()) {
            return;
        }

        try {
            var payload = mapper.writeValueAsString(notificationData);
            final byte[] initializationVector = new byte[16];

            List<RelayNotificationRequest> notificationRequests = userDeviceConfigurations.stream().flatMap(deviceConfiguration -> {
                random.nextBytes(initializationVector);

                SecretKey key = new SecretKeySpec(deviceConfiguration.getSecretKey(), "AES");

                String ivAsString = Base64.getEncoder().encodeToString(initializationVector);
                Optional<String> payloadCiphertext = encrypt(payload, key, initializationVector);

                return payloadCiphertext.stream()
                        .map(s -> new RelayNotificationRequest(ivAsString, s, deviceConfiguration.getToken(), deviceConfiguration.getApiType().getDatabaseKey()));
            }).toList();

            sendNotificationRequestsToEndpoint(notificationRequests, relayServerBaseUrl);
        }
        catch (JacksonException e) {
            log.error("Error creating push notification payload!", e);
        }
    }

    protected abstract PushNotificationDeviceConfigurationRepository getRepository();

    abstract PushNotificationDeviceType getDeviceType();

    abstract String getRelayBaseUrl();

    abstract String getRelayPath();

    abstract void sendSpecificNotificationRequestsToEndpoint(List<RelayNotificationRequest> requests, String relayServerBaseUrl);

    /**
     * Perform symmetric AES encryption.
     *
     * @param payload              the text to encrypt
     * @param key                  the secret key to encrypt with
     * @param initializationVector the initialization vector needed for CBC
     * @return the ciphertext
     */
    private static Optional<String> encrypt(@NonNull String payload, SecretKey key, byte[] initializationVector) {
        try {
            // We need to get a fresh instance here for every notification to avoid a race condition between tasks
            // Reviewed accepted risk (Sonar S5542): the cipher is a wire contract with the installed mobile apps, see Constants.PUSH_NOTIFICATION_ENCRYPTION_ALGORITHM for the
            // reasoning and the migration path.
            var cipher = Cipher.getInstance(Constants.PUSH_NOTIFICATION_ENCRYPTION_ALGORITHM); // NOSONAR // codeql[java/weak-cryptographic-algorithm]

            cipher.init(Cipher.ENCRYPT_MODE, key, new IvParameterSpec(initializationVector));

            return Optional.of(Base64.getEncoder().encodeToString(cipher.doFinal(payload.getBytes(StandardCharsets.UTF_8))));
        }
        catch (InvalidKeyException | InvalidAlgorithmParameterException | IllegalBlockSizeException | BadPaddingException | NoSuchPaddingException | NoSuchAlgorithmException e) {
            log.error("Error encrypting push notification payload!", e);
            return Optional.empty();
        }
    }
}
