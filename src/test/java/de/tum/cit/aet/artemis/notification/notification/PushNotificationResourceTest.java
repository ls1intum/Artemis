package de.tum.cit.aet.artemis.notification.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import java.util.Date;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationApiType;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceConfiguration;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceType;
import de.tum.cit.aet.artemis.notification.dto.PushNotificationRegisterBodyDTO;
import de.tum.cit.aet.artemis.notification.dto.PushNotificationRegisterDTO;
import de.tum.cit.aet.artemis.notification.dto.PushNotificationUnregisterRequestDTO;
import de.tum.cit.aet.artemis.notification.repository.PushNotificationDeviceConfigurationRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class PushNotificationResourceTest extends AbstractSpringIntegrationIndependentTest {

    @Autowired
    private UserTestRepository userRepository;

    @Autowired
    private PushNotificationDeviceConfigurationRepository pushNotificationDeviceConfigurationRepository;

    @Autowired
    private UserUtilService userUtilService;

    private static final String FAKE_TOKEN = "eyJhbGciOiJIUzUxMiJ9.eyJzdWIiOiJ4eDQ0eHh4IiwiYXV0aCI6IlJPTEVfVEEsUk9MRV9JTlNUUlVDVE9SLFJPTEVfVVNFUiIsImV4cCI6MjUzNDAyMjU3NjAwfQ.mm9sUblgWLp97xC5ML2z6KZ0rQucKOyP7zmmI_bINlfu_axQ1dmw7A60gzOH7kzArWtx7ZmHYQZN3RMwlKHRIA";

    private static final String UNPARSABLE_CREDENTIAL = "not-a-token-but-the-session-credential";

    private static final String USER_LOGIN = "test-user";

    private static final String FAKE_FIREBASE_TOKEN = "FakeFirebaseToken";

    private static final String OTHER_USER_LOGIN = "test-other-user";

    private User user;

    private User otherUser;

    @BeforeEach
    void setup() {
        // make sure the configurations are empty to avoid flaky tests
        pushNotificationDeviceConfigurationRepository.deleteAll();
        user = userUtilService.createAndSaveUser(USER_LOGIN);
        otherUser = userUtilService.createAndSaveUser(OTHER_USER_LOGIN);
    }

    @AfterEach
    void teardown() {
        // Delete configurations before user to respect FK constraints
        pushNotificationDeviceConfigurationRepository.deleteAll();
        userRepository.delete(user);
        userRepository.delete(otherUser);
    }

    /**
     * The credential of the request is the session token. A registration that cannot use it must not write it to the log.
     */
    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = UNPARSABLE_CREDENTIAL)
    void shouldNotLogTheCredentialWhenItCannotBeParsed() throws Exception {
        Logger resourceLogger = (Logger) LoggerFactory.getLogger("de.tum.cit.aet.artemis.notification.web.PushNotificationResource");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        resourceLogger.addAppender(appender);
        try {
            PushNotificationRegisterBodyDTO body = new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE);
            request.postWithoutLocation("/api/notification/push_notification/register", body, HttpStatus.UNAUTHORIZED, null);

            assertThat(appender.list).isNotEmpty().allSatisfy(event -> assertThat(event.getFormattedMessage()).doesNotContain(UNPARSABLE_CREDENTIAL));
        }
        finally {
            resourceLogger.detachAppender(appender);
        }
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldRegisterTokenWhenCredentialsAreValid() throws Exception {
        PushNotificationRegisterBodyDTO body = new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE);
        PushNotificationRegisterDTO response = request.postWithResponseBody("/api/notification/push_notification/register", body, PushNotificationRegisterDTO.class);
        assertThat(response.secretKey()).isNotEmpty();

        var deviceConfigurations = pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE);
        assertThat(deviceConfigurations).hasSize(1);
        PushNotificationDeviceConfiguration config = deviceConfigurations.getFirst();
        assertThat(config.getDeviceType()).isEqualTo(PushNotificationDeviceType.FIREBASE);
        assertThat(config.getExpirationDate()).isInTheFuture();
        assertThat(config.getVersionCode()).isNull();
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldReturnTheStoredKeyWhenRegisteringTheSameDeviceAgain() throws Exception {
        PushNotificationRegisterBodyDTO body = new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE);
        PushNotificationRegisterDTO first = request.postWithResponseBody("/api/notification/push_notification/register", body, PushNotificationRegisterDTO.class);
        PushNotificationRegisterDTO second = request.postWithResponseBody("/api/notification/push_notification/register", body, PushNotificationRegisterDTO.class);

        // A repeated registration (app launch, token refresh, retry after a lost response) must not rotate the key, otherwise device and server would hold different keys
        assertThat(second.secretKey()).isEqualTo(first.secretKey());

        var deviceConfigurations = pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE);
        assertThat(deviceConfigurations).hasSize(1);
        assertThat(Base64.getEncoder().encodeToString(deviceConfigurations.getFirst().getSecretKey())).isEqualTo(first.secretKey());
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldKeepTheKeyButRefreshTheMetadataWhenRegisteringTheSameDeviceAgain() throws Exception {
        PushNotificationRegisterBodyDTO firstBody = new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE, PushNotificationApiType.DEFAULT,
                "1.1.1");
        PushNotificationRegisterBodyDTO secondBody = new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE, PushNotificationApiType.DEFAULT,
                "1.2.0");
        PushNotificationRegisterDTO first = request.postWithResponseBody("/api/notification/push_notification/register", firstBody, PushNotificationRegisterDTO.class);
        PushNotificationRegisterDTO second = request.postWithResponseBody("/api/notification/push_notification/register", secondBody, PushNotificationRegisterDTO.class);

        assertThat(second.secretKey()).isEqualTo(first.secretKey());
        var deviceConfigurations = pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE);
        assertThat(deviceConfigurations).hasSize(1);
        assertThat(deviceConfigurations.getFirst().getVersionCode()).isEqualTo("1.2.0");
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldGenerateDifferentKeysForDifferentDevices() throws Exception {
        PushNotificationRegisterDTO first = request.postWithResponseBody("/api/notification/push_notification/register",
                new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE), PushNotificationRegisterDTO.class);
        PushNotificationRegisterDTO second = request.postWithResponseBody("/api/notification/push_notification/register",
                new PushNotificationRegisterBodyDTO("AnotherFakeFirebaseToken", PushNotificationDeviceType.FIREBASE), PushNotificationRegisterDTO.class);

        assertThat(second.secretKey()).isNotEqualTo(first.secretKey());
        assertThat(pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE)).hasSize(2);
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldNotTouchRegistrationsOfOtherUsersForTheSameDeviceToken() throws Exception {
        // A client-supplied token must never be able to remove the registration of another user
        var otherUsersConfiguration = new PushNotificationDeviceConfiguration(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE,
                new Date(System.currentTimeMillis() + 3_600_000), new byte[32], otherUser, PushNotificationApiType.DEFAULT, null);
        pushNotificationDeviceConfigurationRepository.save(otherUsersConfiguration);

        PushNotificationRegisterBodyDTO body = new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE);
        request.postWithResponseBody("/api/notification/push_notification/register", body, PushNotificationRegisterDTO.class);

        assertThat(pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE)).hasSize(1);
        var otherUsersRows = pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(otherUser.getId()), PushNotificationDeviceType.FIREBASE);
        assertThat(otherUsersRows).hasSize(1);
        assertThat(otherUsersRows.getFirst().getSecretKey()).isEqualTo(new byte[32]);
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldRegisterVersionCodeWhenSupplied() throws Exception {
        PushNotificationRegisterBodyDTO body = new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE, PushNotificationApiType.DEFAULT,
                "1.1.1");
        PushNotificationRegisterDTO response = request.postWithResponseBody("/api/notification/push_notification/register", body, PushNotificationRegisterDTO.class);
        assertThat(response.secretKey()).isNotEmpty();

        var deviceConfigurations = pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE);
        assertThat(deviceConfigurations).hasSize(1);
        PushNotificationDeviceConfiguration config = deviceConfigurations.getFirst();
        assertThat(config.getDeviceType()).isEqualTo(PushNotificationDeviceType.FIREBASE);
        assertThat(config.getExpirationDate()).isInTheFuture();
        assertThat(config.getVersionCode()).isEqualTo("1.1.1");
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldNotRegisterWhenWrongFormatOfVersionCodeIsSupplied() throws Exception {
        PushNotificationRegisterBodyDTO body = new PushNotificationRegisterBodyDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE, PushNotificationApiType.DEFAULT,
                "asdf");
        PushNotificationRegisterDTO response = request.postWithResponseBody("/api/push_notification/register", body, PushNotificationRegisterDTO.class);
        assertThat(response).isNull();
        var deviceConfigurations = pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE);
        assertThat(deviceConfigurations).hasSize(0);
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldUnregisterWhenRequestingWithValidToken() throws Exception {
        shouldRegisterTokenWhenCredentialsAreValid();

        var params = new LinkedMultiValueMap<String, String>();
        params.add("token", FAKE_FIREBASE_TOKEN);
        params.add("deviceType", PushNotificationDeviceType.FIREBASE.name());
        request.delete("/api/notification/push_notification/unregister", HttpStatus.OK, params);
        var deviceConfigurations = pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE);
        assertThat(deviceConfigurations).isEmpty();
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER")
    void testUnregisterNonExistentRegistration() throws Exception {
        var params = new LinkedMultiValueMap<String, String>();
        params.add("token", "Does not exist");
        params.add("deviceType", PushNotificationDeviceType.FIREBASE.name());
        request.delete("/api/notification/push_notification/unregister", HttpStatus.NOT_FOUND, params);
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER")
    void shouldRejectBlankTokenAsBadRequest() throws Exception {
        // A blank token (e.g. "...?token=&deviceType=FIREBASE") must be rejected rather than treated as a real token.
        var params = new LinkedMultiValueMap<String, String>();
        params.add("token", "");
        params.add("deviceType", PushNotificationDeviceType.FIREBASE.name());
        request.delete("/api/notification/push_notification/unregister", HttpStatus.BAD_REQUEST, params);
    }

    @Test
    @WithMockUser(username = USER_LOGIN, roles = "USER", password = FAKE_TOKEN)
    void shouldUnregisterWhenUsingDeprecatedRequestBody() throws Exception {
        shouldRegisterTokenWhenCredentialsAreValid();

        // Backwards compatibility: older (mobile) clients still pass the token and device type in the request body.
        PushNotificationUnregisterRequestDTO body = new PushNotificationUnregisterRequestDTO(FAKE_FIREBASE_TOKEN, PushNotificationDeviceType.FIREBASE);
        request.delete("/api/notification/push_notification/unregister", HttpStatus.OK, body);
        var deviceConfigurations = pushNotificationDeviceConfigurationRepository.findByUserIdIn(Set.of(user.getId()), PushNotificationDeviceType.FIREBASE);
        assertThat(deviceConfigurations).isEmpty();
    }
}
