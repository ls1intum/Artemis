package de.tum.cit.aet.artemis.account.authentication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.web.SecurityFilterChain;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpHandlers;
import com.sun.net.httpserver.HttpServer;

import de.tum.cit.aet.artemis.account.config.OIDCConfiguration;
import de.tum.cit.aet.artemis.account.repository.oidc.DistributedOIDCAuthorizationRequestRepository;
import de.tum.cit.aet.artemis.account.security.OIDCAuthenticationFailureHandler;
import de.tum.cit.aet.artemis.account.security.OIDCAuthenticationSuccessHandler;
import de.tum.cit.aet.artemis.account.security.OIDCService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;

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
        FeatureToggleService featureToggleService() {
            return Mockito.mock(FeatureToggleService.class);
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
            assertThat(context).doesNotHaveBean(JwtDecoderFactory.class);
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

    @ParameterizedTest
    @CsvSource({ "false,oidc,RS256", "true,oidc,ES256", "false,other,RS256", "true,other,RS256" })
    void verifiesOnlyTheExpectedIdTokenAlgorithm(boolean toggleEnabled, String registrationId, String expectedAlgorithm) throws Exception {
        try (var keys = new IdTokenFixture()) {
            keys.runner().run(context -> {
                setEllipticCurveToggle(context, toggleEnabled);
                var decoder = decoderFor(context, registrationId);
                boolean expectRsa = "RS256".equals(expectedAlgorithm);
                assertThat(decoder.decode(expectRsa ? keys.rsaToken : keys.ecToken).getSubject()).isEqualTo("test-user");
                assertThatExceptionOfType(BadJwtException.class).isThrownBy(() -> decoder.decode(expectRsa ? keys.ecToken : keys.rsaToken));
            });
        }
    }

    @Test
    void switchingTheToggleTakesEffectWithoutRestartingTheContext() throws Exception {
        try (var keys = new IdTokenFixture()) {
            keys.runner().run(context -> {
                setEllipticCurveToggle(context, false);
                assertThat(decoderFor(context, "oidc").decode(keys.rsaToken).getSubject()).isEqualTo("test-user");

                setEllipticCurveToggle(context, true);
                var ellipticCurveDecoder = decoderFor(context, "oidc");
                assertThat(ellipticCurveDecoder.decode(keys.ecToken).getSubject()).isEqualTo("test-user");
                assertThatExceptionOfType(BadJwtException.class).isThrownBy(() -> ellipticCurveDecoder.decode(keys.rsaToken));

                setEllipticCurveToggle(context, false);
                var rsaDecoder = decoderFor(context, "oidc");
                assertThat(rsaDecoder.decode(keys.rsaToken).getSubject()).isEqualTo("test-user");
                assertThatExceptionOfType(BadJwtException.class).isThrownBy(() -> rsaDecoder.decode(keys.ecToken));
            });
        }
    }

    @Test
    void unavailableSignaturePolicyRejectsDecoderSelection() {
        enabledOidcContext().run(context -> {
            Mockito.when(context.getBean(FeatureToggleService.class).getFeatureState(Feature.OidcEs256IdTokens)).thenReturn(Optional.empty());
            assertThatExceptionOfType(OAuth2AuthenticationException.class).isThrownBy(() -> decoderFor(context, "oidc")).withMessage("The OIDC signature policy is unavailable");
        });
    }

    private static void setEllipticCurveToggle(AssertableApplicationContext context, boolean enabled) {
        Mockito.when(context.getBean(FeatureToggleService.class).getFeatureState(Feature.OidcEs256IdTokens)).thenReturn(Optional.of(enabled));
    }

    @SuppressWarnings("unchecked")
    private static JwtDecoder decoderFor(AssertableApplicationContext context, String registrationId) {
        var oidc = context.getBean(ClientRegistrationRepository.class).findByRegistrationId("oidc");
        var registration = ClientRegistration.withClientRegistration(oidc).registrationId(registrationId).build();
        return context.getBean(JwtDecoderFactory.class).createDecoder(registration);
    }

    /**
     * An RSA and an EC signing key served from a loopback JWKS endpoint, together with one ID token signed with each of them.
     */
    private final class IdTokenFixture implements AutoCloseable {

        private final HttpServer server;

        private final String rsaToken;

        private final String ecToken;

        IdTokenFixture() throws Exception {
            var rsaKey = new RSAKeyGenerator(2048).keyID("rsa").generate();
            var ecKey = new ECKeyGenerator(Curve.P_256).keyID("ec").generate();
            var keySet = new JWKSet(List.of(rsaKey.toPublicJWK(), ecKey.toPublicJWK()));
            rsaToken = signedIdToken(JWSAlgorithm.RS256, rsaKey.getKeyID(), new RSASSASigner(rsaKey));
            ecToken = signedIdToken(JWSAlgorithm.ES256, ecKey.getKeyID(), new ECDSASigner(ecKey));
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/jwks.json", HttpHandlers.of(200, Headers.of("Content-Type", "application/json"), keySet.toString()));
            server.start();
        }

        ApplicationContextRunner runner() {
            return enabledOidcContext()
                    .withPropertyValues("spring.security.oauth2.client.provider.oidc.jwk-set-uri=http://127.0.0.1:" + server.getAddress().getPort() + "/jwks.json");
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static String signedIdToken(JWSAlgorithm algorithm, String keyId, JWSSigner signer) throws JOSEException {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer("http://test-issuer").subject("test-user").audience("test-id").issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300))).build();
        var token = new SignedJWT(new JWSHeader.Builder(algorithm).keyID(keyId).build(), claims);
        token.sign(signer);
        return token.serialize();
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
