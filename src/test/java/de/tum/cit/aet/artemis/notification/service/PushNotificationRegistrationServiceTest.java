package de.tum.cit.aet.artemis.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationApiType;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceType;
import de.tum.cit.aet.artemis.notification.repository.PushNotificationDeviceConfigurationRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class PushNotificationRegistrationServiceTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String USER_LOGIN = "registration-test-user";

    private static final int PARALLEL_REGISTRATIONS = 8;

    private static final int ROUNDS = 25;

    @Autowired
    private PushNotificationRegistrationService registrationService;

    @Autowired
    private PushNotificationDeviceConfigurationRepository deviceConfigurationRepository;

    @Autowired
    private UserTestRepository userRepository;

    @Autowired
    private UserUtilService userUtilService;

    private User user;

    private Date expirationDate;

    @BeforeEach
    void setup() {
        deviceConfigurationRepository.deleteAll();
        user = userUtilService.createAndSaveUser(USER_LOGIN);
        expirationDate = new Date(System.currentTimeMillis() + 3_600_000);
    }

    @AfterEach
    void teardown() {
        deviceConfigurationRepository.deleteAll();
        userRepository.delete(user);
    }

    /**
     * Overlapping first registrations of one device must all return the key that ends up stored. Otherwise the device keeps a key that the server no longer uses and every
     * notification fails to decrypt. The rounds repeat the race with fresh device tokens, because a single overlap is easy to miss.
     */
    @Test
    void overlappingFirstRegistrationsReturnTheStoredKey() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REGISTRATIONS);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String token = "concurrent-device-token-" + round;
                CyclicBarrier startTogether = new CyclicBarrier(PARALLEL_REGISTRATIONS);
                List<Future<byte[]>> registrations = new ArrayList<>();
                for (int i = 0; i < PARALLEL_REGISTRATIONS; i++) {
                    Callable<byte[]> registration = () -> {
                        startTogether.await();
                        return registrationService.registerDevice(user, token, PushNotificationDeviceType.APNS, PushNotificationApiType.IOS_V2, "3.3.1", expirationDate);
                    };
                    registrations.add(executor.submit(registration));
                }

                Set<String> returnedKeys = new java.util.HashSet<>();
                for (Future<byte[]> registration : registrations) {
                    returnedKeys.add(Base64.getEncoder().encodeToString(registration.get()));
                }

                byte[] storedKey = deviceConfigurationRepository.findSecretKey(token, PushNotificationDeviceType.APNS, user.getId()).orElseThrow();
                assertThat(returnedKeys).as("round %d: every registration must return the stored key", round).containsExactly(Base64.getEncoder().encodeToString(storedKey));
                assertThat(deviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.APNS))
                        .filteredOn(config -> config.getToken().equals(token)).hasSize(1);
            }
        }
        finally {
            executor.shutdownNow();
        }
    }

    @Test
    void insertNeverReplacesTheKeyOfAnExistingRegistration() {
        byte[] firstKey = new byte[32];
        byte[] otherKey = new byte[32];
        otherKey[0] = 1;
        deviceConfigurationRepository.insertRegistration("existing-token", PushNotificationDeviceType.APNS, user, expirationDate, firstKey, PushNotificationApiType.IOS_V2, null);

        assertThatThrownBy(() -> deviceConfigurationRepository.insertRegistration("existing-token", PushNotificationDeviceType.APNS, user, expirationDate, otherKey,
                PushNotificationApiType.IOS_V2, null)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(deviceConfigurationRepository.findSecretKey("existing-token", PushNotificationDeviceType.APNS, user.getId()))
                .hasValueSatisfying(key -> assertThat(key).isEqualTo(firstKey));
    }

    @Test
    void refreshKeepsTheKeyAndUpdatesTheMetadata() {
        byte[] key = registrationService.registerDevice(user, "refresh-token", PushNotificationDeviceType.APNS, PushNotificationApiType.DEFAULT, "1.0.0", expirationDate);
        Date laterExpiration = new Date(expirationDate.getTime() + 3_600_000);

        byte[] keyAfterRefresh = registrationService.registerDevice(user, "refresh-token", PushNotificationDeviceType.APNS, PushNotificationApiType.IOS_V2, "1.1.0",
                laterExpiration);

        assertThat(keyAfterRefresh).isEqualTo(key);
        var configuration = deviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.APNS).getFirst();
        assertThat(configuration.getApiType()).isEqualTo(PushNotificationApiType.IOS_V2);
        assertThat(configuration.getVersionCode()).isEqualTo("1.1.0");
        assertThat(configuration.getExpirationDate().getTime()).isEqualTo(laterExpiration.getTime());
    }
}
