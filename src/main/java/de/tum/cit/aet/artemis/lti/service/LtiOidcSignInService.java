package de.tum.cit.aet.artemis.lti.service;

import java.io.Serializable;
import java.time.Duration;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.security.RandomUtil;
import de.tum.cit.aet.artemis.core.config.ArtemisConfigHelper;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.lti.config.LtiEnabled;
import de.tum.cit.aet.artemis.lti.domain.LtiPlatformConfiguration;
import de.tum.cit.aet.artemis.lti.dto.Lti13LaunchRequest;
import de.tum.cit.aet.artemis.lti.repository.LtiPlatformConfigurationRepository;

/**
 * Decides whether a launch is completed after a sign-in through the identity provider of the OIDC sign-in, and keeps such launches until then.
 * <p>
 * A platform that uses the same identity provider as Artemis can be set to send the people who launch through that provider. Their account is then created and updated by
 * the OIDC sign-in from the claims of the provider, instead of being created as an internal account from the claims of the launch. The launch cannot be completed before
 * the sign-in, so it is kept in the distributed store under a random handle for a short time, and the client sends the handle back once the person is signed in. The store
 * is distributed because the sign-in can end on another node than the launch.
 */
@Lazy
@Service
@Conditional(LtiEnabled.class)
public class LtiOidcSignInService {

    /** How long a launch waits for the sign-in. It covers a sign-in at the identity provider, but not a launch that was abandoned. */
    static final Duration PENDING_LAUNCH_TIME_TO_LIVE = Duration.ofMinutes(10);

    private static final String PENDING_LAUNCHES_MAP_NAME = "ltiPendingOidcSignInLaunches";

    /**
     * A launch that waits for the sign-in.
     *
     * @param email         the email address of the launch, which the signed-in account must have
     * @param launchRequest the launch
     * @param ltiIdToken    the ID token of the launch, which the client keeps for the rest of the session
     */
    public record PendingLaunch(String email, Lti13LaunchRequest launchRequest, String ltiIdToken) implements Serializable {
    }

    private final DistributedDataProvider distributedDataProvider;

    private final LtiPlatformConfigurationRepository ltiPlatformConfigurationRepository;

    private final UserRepository userRepository;

    private final boolean oidcEnabled;

    private DistributedMap<String, PendingLaunch> pendingLaunches;

    public LtiOidcSignInService(DistributedDataProvider distributedDataProvider, LtiPlatformConfigurationRepository ltiPlatformConfigurationRepository,
            UserRepository userRepository, Environment environment) {
        this.distributedDataProvider = distributedDataProvider;
        this.ltiPlatformConfigurationRepository = ltiPlatformConfigurationRepository;
        this.userRepository = userRepository;
        this.oidcEnabled = new ArtemisConfigHelper().isOIDCEnabled(environment);
    }

    /**
     * Whether the launch is completed only after a sign-in through the identity provider. That is the case when OIDC sign-in is enabled, the platform is set to use it, and the
     * person is not signed in with the email address of the launch already. An internal account has its own password and is not linked to the identity provider, so a launch
     * for its email address keeps the sign-in with the password.
     *
     * @param clientRegistrationId the registration of the launching platform
     * @param email                the email address of the launch
     * @return true if the person has to sign in through the identity provider first
     */
    public boolean isSignInRequired(String clientRegistrationId, String email) {
        if (!oidcEnabled || !ltiPlatformConfigurationRepository.findByRegistrationId(clientRegistrationId).map(LtiPlatformConfiguration::isOidcSignIn).orElse(false)) {
            return false;
        }
        if (SecurityUtils.isAuthenticated() && email.equalsIgnoreCase(userRepository.getUser().getEmail())) {
            return false;
        }
        return userRepository.findOneByEmailIgnoreCase(email).map(user -> !user.isInternal()).orElse(true);
    }

    /**
     * Keeps the launch until the sign-in completes it.
     *
     * @param email         the email address of the launch
     * @param launchRequest the launch
     * @param ltiIdToken    the ID token of the launch
     * @return the handle that the client sends back after the sign-in
     */
    public String keepUntilSignIn(String email, Lti13LaunchRequest launchRequest, String ltiIdToken) {
        String handle = RandomUtil.generateExchangeCode();
        pendingLaunches().put(handle, new PendingLaunch(email, launchRequest, ltiIdToken), PENDING_LAUNCH_TIME_TO_LIVE);
        return handle;
    }

    /**
     * Takes the launch kept under the handle. A handle can be used once only, so a launch is never completed twice.
     *
     * @param handle the handle from the launch response
     * @return the launch, or empty if the handle is unknown, expired or already used
     */
    public Optional<PendingLaunch> take(String handle) {
        if (handle == null || handle.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(pendingLaunches().remove(handle));
    }

    /**
     * Whether the account may complete the launch: it must have the email address of the launch, because the launch is meant for the person the platform knows by it.
     *
     * @param pendingLaunch the launch
     * @param user          the signed-in account
     * @return true if the account has the email address of the launch
     */
    public static boolean isLaunchFor(PendingLaunch pendingLaunch, User user) {
        return user.getEmail() != null && pendingLaunch.email().equalsIgnoreCase(user.getEmail());
    }

    private DistributedMap<String, PendingLaunch> pendingLaunches() {
        if (pendingLaunches == null) {
            pendingLaunches = distributedDataProvider.getExpiringMap(PENDING_LAUNCHES_MAP_NAME, PENDING_LAUNCH_TIME_TO_LIVE);
        }
        return pendingLaunches;
    }
}
