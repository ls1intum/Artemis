package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;

import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;

@Configuration
@Lazy
public class ApplicationConfiguration {

    /**
     * Applies the configured Smart Quizzes toggle before this core node becomes ready.
     *
     * @param enabledOnStartup the optional startup value
     * @param featureToggles   the feature toggle service, resolved only when a value is configured
     * @return the core startup callback
     */
    @Bean
    @Profile(PROFILE_CORE)
    public ApplicationRunner smartQuizzesStartup(@Value("${artemis.hyperion.quiz-pool.enabled-on-startup:#{null}}") Optional<Boolean> enabledOnStartup,
            ObjectProvider<FeatureToggleService> featureToggles) {
        return args -> enabledOnStartup.ifPresent(enabled -> featureToggles.getObject().applySmartQuizzesStartupValue(enabled));
    }

    /**
     * Provides a no-op AuthenticationManager that throws an exception, effectively disabling authentication, when the 'buildagent' profile is active
     * and the 'core' profile is not active.
     *
     * @return the no-op AuthenticationManager
     */
    @Bean
    @Conditional(BuildAgentWithoutCoreCondition.class)
    public AuthenticationManager noopAuthenticationManager() {
        return authentication -> {
            throw new AuthenticationServiceException("Authentication is disabled");
        };
    }
}
