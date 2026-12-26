package de.tum.cit.aet.artemis.account.authentication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;

import de.tum.cit.aet.artemis.account.config.OIDCConfiguration;
import de.tum.cit.aet.artemis.account.repository.oidc.DistributedOIDCAuthorizationRequestRepository;
import de.tum.cit.aet.artemis.account.security.OIDCAuthenticationFailureHandler;
import de.tum.cit.aet.artemis.account.security.OIDCAuthenticationSuccessHandler;
import de.tum.cit.aet.artemis.account.security.OIDCService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;

/**
 * Isolated configuration tests ensuring that OIDC beans and the custom SecurityFilterChain
 * are conditionally instantiated based on the feature toggle state.
 * This test avoids dirtying the heavy Spring context and its infrastructure dependencies.
 */
class OIDCConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(SecurityAutoConfiguration.class))
            .withUserConfiguration(MockDependenciesConfiguration.class, OIDCConfiguration.class);

    @Configuration
    @Lazy
    static class MockDependenciesConfiguration {

        @Bean
        OIDCService oidcService() {
            return Mockito.mock(OIDCService.class);
        }

        @Bean
        OIDCAuthenticationSuccessHandler oidcAuthenticationSuccessHandler() {
            return Mockito.mock(OIDCAuthenticationSuccessHandler.class);
        }

        @Bean
        OIDCAuthenticationFailureHandler oidcAuthenticationFailureHandler() {
            return Mockito.mock(OIDCAuthenticationFailureHandler.class);
        }

        @Bean
        DistributedOIDCAuthorizationRequestRepository distributedOIDCAuthorizationRequestRepository() {
            return Mockito.mock(DistributedOIDCAuthorizationRequestRepository.class);
        }

        @Bean
        RateLimitService rateLimitService() {
            return Mockito.mock(RateLimitService.class);
        }
    }

    @Test
    void testOidcBeansAreNotInstantiatedWhenDisabled() {
        this.contextRunner.withPropertyValues("artemis.user-management.oidc.enabled=false").run(context -> {
            // If oidc is disabled, there are no beans for oidc authentication flow
            assertThat(context).doesNotHaveBean(OIDCConfiguration.class);
            assertThat(context).doesNotHaveBean(ClientRegistrationRepository.class);
            assertThat(context).doesNotHaveBean(SecurityFilterChain.class);
        });
    }

    @Test
    void testOidcBeansAndFilterChainAreWiredWhenEnabled() {
        this.contextRunner
                .withPropertyValues("artemis.user-management.oidc.enabled=true", "spring.security.oauth2.client.registration.oidc.client-id=test-id",
                        "spring.security.oauth2.client.registration.oidc.client-secret=test-secret", "spring.security.oauth2.client.provider.oidc.issuer-uri=http://test-issuer")
                .run(context -> {
                    // if oidc is enabled, there are according beans
                    assertThat(context).hasSingleBean(OIDCConfiguration.class);
                    assertThat(context).hasSingleBean(ClientRegistrationRepository.class);
                    assertThat(context).hasSingleBean(SecurityFilterChain.class);
                });
    }

    @Test
    void testScopesDefaultToOpenidProfileEmailWhenNoneAreConfigured() {
        assertThat(requestedScopes(enabledOidcContext())).containsExactly("openid", "profile", "email");
    }

    @Test
    void testScopesDefaultToOpenidProfileEmailWhenTheConfiguredValueIsBlank() {
        assertThat(requestedScopes(enabledOidcContext().withPropertyValues("spring.security.oauth2.client.registration.oidc.scope="))).containsExactly("openid", "profile",
                "email");
    }

    @Test
    void testScopesAreReadFromAYamlStyleList() {
        // the form of application-oidc.yml and of every list written in a YAML configuration file
        assertThat(requestedScopes(enabledOidcContext().withPropertyValues("spring.security.oauth2.client.registration.oidc.scope[0]=openid",
                "spring.security.oauth2.client.registration.oidc.scope[1]=profile", "spring.security.oauth2.client.registration.oidc.scope[2]=email",
                "spring.security.oauth2.client.registration.oidc.scope[3]=imMatrikelNr"))).containsExactly("openid", "profile", "email", "imMatrikelNr");
    }

    @Test
    void testScopesAreReadFromIndexedEnvironmentVariables() {
        // the form of the test server deployments: one environment variable per scope
        assertThat(requestedScopes(enabledOidcContext().withInitializer(context -> addSystemEnvironment(context,
                Map.of("SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_OIDC_SCOPE_0", "openid", "SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_OIDC_SCOPE_1", "profile",
                        "SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_OIDC_SCOPE_2", "email", "SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_OIDC_SCOPE_3", "imMatrikelNr")))))
                .containsExactly("openid", "profile", "email", "imMatrikelNr");
    }

    @Test
    void testScopesAreReadFromACommaSeparatedEnvironmentVariable() {
        assertThat(requestedScopes(enabledOidcContext()
                .withInitializer(context -> addSystemEnvironment(context, Map.of("SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_OIDC_SCOPE", "openid,profile,email,imMatrikelNr")))))
                .containsExactly("openid", "profile", "email", "imMatrikelNr");
    }

    /**
     * Spring asserts that the principal has the name attribute of the registration. A login claim that the identity provider did not release would then fail with an
     * exception that no authentication handler catches, so the registration names the subject, which every ID token has.
     */
    @Test
    void testALoginWithoutTheLoginClaimReachesTheCheckOfArtemis() {
        AtomicReference<ClientRegistration> registration = new AtomicReference<>();
        enabledOidcContext().run(context -> registration.set(context.getBean(ClientRegistrationRepository.class).findByRegistrationId("oidc")));
        assertThat(registration.get().getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName()).isEqualTo(IdTokenClaimNames.SUB);

        Instant issuedAt = Instant.parse("2026-12-01T00:00:00Z");
        var idToken = new OidcIdToken("id-token", issuedAt, issuedAt.plusSeconds(3600), Map.of(IdTokenClaimNames.SUB, "1234567890", "email", "student@artemis.local"));
        var accessToken = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access-token", issuedAt, issuedAt.plusSeconds(3600));
        // without a UserInfo endpoint, Spring builds the user from the ID token alone, which is all this test needs
        var withoutUserInfo = ClientRegistration.withClientRegistration(registration.get()).userInfoUri(null).build();

        // Spring builds the user without the login claim, so that OIDCService can reject the login with an error that the failure handler answers
        OidcUser user = new OidcUserService().loadUser(new OidcUserRequest(withoutUserInfo, accessToken, idToken));

        assertThat(user.getName()).isEqualTo("1234567890");
        assertThat(user.<String>getAttribute("preferred_username")).isNull();
    }

    private ApplicationContextRunner enabledOidcContext() {
        return this.contextRunner.withPropertyValues("artemis.user-management.oidc.enabled=true", "spring.security.oauth2.client.registration.oidc.client-id=test-id",
                "spring.security.oauth2.client.registration.oidc.client-secret=test-secret", "spring.security.oauth2.client.provider.oidc.issuer-uri=http://test-issuer");
    }

    /**
     * Adds environment variables the way the operating system provides them. Spring Boot only maps {@code _0} to {@code [0]} for a property source with this exact name.
     */
    private static void addSystemEnvironment(ConfigurableApplicationContext context, Map<String, Object> variables) {
        context.getEnvironment().getPropertySources().addFirst(new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));
    }

    private static Set<String> requestedScopes(ApplicationContextRunner runner) {
        AtomicReference<Set<String>> scopes = new AtomicReference<>();
        runner.run(context -> scopes.set(context.getBean(ClientRegistrationRepository.class).findByRegistrationId("oidc").getScopes()));
        return scopes.get();
    }
}
