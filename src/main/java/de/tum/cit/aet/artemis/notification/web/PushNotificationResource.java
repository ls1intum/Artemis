package de.tum.cit.aet.artemis.notification.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;
import java.util.regex.Pattern;

import jakarta.validation.Valid;

import javax.crypto.KeyGenerator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationApiType;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceConfiguration;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceConfigurationId;
import de.tum.cit.aet.artemis.notification.domain.push_notification.PushNotificationDeviceType;
import de.tum.cit.aet.artemis.notification.dto.PushNotificationRegisterBodyDTO;
import de.tum.cit.aet.artemis.notification.dto.PushNotificationRegisterDTO;
import de.tum.cit.aet.artemis.notification.dto.PushNotificationUnregisterRequestDTO;
import de.tum.cit.aet.artemis.notification.repository.PushNotificationDeviceConfigurationRepository;
import io.jsonwebtoken.ExpiredJwtException;

/**
 * Rest Controller for managing push notification device tokens for native clients.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.MOBILE_APPS)
@RestController
@RequestMapping("api/notification/push_notification/")
public class PushNotificationResource {

    private static final Logger log = LoggerFactory.getLogger(PushNotificationResource.class);

    private static final KeyGenerator aesKeyGenerator;

    private static final Pattern VERSION_CODE_PATTERN = Pattern.compile("^\\d+\\.\\d+\\.\\d+$");

    private final TokenProvider tokenProvider;

    static {
        try {
            aesKeyGenerator = KeyGenerator.getInstance("AES");
            aesKeyGenerator.init(256, new SecureRandom());
        }
        catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    private final PushNotificationDeviceConfigurationRepository pushNotificationDeviceConfigurationRepository;

    private final UserRepository userRepository;

    public PushNotificationResource(TokenProvider tokenProvider, PushNotificationDeviceConfigurationRepository pushNotificationDeviceConfigurationRepository,
            UserRepository userRepository) {
        this.tokenProvider = tokenProvider;
        this.pushNotificationDeviceConfigurationRepository = pushNotificationDeviceConfigurationRepository;
        this.userRepository = userRepository;
    }

    /**
     * API Endpoint which native clients use to register with their device token to enable push notification support.
     * <p>
     * Registering is idempotent per user and device token: a repeated registration (app launch, token refresh, a retry after a lost response) returns the key that is already
     * stored instead of generating a new one. A new key on every call would make the key held by the device and the key held by the server diverge whenever a response is lost
     * or two registrations overlap, and every notification encrypted with the server's key would then be undecryptable on the device.
     *
     * @param pushNotificationRegisterBody contains all information required to store the device token for a specific user
     * @return an DTO containing information about the encryption
     */
    @PostMapping("register")
    @EnforceAtLeastStudent
    public ResponseEntity<PushNotificationRegisterDTO> register(@Valid @RequestBody PushNotificationRegisterBodyDTO pushNotificationRegisterBody) {
        String token = getToken();

        Date expirationDate;

        // This cannot throw an error as it must have been valid to even call this method
        try {
            expirationDate = tokenProvider.getExpirationDate(token);
        }
        catch (ExpiredJwtException e) {
            log.error("Expired token of a push notification registration", e);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        catch (Exception ex) {
            log.error("Cannot parse the token of a push notification registration", ex);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        if (pushNotificationRegisterBody.versionCode() != null && !VERSION_CODE_PATTERN.matcher(pushNotificationRegisterBody.versionCode()).matches()) {
            throw new IllegalArgumentException("Version code is not valid");
        }

        User user = userRepository.getUser();
        final var deviceId = new PushNotificationDeviceConfigurationId(user, pushNotificationRegisterBody.token(), pushNotificationRegisterBody.deviceType());
        final byte[] secretKey = pushNotificationDeviceConfigurationRepository.findById(deviceId).map(PushNotificationDeviceConfiguration::getSecretKey)
                .orElseGet(() -> aesKeyGenerator.generateKey().getEncoded());

        final var deviceConfiguration = getPushNotificationDeviceConfiguration(user, pushNotificationRegisterBody, expirationDate, secretKey);
        pushNotificationDeviceConfigurationRepository.save(deviceConfiguration);

        // Return the key that is stored now: if a concurrent registration of the same device won the race, the client must get the winner's key
        final byte[] storedKey = pushNotificationDeviceConfigurationRepository.findById(deviceId).map(PushNotificationDeviceConfiguration::getSecretKey).orElse(secretKey);
        var encodedKey = Base64.getEncoder().encodeToString(storedKey);

        return ResponseEntity.ok(new PushNotificationRegisterDTO(encodedKey, Constants.PUSH_NOTIFICATION_ENCRYPTION_ALGORITHM));
    }

    private PushNotificationDeviceConfiguration getPushNotificationDeviceConfiguration(User user, PushNotificationRegisterBodyDTO pushNotificationRegisterBody, Date expirationDate,
            byte[] secretKey) {
        PushNotificationApiType apiType = pushNotificationRegisterBody.apiType() != null ? pushNotificationRegisterBody.apiType() : PushNotificationApiType.DEFAULT;

        // Use getReferenceById to get a managed entity reference (required by Hibernate 7 for @IdClass entities)
        User managedUser = userRepository.getReferenceById(user.getId());

        return new PushNotificationDeviceConfiguration(pushNotificationRegisterBody.token(), pushNotificationRegisterBody.deviceType(), expirationDate, secretKey, managedUser,
                apiType, pushNotificationRegisterBody.versionCode());
    }

    /**
     * API Endpoint used by native clients to unregister for push notifications.
     * <p>
     * The token and device type should be passed as query parameters. Passing them in a request body is
     * <strong>deprecated</strong> and only kept temporarily for backwards compatibility with older mobile app versions;
     * it will be removed once those clients have migrated (tracked in {@code DELETE_REQUEST_BODY_BASELINE}).
     *
     * @param token      the device token that should be removed for the current user (query parameter)
     * @param deviceType the type of the device the token belongs to (query parameter)
     * @param body       deprecated: the token and device type passed in the request body (older clients only)
     * @return HttpStatus as ResponseEntity
     */
    @DeleteMapping("unregister")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> unregister(@RequestParam(required = false) String token, @RequestParam(required = false) PushNotificationDeviceType deviceType,
            @RequestBody(required = false) PushNotificationUnregisterRequestDTO body) {
        // Prefer the query parameters; fall back to the deprecated request body for older (mobile) clients.
        String effectiveToken = StringUtils.hasText(token) ? token : (body != null ? body.token() : null);
        PushNotificationDeviceType effectiveDeviceType = deviceType != null ? deviceType : (body != null ? body.deviceType() : null);
        if (!StringUtils.hasText(effectiveToken) || effectiveDeviceType == null) {
            return ResponseEntity.badRequest().build();
        }
        if (body != null) {
            log.warn("Deprecated request body used to unregister a push-notification device; clients should pass 'token' and 'deviceType' as query parameters instead.");
        }

        final var deviceId = new PushNotificationDeviceConfigurationId(userRepository.getUser(), effectiveToken, effectiveDeviceType);

        if (!pushNotificationDeviceConfigurationRepository.existsById(deviceId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }

        pushNotificationDeviceConfigurationRepository.deleteById(deviceId);

        return ResponseEntity.ok().build();
    }

    private String getToken() {
        // TODO: we should rather get the token from the cookie, e.g. something like Cookie jwtCookie = WebUtils.getCookie(httpServletRequest, JWT_COOKIE_NAME);
        UsernamePasswordAuthenticationToken auth = (UsernamePasswordAuthenticationToken) SecurityContextHolder.getContext().getAuthentication();
        return (String) auth.getCredentials();
    }
}
