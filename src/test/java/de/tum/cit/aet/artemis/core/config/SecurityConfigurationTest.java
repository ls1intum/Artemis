package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.filter.CorsFilter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.tum.cit.aet.artemis.account.security.passkey.ArtemisPasskeyWebAuthnConfigurer;
import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.account.service.user.PasswordService;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.ElevatedAccessService;
import de.tum.cit.aet.artemis.core.service.ModuleFeatureService;
import de.tum.cit.aet.artemis.core.service.PasskeyTokenRenewalService;
import de.tum.cit.aet.artemis.lti.config.CustomLti13Configurer;
import de.tum.cit.aet.artemis.lti.config.CustomLti13Configurer.PlatformOrigins;

@Isolated("Captures security-header warnings while Spring startup can suppress JVM-wide logging")
class SecurityConfigurationTest {

    /** The shipped default of artemis.user-management.max-session-lifetime-in-seconds, thirty days. */
    private static final long DEFAULT_MAX_SESSION_LIFETIME_IN_SECONDS = 2_592_000L;

    private SecurityConfiguration securityConfiguration;

    private ModuleFeatureService moduleFeatureService;

    @BeforeEach
    void setUp() {
        // Mock all dependencies
        CorsFilter corsFilter = mock(CorsFilter.class);
        Optional<CustomLti13Configurer> customLti13Configurer = Optional.empty();
        Optional<ArtemisPasskeyWebAuthnConfigurer> passkeyWebAuthnConfigurer = Optional.empty();
        PasswordService passwordService = mock(PasswordService.class);
        TokenProvider tokenProvider = mock(TokenProvider.class);
        JWTCookieService jwtCookieService = mock(JWTCookieService.class);
        moduleFeatureService = mock(ModuleFeatureService.class);

        securityConfiguration = createSecurityConfiguration(DEFAULT_MAX_SESSION_LIFETIME_IN_SECONDS);
    }

    /**
     * Builds a configuration with the given session lifetime, everything else mocked.
     *
     * @param maxSessionLifetimeInSeconds the value under test
     * @return the configuration, if the constructor accepts the lifetime
     */
    private SecurityConfiguration createSecurityConfiguration(long maxSessionLifetimeInSeconds) {
        // Never resolved here: these tests only exercise the session lifetime validation in the constructor.
        ObjectProvider<ElevatedAccessService> elevatedAccessService = mock();
        return new SecurityConfiguration(mock(CorsFilter.class), Optional.empty(), Optional.empty(), mock(PasswordService.class), mock(TokenProvider.class),
                mock(JWTCookieService.class), mock(PasskeyTokenRenewalService.class), mock(UserSessionService.class), moduleFeatureService, elevatedAccessService,
                maxSessionLifetimeInSeconds);
    }

    @Test
    void testValidatePasskeyConfiguration_whenPasskeyDisabled_shouldNotThrow() {
        // Given: Passkey is disabled
        when(moduleFeatureService.isPasskeyEnabled()).thenReturn(false);

        // Set token validity to 0 (invalid)
        ReflectionTestUtils.setField(securityConfiguration, "tokenValidityInSecondsForPasskey", 0L);

        // Then: Validation should not throw exception since passkey is disabled
        assertThatCode(() -> securityConfiguration.validatePasskeyAllowedOriginConfiguration()).doesNotThrowAnyException();
    }

    @Test
    void testValidatePasskeyConfiguration_whenPasskeyEnabledWithValidTokenValidity_shouldNotThrow() {
        // Given: Passkey is enabled with valid token validity
        when(moduleFeatureService.isPasskeyEnabled()).thenReturn(true);
        ReflectionTestUtils.setField(securityConfiguration, "tokenValidityInSecondsForPasskey", 15552000L);

        // Then: Validation should not throw exception
        assertThatCode(() -> securityConfiguration.validatePasskeyAllowedOriginConfiguration()).doesNotThrowAnyException();
    }

    @Test
    void testValidatePasskeyConfiguration_whenPasskeyEnabledWithZeroTokenValidity_shouldThrow() {
        // Given: Passkey is enabled with zero token validity
        when(moduleFeatureService.isPasskeyEnabled()).thenReturn(true);
        ReflectionTestUtils.setField(securityConfiguration, "tokenValidityInSecondsForPasskey", 0L);

        // Then: Validation should throw IllegalStateException
        assertThatThrownBy(() -> securityConfiguration.validatePasskeyAllowedOriginConfiguration()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Token validity in seconds for passkey must be greater than 0");
    }

    @Test
    void testValidatePasskeyConfiguration_whenPasskeyEnabledWithNegativeTokenValidity_shouldThrow() {
        // Given: Passkey is enabled with negative token validity
        when(moduleFeatureService.isPasskeyEnabled()).thenReturn(true);
        ReflectionTestUtils.setField(securityConfiguration, "tokenValidityInSecondsForPasskey", -100L);

        // Then: Validation should throw IllegalStateException
        assertThatThrownBy(() -> securityConfiguration.validatePasskeyAllowedOriginConfiguration()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Token validity in seconds for passkey must be greater than 0");
    }

    @Test
    void contentSecurityPolicy_allowsNoInlineScriptsNorEval() {
        String policy = SecurityConfiguration.CSP_POLICY_DIRECTIVES;

        assertThat(policy).contains("object-src 'none'").contains("script-src 'self' 'wasm-unsafe-eval' https://www.youtube.com");
        assertThat(policy).doesNotContain("'unsafe-inline'").doesNotContain("'unsafe-eval'");
    }

    @Test
    void contentSecurityPolicy_allowsTheInlineScriptsOfTheClientByHash() {
        ReflectionTestUtils.setField(securityConfiguration, "inlineScriptSources", List.of("'sha256-abc='", "'sha256-def='"));

        assertThat(securityConfiguration.contentSecurityPolicy(false, List.of()))
                .contains("script-src 'self' 'sha256-abc=' 'sha256-def=' 'wasm-unsafe-eval' https://www.youtube.com").doesNotContain("'unsafe-inline'")
                .endsWith("frame-ancestors 'none'");
    }

    @Test
    void writeContentSecurityPolicy_setsTheApplicationPolicy() {
        // A packaged client on the classpath would add the hashes of its inline scripts to the policy
        ReflectionTestUtils.setField(securityConfiguration, "inlineScriptSources", List.of());
        var response = new MockHttpServletResponse();

        securityConfiguration.writeContentSecurityPolicy(new MockHttpServletRequest(), response);

        assertThat(response.getHeader("Content-Security-Policy")).startsWith(SecurityConfiguration.CSP_POLICY_DIRECTIVES);
    }

    @Test
    void writeContentSecurityPolicy_replacesAnEarlierPolicyInTheApplicationChain() {
        var response = new MockHttpServletResponse();
        response.setHeader("Content-Security-Policy", "script-src 'unsafe-inline'");

        securityConfiguration.writeContentSecurityPolicy(new MockHttpServletRequest(), response);

        assertThat(response.getHeaders("Content-Security-Policy")).containsExactly(securityConfiguration.currentContentSecurityPolicy());
    }

    @Test
    void contentSecurityPolicy_withoutLti_forbidsFraming() {
        assertThat(securityConfiguration.contentSecurityPolicy(false, List.of())).contains("base-uri 'self'").endsWith("frame-ancestors 'none'");
    }

    @Test
    void contentSecurityPolicy_withLti_leavesFramingToTheLtiConfiguration() {
        assertThat(securityConfiguration.contentSecurityPolicy(true, List.of())).contains("base-uri 'self'").doesNotContain("frame-ancestors");
    }

    @Test
    void contentSecurityPolicy_withConfiguredOrigins_listsThem() {
        ReflectionTestUtils.setField(securityConfiguration, "frameAncestors", "https://lms.example.org, https://*.example.com:8443");

        assertThat(securityConfiguration.contentSecurityPolicy(true, List.of())).endsWith("frame-ancestors 'self' https://lms.example.org https://*.example.com:8443");
        assertThat(securityConfiguration.contentSecurityPolicy(false, List.of())).endsWith("frame-ancestors 'self' https://lms.example.org https://*.example.com:8443");
    }

    @Test
    void contentSecurityPolicy_withLtiPlatformsOnly_allowsTheirOriginsToEmbed() {
        assertThat(securityConfiguration.contentSecurityPolicy(true, List.of("https://moodle.example.org", "https://lms.example.com:8443")))
                .endsWith("frame-ancestors 'self' https://moodle.example.org https://lms.example.com:8443");
    }

    @Test
    void contentSecurityPolicy_withLtiPlatformsAndConfiguredOrigins_listsBoth() {
        ReflectionTestUtils.setField(securityConfiguration, "frameAncestors", "https://extra.example.org, https://moodle.example.org");

        assertThat(securityConfiguration.contentSecurityPolicy(true, List.of("https://moodle.example.org")))
                .endsWith("frame-ancestors 'self' https://moodle.example.org https://extra.example.org");
    }

    @Test
    void contentSecurityPolicy_withoutLtiPlatforms_staysAsBefore() {
        assertThat(securityConfiguration.contentSecurityPolicy(true, List.of())).doesNotContain("frame-ancestors");
        assertThat(securityConfiguration.contentSecurityPolicy(false, List.of())).endsWith("frame-ancestors 'none'");
    }

    @Test
    void contentSecurityPolicy_skipsPlatformOriginsThatCannotBeUsed() {
        assertThat(securityConfiguration.contentSecurityPolicy(true, List.of("https://moodle.example.org; script-src *", "not an origin"))).doesNotContain("frame-ancestors");
    }

    @Test
    void currentContentSecurityPolicy_isBuiltOnlyWhenItsInputChanges() {
        CustomLti13Configurer configurer = mock(CustomLti13Configurer.class);
        String invalidOrigin = "https://moodle.example.org; script-src *";
        when(configurer.getPlatformOrigins()).thenReturn(new PlatformOrigins(Set.of(invalidOrigin), true));
        when(moduleFeatureService.isLtiEnabled()).thenReturn(true);
        ReflectionTestUtils.setField(securityConfiguration, "customLti13Configurer", Optional.of(configurer));
        Logger logger = (Logger) LoggerFactory.getLogger(SecurityConfiguration.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.setLevel(Level.WARN);
        logger.addAppender(appender);
        try {
            String first = securityConfiguration.currentContentSecurityPolicy();
            String second = securityConfiguration.currentContentSecurityPolicy();
            String third = securityConfiguration.currentContentSecurityPolicy();

            assertThat(second).isSameAs(first);
            assertThat(third).isSameAs(first);
            assertThat(appender.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).contains(invalidOrigin);
            });

            when(configurer.getPlatformOrigins()).thenReturn(new PlatformOrigins(Set.of("https://moodle.example.org"), true));

            assertThat(securityConfiguration.currentContentSecurityPolicy()).endsWith("frame-ancestors 'self' https://moodle.example.org");
            assertThat(appender.list).hasSize(1);
        }
        finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
    }

    @Test
    void currentContentSecurityPolicy_staysRestrictiveUntilThePlatformsWereRead() {
        CustomLti13Configurer configurer = mock(CustomLti13Configurer.class);
        when(moduleFeatureService.isLtiEnabled()).thenReturn(true);
        ReflectionTestUtils.setField(securityConfiguration, "customLti13Configurer", Optional.of(configurer));

        // a failed first read must not look like an installation without platforms
        when(configurer.getPlatformOrigins()).thenReturn(new PlatformOrigins(Set.of(), false));
        assertThat(securityConfiguration.currentContentSecurityPolicy()).endsWith("frame-ancestors 'none'");

        when(configurer.getPlatformOrigins()).thenReturn(new PlatformOrigins(Set.of(), true));
        assertThat(securityConfiguration.currentContentSecurityPolicy()).doesNotContain("frame-ancestors");

        when(configurer.getPlatformOrigins()).thenReturn(new PlatformOrigins(Set.of("https://moodle.example.org"), true));
        assertThat(securityConfiguration.currentContentSecurityPolicy()).endsWith("frame-ancestors 'self' https://moodle.example.org");
    }

    @Test
    void currentContentSecurityPolicy_followsTheStateOfTheLtiModule() {
        when(moduleFeatureService.isLtiEnabled()).thenReturn(false);
        assertThat(securityConfiguration.currentContentSecurityPolicy()).endsWith("frame-ancestors 'none'");

        when(moduleFeatureService.isLtiEnabled()).thenReturn(true);
        assertThat(securityConfiguration.currentContentSecurityPolicy()).doesNotContain("frame-ancestors");
    }

    @ParameterizedTest
    @ValueSource(strings = { "lms.example.org", "https://lms.example.org; script-src *", "'none'", "https://lms.example.org/path" })
    void contentSecurityPolicy_withInvalidOrigin_isRejected(String origin) {
        ReflectionTestUtils.setField(securityConfiguration, "frameAncestors", origin);

        assertThatThrownBy(() -> securityConfiguration.contentSecurityPolicy(true, List.of())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void testCspPolicyDirectives_scriptSrc_shouldAllowYouTubeIFrameApiOrigin() {
        // The YouTube IFrame API is loaded from https://www.youtube.com.
        // The CSP script-src directive must explicitly allow this origin so the browser
        // does not block the IFrame API script tag on lecture-unit pages.
        assertThat(SecurityConfiguration.CSP_POLICY_DIRECTIVES).contains("script-src").contains("https://www.youtube.com");
    }

    /**
     * JWTFilter converts this ceiling with {@code Math.multiplyExact(sessionCeilingInSeconds, 1000)} while rotating a
     * remember-me token. A value past the millisecond range would overflow there and throw on every renewal, so a
     * configuration mistake would surface as a request-time failure for the affected users rather than at startup.
     *
     * @param unusableLifetime a lifetime that cannot be converted to milliseconds
     */
    @ParameterizedTest
    @ValueSource(longs = { 0L, -1L, Long.MAX_VALUE, Long.MAX_VALUE / 1000 + 1 })
    void testUnusableMaxSessionLifetimeIsRejectedAtStartup(long unusableLifetime) {
        assertThatThrownBy(() -> createSecurityConfiguration(unusableLifetime)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("artemis.user-management.max-session-lifetime-in-seconds");
    }

    @ParameterizedTest
    @ValueSource(longs = { 1L, 2_592_000L, Long.MAX_VALUE / 1000 })
    void testUsableMaxSessionLifetimeIsAccepted(long usableLifetime) {
        assertThatCode(() -> createSecurityConfiguration(usableLifetime)).doesNotThrowAnyException();
    }
}
