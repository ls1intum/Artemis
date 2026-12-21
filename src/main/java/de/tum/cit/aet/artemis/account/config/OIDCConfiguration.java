package de.tum.cit.aet.artemis.account.config;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import de.tum.cit.aet.artemis.account.repository.oidc.DistributedOIDCAuthorizationRequestRepository;
import de.tum.cit.aet.artemis.account.security.OIDCAuthenticationFailureHandler;
import de.tum.cit.aet.artemis.account.security.OIDCAuthenticationSuccessHandler;
import de.tum.cit.aet.artemis.account.security.OIDCRateLimitFilter;
import de.tum.cit.aet.artemis.account.security.OIDCService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;

/**
 * Describes the security configuration for OpenID Connect (OIDC) authentication.
 * Since this configuration is annotated with {@link Order} and has a higher precedence
 * than the default {@link de.tum.cit.aet.artemis.core.config.SecurityConfiguration},
 * it intercepts OIDC-specific endpoints first.
 */
@Configuration
@Lazy
@Conditional(OIDCEnabled.class)
public class OIDCConfiguration {

    private static final Logger log = LoggerFactory.getLogger(OIDCConfiguration.class);

    private static final String SCOPE_PROPERTY = "spring.security.oauth2.client.registration.oidc.scope";

    private static final List<String> DEFAULT_SCOPES = List.of("openid", "profile", "email");

    private final OIDCService oidcService;

    private final OIDCAuthenticationSuccessHandler oidcAuthenticationSuccessHandler;

    private final OIDCAuthenticationFailureHandler oidcAuthenticationFailureHandler;

    private final DistributedOIDCAuthorizationRequestRepository authorizationRequestRepository;

    private final RateLimitService rateLimitService;

    private final Environment environment;

    @Value("${spring.security.oauth2.client.registration.oidc.client-id:mock-id}")
    private String clientId;

    @Value("${spring.security.oauth2.client.registration.oidc.client-secret:mock-secret}")
    private String clientSecret;

    @Value("${spring.security.oauth2.client.provider.oidc.issuer-uri:http://mock-issuer}")
    private String issuerUri;

    @Value("${spring.security.oauth2.client.provider.oidc.authorization-uri:http://mock-auth}")
    private String authorizationUri;

    @Value("${spring.security.oauth2.client.provider.oidc.token-uri:http://mock-token}")
    private String tokenUri;

    @Value("${spring.security.oauth2.client.provider.oidc.user-info-uri:http://mock-user}")
    private String userInfoUri;

    @Value("${spring.security.oauth2.client.provider.oidc.jwk-set-uri:http://mock-jwk}")
    private String jwkSetUri;

    public OIDCConfiguration(OIDCService oidcService, OIDCAuthenticationSuccessHandler oidcAuthenticationSuccessHandler,
            OIDCAuthenticationFailureHandler oidcAuthenticationFailureHandler, DistributedOIDCAuthorizationRequestRepository authorizationRequestRepository,
            RateLimitService rateLimitService, Environment environment) {
        this.oidcService = oidcService;
        this.oidcAuthenticationSuccessHandler = oidcAuthenticationSuccessHandler;
        this.oidcAuthenticationFailureHandler = oidcAuthenticationFailureHandler;
        this.authorizationRequestRepository = authorizationRequestRepository;
        this.rateLimitService = rateLimitService;
        this.environment = environment;
    }

    /**
     * Explicitly defines the ClientRegistrationRepository bean.
     * This guarantees that Spring Security is deterministically aware of 'oidc' provider,
     *
     * @return the configured InMemoryClientRegistrationRepository containing the OIDC registration details.
     */
    @Bean
    public ClientRegistrationRepository clientRegistrationRepository() {
        List<String> configuredScopes = resolveScopes();
        log.info("OIDC login requests the scopes {}", configuredScopes);
        ClientRegistration oidcRegistration = ClientRegistration.withRegistrationId("oidc").clientId(clientId).clientSecret(clientSecret)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("{baseUrl}/login/oauth2/code/{registrationId}").scope(configuredScopes)
                .issuerUri(issuerUri).authorizationUri(authorizationUri).tokenUri(tokenUri).userInfoUri(userInfoUri).jwkSetUri(jwkSetUri)
                // The subject is in every ID token and every answer of the user info endpoint. The login claim may be missing, and Spring rejects a missing name
                // attribute with an exception that no authentication handler catches. OIDCService checks the login claim itself and rejects the login properly.
                .userNameAttributeName(IdTokenClaimNames.SUB).clientName("TUM Login").build();

        return new InMemoryClientRegistrationRepository(oidcRegistration);
    }

    /**
     * Reads the scopes to request from the identity provider.
     * <p>
     * The scopes are bound through a {@link Binder} because {@link Environment#getProperty(String, Class)} only sees a property that exists under exactly this name. It
     * silently returns nothing for a YAML list and for indexed environment variables such as {@code SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_OIDC_SCOPE_0}, which would
     * drop every configured scope, including client-specific ones like the matriculation number scope of TUM Login, and fall back to the default.
     *
     * @return the configured scopes, or openid, profile and email if none are configured
     */
    private List<String> resolveScopes() {
        List<String> scopes = Binder.get(environment).bind(SCOPE_PROPERTY, Bindable.listOf(String.class)).orElse(List.of());
        return scopes.isEmpty() ? DEFAULT_SCOPES : scopes;
    }

    /**
     * Creates a separate security filter chain dedicated to handling OAuth2/OIDC login flows.
     * This chain intercepts requests for authorization redirection and the token exchange callback.
     *
     * @param http The Spring HttpSecurity configurer.
     * @return The configured HttpSecurity filter chain.
     * @throws Exception if Spring detects an issue with the security configuration.
     */
    @Bean
    @Order(1)
    protected SecurityFilterChain oidcFilterChain(final HttpSecurity http) throws Exception {
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(clientRegistrationRepository(), "/oauth2/authorization");

        // Keep the rememberMe, redirect and code challenge parameters with the authorization request, so the node that handles the callback can read them
        resolver.setAuthorizationRequestCustomizer(builder -> {
            var attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                var req = attrs.getRequest();
                boolean rememberMe = "true".equalsIgnoreCase(req.getParameter("rememberMe"));
                String redirectTarget = req.getParameter("redirect");
                String codeChallenge = req.getParameter("code_challenge");
                if (codeChallenge == null || codeChallenge.isBlank()) {
                    codeChallenge = req.getParameter("codeChallenge");
                }
                String finalCodeChallenge = codeChallenge;
                builder.attributes(attributes -> {
                    attributes.put(OIDCConstants.OIDC_REMEMBER_ME_ATTRIBUTE, rememberMe);
                    if (redirectTarget != null && !redirectTarget.isBlank()) {
                        attributes.put(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, redirectTarget);
                    }
                    if (finalCodeChallenge != null && !finalCodeChallenge.isBlank()) {
                        attributes.put(OIDCConstants.OIDC_CODE_CHALLENGE_ATTRIBUTE, finalCodeChallenge);
                    }
                });
            }
        });

        OIDCRateLimitFilter oidcRateLimitFilter = new OIDCRateLimitFilter(rateLimitService);
        // @formatter:off
        http
            // /oauth2/authorization/tum-login - user starts the authentication
            // /login/oauth2/code/tum-login - when TUM sends the code
            .securityMatcher("/oauth2/authorization/**", "/login/oauth2/code/**")

            // No HTTP session: it is local to one node, and the callback may reach another one. The authorization request is kept in the distributed store instead.
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

            .authorizeHttpRequests(auth -> auth
                .anyRequest().authenticated()
            )
            .addFilterBefore(oidcRateLimitFilter, OAuth2AuthorizationRequestRedirectFilter.class)

            // Activate Spring Security OAuth2 Login
            .oauth2Login(oauth2 -> oauth2
                .clientRegistrationRepository(clientRegistrationRepository())
                .authorizationEndpoint(auth -> auth.authorizationRequestResolver(resolver).authorizationRequestRepository(authorizationRequestRepository))
                .userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcService))
                .successHandler(this.oidcAuthenticationSuccessHandler)
                .failureHandler(this.oidcAuthenticationFailureHandler)
            );
        // @formatter:on

        return http.build();
    }
}
