package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.StrictHttpFirewall;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import com.scalar.maven.core.ScalarHtmlRenderer;
import com.scalar.maven.core.ScalarProperties;

import de.tum.cit.aet.artemis.account.security.AgentTokenFilter;
import de.tum.cit.aet.artemis.account.security.ArtemisInternalAuthenticationProvider;
import de.tum.cit.aet.artemis.account.security.passkey.ArtemisPasskeyWebAuthnConfigurer;
import de.tum.cit.aet.artemis.account.service.AgentTokenService;
import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.account.service.user.PasswordService;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.UploadedFileHeaderWriter;
import de.tum.cit.aet.artemis.core.security.filter.SpaWebFilter;
import de.tum.cit.aet.artemis.core.security.jwt.JWTConfigurer;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.ElevatedAccessService;
import de.tum.cit.aet.artemis.core.service.ModuleFeatureService;
import de.tum.cit.aet.artemis.core.service.PasskeyTokenRenewalService;
import de.tum.cit.aet.artemis.lti.config.CustomLti13Configurer;
import de.tum.cit.aet.artemis.lti.config.CustomLti13Configurer.PlatformOrigins;

/**
 * Configuration class defining authentication and authorization mechanism for all application endpoints
 * We don't make it lazy as it definitely should be instantiated at startup and this happens anyway. So, no negative effect on startup performance.
 */
@Configuration
@EnableWebSecurity
@Lazy(value = false)
@EnableMethodSecurity(securedEnabled = true)
@Profile(PROFILE_CORE)
public class SecurityConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    private final CorsFilter corsFilter;

    private final Optional<CustomLti13Configurer> customLti13Configurer;

    private final Optional<ArtemisPasskeyWebAuthnConfigurer> passkeyWebAuthnConfigurer;

    private final JWTCookieService jwtCookieService;

    /**
     * Instantiated at startup even though it is only called while a session is rotated: this class is a
     * {@code @Configuration}, so an eager consumer pulls the service in regardless of the {@code @Lazy} on the service
     * itself. Deferring it would need {@code @Lazy} on this parameter or an {@code ObjectProvider}, and
     * {@code ArchitectureTest.ensureLazyAnnotationNotUsedOnParameters} forbids the first while
     * {@code ensureObjectProviderNotUsedForCircularDependencies} discourages the second, so the one startup bean is
     * accounted for in the bean-instantiation threshold instead.
     */
    private final PasskeyTokenRenewalService passkeyTokenRenewalService;

    /**
     * The longest a "remember me" session may live, measured from the original login. Defaults to the thirty days a single
     * non-rotating token was valid for before rotation existed, so the maximum session length is unchanged.
     * <p>
     * This is the only bound on a session, deliberately. Counting extensions instead would make the maximum depend on when
     * requests happen to arrive: a rotation fires on the first request after less than half the validity remains, so a
     * continuously active session consumes its allowance in half-windows and would end sooner than one that returns just
     * before each expiry - the most active users getting the shortest sessions. Measuring from {@code issuedAt} is
     * independent of request timing, and {@code issuedAt} is as tamper-proof as any other claim in the signed token.
     * <p>
     * It also bounds the renewal lookups on its own: with a validity of {@code V} a session can rotate at most
     * {@code ceiling / (V / 2)} times, about eight over thirty days with the shipped seven-day validity.
     * <p>
     * A ceiling is also the only thing that bounds an externally managed session, because a password reset or a
     * deactivation performed in SAML or OIDC leaves no trace in the local account fields the other renewal checks
     * read.
     */
    private final long maxSessionLifetimeInSeconds;

    private final PasswordService passwordService;

    private final TokenProvider tokenProvider;

    private final ModuleFeatureService moduleFeatureService;

    /**
     * Resolved when a request arrives rather than injected: this class builds the security filter chain during startup,
     * and reaching for the service there would pull it into the startup graph for a decision no request needs yet.
     */
    private final ObjectProvider<ElevatedAccessService> elevatedAccessService;

    @Value("${springdoc.api-docs.enabled:false}")
    private boolean apiDocsEnabled;

    @Value("${scalar.enabled:false}")
    private boolean scalarEnabled;

    @Value("${artemis.user-management.passkey.token-validity-in-seconds-for-passkey:15552000}")
    private long tokenValidityInSecondsForPasskey;

    /**
     * Comma separated origins that may embed the client in a frame, for example the origin of a learning management system that launches Artemis through LTI.
     * Empty by default.
     */
    @Value("${artemis.security.frame-ancestors:}")
    private String frameAncestors = "";

    @Nullable
    private final AtomicReference<CachedContentSecurityPolicy> cachedContentSecurityPolicy = new AtomicReference<>();

    /** The inline scripts that the client build leaves in the packaged index.html, as hash sources. Empty while the client is served by its development server. */
    private final List<String> inlineScriptSources = IndexHtmlInlineScripts.hashSourcesOf(new ClassPathResource("static/index.html"));

    /** One origin of {@code artemis.security.frame-ancestors}, optionally with a leading wildcard host label and a port. */
    private static final Pattern FRAME_ANCESTOR_ORIGIN = Pattern.compile("https?://(\\*\\.)?[A-Za-z0-9.-]+(:[0-9]{1,5})?");

    /**
     * Validates the configuration of the validity duration of passkey generated jwts
     *
     * @throws IllegalStateException if the server URL configuration is invalid
     */
    @EventListener(ApplicationReadyEvent.class)
    public void validatePasskeyAllowedOriginConfiguration() {
        if (moduleFeatureService.isPasskeyEnabled()) {
            if (tokenValidityInSecondsForPasskey <= 0) {
                throw new IllegalStateException("Token validity in seconds for passkey must be greater than 0 when passkey authentication is enabled.");
            }
        }
    }

    public SecurityConfiguration(CorsFilter corsFilter, Optional<CustomLti13Configurer> customLti13Configurer, Optional<ArtemisPasskeyWebAuthnConfigurer> passkeyWebAuthnConfigurer,
            PasswordService passwordService, TokenProvider tokenProvider, JWTCookieService jwtCookieService, PasskeyTokenRenewalService passkeyTokenRenewalService,
            ModuleFeatureService moduleFeatureService, ObjectProvider<ElevatedAccessService> elevatedAccessService,
            @Value("${artemis.user-management.max-session-lifetime-in-seconds:2592000}") long maxSessionLifetimeInSeconds) {
        this.corsFilter = corsFilter;
        this.customLti13Configurer = customLti13Configurer;
        this.passkeyWebAuthnConfigurer = passkeyWebAuthnConfigurer;
        this.passwordService = passwordService;
        this.tokenProvider = tokenProvider;
        this.jwtCookieService = jwtCookieService;
        this.passkeyTokenRenewalService = passkeyTokenRenewalService;
        this.moduleFeatureService = moduleFeatureService;
        this.elevatedAccessService = elevatedAccessService;
        this.maxSessionLifetimeInSeconds = requireUsableSessionLifetime(maxSessionLifetimeInSeconds);
    }

    /**
     * Rejects a session lifetime that cannot be turned into milliseconds, at startup rather than per request.
     * <p>
     * {@link de.tum.cit.aet.artemis.core.security.jwt.JWTFilter} converts this ceiling with
     * {@code Math.multiplyExact(sessionCeilingInSeconds, 1000)} while rotating a remember-me token, so a value above
     * {@code Long.MAX_VALUE / 1000} would overflow and throw on every renewal, turning a configuration mistake into a
     * request-time failure for the users it affects. A value below one second is rejected for the opposite reason: it
     * expresses a session that is over before it begins, which is a typo rather than an intent.
     *
     * @param lifetimeInSeconds the configured lifetime
     * @return the same value, once it is known to be usable
     */
    private static long requireUsableSessionLifetime(long lifetimeInSeconds) {
        if (lifetimeInSeconds < 1 || lifetimeInSeconds > Long.MAX_VALUE / 1000) {
            throw new IllegalStateException("artemis.user-management.max-session-lifetime-in-seconds must be between 1 and " + Long.MAX_VALUE / 1000
                    + " seconds, so that it can be converted to milliseconds while a session is renewed, but it is " + lifetimeInSeconds);
        }
        return lifetimeInSeconds;
    }

    /**
     * Configures the {@link AuthenticationManager} with the one provider that checks a password: the internal provider, which authenticates only internal users stored in the
     * Artemis database. Externally managed users, whose credentials belong to an identity provider, sign in through OpenID Connect, SAML2 or a passkey, and the provider returns
     * null for their login.
     * <p>
     * This explicit configuration is required to prevent Spring Boot's auto-configuration from creating a parent AuthenticationManager that would register
     * the provider twice (as both parent and child), which could cause authentication issues.
     *
     * @param http                                  The {@link HttpSecurity} to configure.
     * @param artemisInternalAuthenticationProvider The {@link ArtemisInternalAuthenticationProvider} for internal authentication using the Artemis database.
     * @return The {@link AuthenticationManager} to use for authenticating users.
     */
    @Bean
    @Primary
    public AuthenticationManager authenticationManager(HttpSecurity http, ArtemisInternalAuthenticationProvider artemisInternalAuthenticationProvider) {
        var builder = http.getSharedObject(AuthenticationManagerBuilder.class);

        builder.authenticationProvider(artemisInternalAuthenticationProvider);

        // Explicitly set parent to null to prevent Spring Boot's auto-configured AuthenticationManager from being used as parent.
        // Without this, providers could be registered twice (in parent and child), causing duplicate authentication attempts.
        builder.parentAuthenticationManager(null);

        return builder.build();
    }

    /**
     * Returns 401 Unauthorized for unauthenticated requests.
     *
     * @return the authentication entry point
     */
    @Bean
    public AuthenticationEntryPoint authenticationEntryPoint() {
        return new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);
    }

    /**
     * Delegates access-denied failures to the HandlerExceptionResolver so that
     * {@link de.tum.cit.aet.artemis.core.exception.ExceptionTranslator} can produce ProblemDetail responses.
     *
     * @param resolver the exception resolver to delegate to
     * @return the access denied handler
     */
    @Bean
    public AccessDeniedHandler accessDeniedHandler(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        return (request, response, accessDeniedException) -> resolver.resolveException(request, response, null, accessDeniedException);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return this.passwordService.getPasswordEncoder();
    }

    /**
     * Defines the hierarchy of roles within the application's security context.
     * <p>
     * Global authorities only tell administrators and signed-in users apart. Teaching roles are not global: they belong to a course and are decided from the course roles in the
     * database, and an administrator satisfies them only through passkey-backed administrator elevation.
     * </p>
     *
     * <p>
     * Nothing else has to be wired up: Spring Security's own method-security configuration picks this bean up by
     * type and applies it to the expression handler it creates, so an application-supplied
     * {@code DefaultMethodSecurityExpressionHandler} would only take that handler's place without adding anything.
     * </p>
     *
     * @return A {@link RoleHierarchy} instance with a predefined hierarchy of roles, ready to be used by the
     *         Spring Security framework to evaluate permissions across the application.
     */
    @Bean
    public RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.fromHierarchy("""
                ROLE_SUPER_ADMIN > ROLE_ADMIN
                ROLE_ADMIN > ROLE_USER
                ROLE_USER > ROLE_ANONYMOUS
                """);
    }

    /**
     * Content Security Policy directives applied to every HTTP response.
     *
     * <p>
     * Kept as a package-private constant so that unit tests can assert the exact policy without spinning up a full Spring Boot context.
     * </p>
     *
     * <p>
     * Scripts may come from the application itself and from the YouTube IFrame API. Only the inline scripts of the packaged client are allowed by hash, and on
     * {@code /scalar} the one that starts the Scalar API reference, while it is switched on.
     * Event handler attributes are blocked. The VS Code callback page sets a separate policy with a per-response nonce.
     * There is no {@code 'unsafe-eval'} either, because the production client never calls {@code eval} or {@code new Function}; {@code 'wasm-unsafe-eval'} only
     * allows compiling WebAssembly, which the PDF viewer needs. {@code object-src 'none'} forbids plugin content, which the client does not use.
     * </p>
     *
     * <p>
     * NOTE: Additional origins required by the YouTube IFrame API (e.g. {@code s.ytimg.com}) should be verified during manual testing (Task 18) and added here if
     * the browser blocks them.
     * </p>
     */
    static final String CSP_POLICY_DIRECTIVES = "object-src 'none'; script-src 'self' 'wasm-unsafe-eval' https://www.youtube.com; worker-src 'self' blob:; base-uri 'self'";

    /**
     * Builds the Content Security Policy of the application: {@link #CSP_POLICY_DIRECTIVES} with the hashes of the inline scripts of the client, and the framing restriction.
     * <p>
     * The LTI module lets learning management systems embed the client, so the {@code X-Frame-Options} header is dropped by the LTI configuration when that module is enabled.
     * The origins of the configured LTI platforms may embed the client, and together with the origins of {@code artemis.security.frame-ancestors} they form the
     * {@code frame-ancestors} directive. When the LTI module is enabled and there are no such origins, no {@code frame-ancestors} directive is added. Without the LTI module,
     * the client may not be embedded at all.
     *
     * @param ltiEnabled         whether the LTI module is enabled and its platforms are known. While they are not known yet, because the first read failed, the client may not
     *                               be embedded, as without the module.
     * @param ltiPlatformOrigins the origins of the configured LTI platforms, which are skipped if they are not of the form {@code scheme://host[:port]}
     * @return the policy directives
     * @throws IllegalStateException if a configured origin is not of the form {@code scheme://host[:port]}
     */
    String contentSecurityPolicy(boolean ltiEnabled, Collection<String> ltiPlatformOrigins) {
        Set<String> origins = new LinkedHashSet<>();
        for (String platformOrigin : ltiPlatformOrigins) {
            if (FRAME_ANCESTOR_ORIGIN.matcher(platformOrigin).matches()) {
                origins.add(platformOrigin);
            }
            else {
                log.warn("The origin {} of an LTI platform cannot be used as a frame ancestor and is skipped", platformOrigin);
            }
        }
        origins.addAll(configuredFrameAncestors());
        String directives = allowScripts(CSP_POLICY_DIRECTIVES, inlineScriptSources);
        if (!origins.isEmpty()) {
            return directives + "; frame-ancestors 'self' " + String.join(" ", origins);
        }
        return ltiEnabled ? directives : directives + "; frame-ancestors 'none'";
    }

    /**
     * Adds hash sources of inline scripts to the {@code script-src} directive.
     */
    private static String allowScripts(String policy, List<String> scriptSources) {
        return scriptSources.isEmpty() ? policy : policy.replace("script-src 'self'", "script-src 'self' " + String.join(" ", scriptSources));
    }

    /**
     * Lets the page of the Scalar API reference run the inline script that starts it, by adding the hash of that script to the policy of {@code /scalar}. Every other path
     * keeps the policy of the application.
     * <p>
     * Scalar renders the script from the {@code scalar.*} settings, so the hash is computed from the same rendering and follows a new setting or version. The script is the
     * same for every request because {@code scalar.url} is set in {@code application.yml}: springdoc inserts the address of the request only for Scalar's default address.
     *
     * @param scalarProperties the settings the page is rendered from
     * @return the writer that replaces the policy of the page
     * @throws IOException if the page of the library cannot be read
     */
    private HeaderWriter scalarPagePolicyWriter(ScalarProperties scalarProperties) throws IOException {
        List<String> scriptSources = IndexHtmlInlineScripts.hashSourcesOf(ScalarHtmlRenderer.render(scalarProperties));
        return new DelegatingRequestMatcherHeaderWriter(PathPatternRequestMatcher.withDefaults().matcher("/scalar"),
                (_, response) -> response.setHeader("Content-Security-Policy", allowScripts(currentContentSecurityPolicy(), scriptSources)));
    }

    /**
     * Writes the Content Security Policy of the response. The LTI platforms that may embed the client can change while the server is running, so the policy follows the
     * origins that the LTI configuration caches for a short time. The policy is built again only when those origins or the LTI module state change, so that a response
     * neither queries the database nor builds a string, and an origin that cannot be used is reported once per change instead of once per response.
     * The OIDC callback runs in a separate filter chain. In this chain only the subsequent writers for uploaded files and for the page of
     * the Scalar API reference may override the policy.
     */
    void writeContentSecurityPolicy(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Content-Security-Policy", currentContentSecurityPolicy());
    }

    /**
     * The Content Security Policy for the current LTI state, built again only when its input changed.
     *
     * @return the policy directives
     */
    String currentContentSecurityPolicy() {
        PlatformOrigins platforms = customLti13Configurer.map(CustomLti13Configurer::getPlatformOrigins).orElse(PlatformOrigins.NONE);
        Set<String> platformOrigins = platforms.origins();
        // While no read of the platforms has succeeded, no origin can be told apart from "no platform is configured", so the client may not be embedded until the read succeeds
        boolean ltiEnabled = moduleFeatureService.isLtiEnabled() && platforms.read();
        CachedContentSecurityPolicy cached = cachedContentSecurityPolicy.get();
        if (cached != null && cached.ltiEnabled() == ltiEnabled && cached.platformOrigins().equals(platformOrigins)) {
            return cached.policy();
        }
        String policy = contentSecurityPolicy(ltiEnabled, platformOrigins);
        cachedContentSecurityPolicy.set(new CachedContentSecurityPolicy(ltiEnabled, platformOrigins, policy));
        return policy;
    }

    /** The policy that was built for the given input, where {@code ltiEnabled} means that the LTI module is enabled and its platforms are known. */
    private record CachedContentSecurityPolicy(boolean ltiEnabled, Set<String> platformOrigins, String policy) {
    }

    /**
     * Sends {@code X-Frame-Options: DENY} unless origins may embed the client, which the {@code frame-ancestors} directive then states instead.
     */
    private void configureFrameOptions(HeadersConfigurer<HttpSecurity>.FrameOptionsConfig frame) {
        if (configuredFrameAncestors().isEmpty()) {
            frame.deny();
        }
        else {
            frame.disable();
        }
    }

    private List<String> configuredFrameAncestors() {
        List<String> origins = Arrays.stream(frameAncestors.split(",")).map(String::trim).filter(origin -> !origin.isEmpty()).toList();
        for (String origin : origins) {
            if (!FRAME_ANCESTOR_ORIGIN.matcher(origin).matches()) {
                throw new IllegalStateException("artemis.security.frame-ancestors contains an invalid origin: " + origin);
            }
        }
        return origins;
    }

    /**
     * Configures the {@link SecurityFilterChain} for the application, specifying security settings for HTTP requests.
     * <p>
     * This method uses a fluent API to configure {@link HttpSecurity} by:
     * <ul>
     * <li>Disabling CSRF protection, as it might be handled client-side or deemed unnecessary for stateless APIs.</li>
     * <li>Setting up CORS filtering.</li>
     * <li>Customizing exception handling for authentication and access denial.</li>
     * <li>Defining content security policy, frame options, and other security headers.</li>
     * <li>Configuring session management to be stateless, suitable for RESTful and SPA-oriented architectures.</li>
     * <li>Specifying access rules for various endpoints, allowing fine-grained control over access based on roles.</li>
     * <li>Adding custom security configurations, such as LTI support if enabled.</li>
     * </ul>
     * </p>
     *
     * @param http                   The {@link HttpSecurity} object to configure security settings for HTTP requests.
     * @param entryPoint             The {@link AuthenticationEntryPoint} to handle unauthenticated requests.
     * @param deniedHandler          The {@link AccessDeniedHandler} to handle access denied responses.
     * @param agentTokenService      Resolved when a request arrives for the same reason as the elevated access service: the service exists only
     *                                   when {@code artemis.agent-access.enabled} is true, and no request without an agent token needs it.
     *                                   A parameter of this method rather than of the constructor keeps the constructor within the dependency limit.
     * @param scalarProperties       The settings of the Scalar API reference, which exist only when {@code scalar.enabled} is true.
     * @param monitoringAccessPolicy Decides which peer addresses may read {@code /management/prometheus}, from addresses and CIDR blocks.
     * @param userSessionService     Tells whether the session of a token is still active. A parameter for the same reason as {@code agentTokenService}.
     * @return The configured {@link SecurityFilterChain}.
     * @throws Exception If an error occurs during the configuration process.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationEntryPoint entryPoint, AccessDeniedHandler deniedHandler,
            ObjectProvider<AgentTokenService> agentTokenService, Optional<ScalarProperties> scalarProperties, MonitoringAccessPolicy monitoringAccessPolicy,
            UserSessionService userSessionService) throws Exception {
        // @formatter:off
        http
            // Disables Spring Security's CSRF token protection. Note what does and does not make that safe here:
            // Artemis authenticates the client with a JWT in an httpOnly cookie (see JWTCookieService), not with a
            // bearer header, so it is NOT a stateless API that has nothing to forge against. What actually protects it
            // is the cookie's SameSite=Lax attribute.
            //
            // That defence has two preconditions, and they are the things to check before trusting this line:
            //
            //  1. Every state-changing endpoint uses an unsafe method. Lax withholds the cookie on cross-site POST,
            //     PUT and DELETE, and on cross-site subresource GETs — but it SENDS it on a top-level GET navigation,
            //     which an attacker can cause with nothing more than a link. A state-changing GET is therefore
            //     forgeable, and adding one silently removes this protection for that endpoint. The three that used
            //     to break this rule — `pullChanges` in TestRepositoryResource, AuxiliaryRepositoryResource and
            //     RepositoryProgrammingExerciseParticipationResource, all reaching RepositoryService.pullChanges —
            //     are POST as of #13824. A GET that writes anything is a bug in this design, not a style preference.
            //  2. Every same-SITE origin is trusted. SameSite is evaluated per site — registrable domain plus scheme —
            //     and not per origin, so a page on any other origin of the same site can send this cookie: a sibling
            //     subdomain of the deployment, or anything else served under it. So the requirement is not merely that
            //     Artemis serves nothing attacker-controlled as HTML (its file endpoints are same-origin, which is why
            //     that part matters); it is that no host sharing the site does either.
            //
            // Consequence: relaxing the attribute to SameSite=None removes the only CSRF defence this application has.
            // Do not change it without adding token-based protection here first.
            .csrf(CsrfConfigurer::disable) // NOSONAR - reviewed (Sonar S4502), the comment above explains why SameSite=Lax is the CSRF defence // codeql[java/spring-disabled-csrf-protection]
            // Adds a CORS (Cross-Origin Resource Sharing) filter before the username/password authentication to handle cross-origin requests.
            .addFilterBefore(corsFilter, UsernamePasswordAuthenticationFilter.class)
            // Authenticates agent tokens (bearer tokens starting with art_pat_) on /api/ requests. Inert unless agent access is enabled.
            .addFilterBefore(new AgentTokenFilter(agentTokenService), UsernamePasswordAuthenticationFilter.class)
            // Configures exception handling with a custom entry point and access denied handler for authentication issues.
            .exceptionHandling(handler -> handler.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
            // Adds a custom filter for Single Page Applications (SPA), i.e. the client, after the basic authentication filter.
            .addFilterAfter(new SpaWebFilter(), BasicAuthenticationFilter.class)
            // Configures security headers.
            .headers(headers -> headers
                // Sets the Content Security Policy (CSP) directives and the framing restriction.
                .addHeaderWriter(this::writeContentSecurityPolicy)
                // Prevents the website from being framed. The LTI configuration below removes this header again, as learning management systems embed the client.
                .frameOptions(this::configureFrameOptions)
                // Sets Referrer Policy to limit the amount of referrer information sent with requests.
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                // Disables HTTP Strict Transport Security as it is managed at the reverse proxy level (typically nginx).
                .httpStrictTransportSecurity((HeadersConfigurer.HstsConfig::disable))
                // Defines Permissions Policy to restrict what features the browser is allowed to use.
                .permissionsPolicyHeader(permissions -> permissions.policy("camera=(), fullscreen=(*), geolocation=(), gyroscope=(), magnetometer=(), microphone=(), midi=(), payment=(), sync-xhr=()"))
                // Replaces the policy above for uploaded files, which must never run scripts in the Artemis origin. Added last so it overrides the policy above.
                .addHeaderWriter(new UploadedFileHeaderWriter()))
            // Configures sessions to be stateless; appropriate for REST APIs where no session is required.
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Configures authorization for various URL patterns. The patterns are considered in order.
            .authorizeHttpRequests(requests -> {
                requests
                    // NOTE: Always have a look at {@link de.tum.cit.aet.artemis.core.security.filter.SpaWebFilter} to see which URLs are forwarded to the SPA
                    // Client related URLs and publicly accessible information (allowed for everyone).
                    .requestMatchers("/", "/index.html", "/public/**").permitAll()
                    .requestMatchers("/*.js", "/*.css", "/*.map", "/*.json").permitAll()
                    .requestMatchers("/manifest.webapp", "/robots.txt").permitAll()
                    .requestMatchers("/content/**", "/i18n/*.json", "/logo/*", "/assets/katex/**", "/vs/**").permitAll()
                    // Information and health endpoints do not need authentication. `info` is fetched by the client before
                    // login (profile info, feature flags, version), and the health group is used by probes and the client
                    // status page. These must stay ahead of the `/management/**` admin rule below so they keep matching first.
                    .requestMatchers("/management/info", "/management/health", "/management/health/readiness", "/management/health/liveness").permitAll()
                    // Admin area requires specific authority. Both the canonical `/api/admin/**` prefix and the per-module
                    // `/api/*/admin/**` shape are listed: a single `*` matches exactly one path segment, so `/api/*/admin/**`
                    // alone does not cover `/api/admin/**` (used by the admin module's own controllers).
                    .requestMatchers("/api/admin/**", "/api/*/admin/**").hasAuthority(Role.ADMIN.getAuthority())
                    // Publicly accessible API endpoints (allowed for everyone, potentially with secret authentication).
                    .requestMatchers("/api/*/public/**").permitAll()
                    .requestMatchers("/api/*/internal/**").permitAll()
                    // Websocket and other specific endpoints allowed without authentication.
                    .requestMatchers("/websocket/**").permitAll()
                    .requestMatchers("/.well-known/jwks.json").permitAll()
                    .requestMatchers("/.well-known/assetlinks.json").permitAll()
                    .requestMatchers("/.well-known/apple-app-site-association").permitAll()
                    .requestMatchers("/.well-known/security.txt").permitAll()
                    // Prometheus endpoint protected by IP address. spring.prometheus.monitoringIp holds addresses and CIDR blocks.
                    .requestMatchers("/management/prometheus/**").access((_, context) -> new AuthorizationDecision(monitoringAccessPolicy.isAllowed(context.getRequest().getRemoteAddr())))
                    // The remaining /management/** paths are administrative. The public exceptions (info, health) and
                    // the IP-gated prometheus rule are matched earlier, so this rule covers the rest. Actuator
                    // endpoints are not served by an annotated handler, so this is the only place that can ask for
                    // administrator elevation on their behalf. It asks the same service every other administrator
                    // decision asks, which weighs the persisted account as well as the session: a demotion
                    // does not end a session, and a token from before sessions were stored cannot be ended, so such an
                    // account has to be rejected here rather than trusted until the token expires.
                    .requestMatchers("/management/**").access((authentication, _) ->
                        new AuthorizationDecision(elevatedAccessService.getObject().isAdminElevationActive(authentication.get())))
                    .requestMatchers("/api/calendar/courses/*/calendar-events-ics").permitAll()
                    // `/git/**` endpoints (JGit servlet + LocalVC filters) are only registered under the `localvc` profile
                    // LocalVCFetchFilter/LocalVCPushFilter handle auth
                    .requestMatchers("/git/**").permitAll();

                // The specification and the Scalar API reference are public only where they are switched on (`springdoc.api-docs.enabled`, `scalar.enabled`). The dev profile
                // switches both on, and the build-time specification generation switches on the specification. Elsewhere both stay off, and the requests then need an authenticated user like any other path.
                if (apiDocsEnabled) {
                    requests.requestMatchers("/api-docs", "/api-docs.yaml", "/api-docs/agent").permitAll();
                }
                if (scalarEnabled) {
                    requests.requestMatchers("/scalar", "/scalar/**").permitAll();
                }

                if (moduleFeatureService.isPasskeyEnabled()) {
                    log.info("Passkey authentication is enabled; permitting /login/webauthn endpoint for all users.");
                    requests.requestMatchers("/login/webauthn").permitAll();
                }

                // only enable sharing endpoints if the sharing module feature is enabled
                if (moduleFeatureService.isSharingEnabled()) {
                    log.info("Sharing module feature is enabled; enabling sharing endpoints (permitAll with security token).");
                    requests
                        // sharing export (to sharing platform) is protected by explicit security tokens, thus we can permitAll here
                        .requestMatchers("/api/programming/sharing/export/**").permitAll()
                        // sharing is protected by explicit security tokens, (or are non-critical) thus we can permitAll here
                        .requestMatchers("/api/core/sharing/**").permitAll();
                }

                // All other requests must be authenticated. Additional authorization happens on the endpoints themselves.
                requests.requestMatchers("/**").authenticated();
            });
        // @formatter:on

        if (scalarEnabled) {
            HeaderWriter scalarPagePolicyWriter = scalarPagePolicyWriter(scalarProperties.orElseThrow());
            http.headers(headers -> headers.addHeaderWriter(scalarPagePolicyWriter));
        }

        // Called directly rather than through http.with(...), which would configure it a second time while building the chain, so that every request passed the JWTFilter twice.
        securityConfigurerAdapter(userSessionService).configure(http);

        // Configure WebAuthn passkey if enabled
        if (moduleFeatureService.isPasskeyEnabled()) {
            log.info("Passkey authentication is enabled; configuring WebAuthn support.");
            passkeyWebAuthnConfigurer.orElseThrow(() -> new IllegalStateException("Passkey enabled but SecurityConfigurer could not be injected")).configure(http);
        }

        // Conditionally adds configuration for LTI if it is enabled.
        if (moduleFeatureService.isLtiEnabled()) {
            // Activates the LTI endpoints and filters.
            log.info("LTI module feature is enabled; enabling LTI endpoints and security configuration.");
            http.with(customLti13Configurer.orElseThrow(), configurer -> configurer.configure(http));
        }

        // Builds and returns the SecurityFilterChain.
        return http.build();
    }

    /**
     * Creates and returns a JWTConfigurer instance. This configurer is responsible for integrating JWT-based authentication
     * into the Spring Security filter chain. It configures how the security framework handles JWTs for authorizing requests.
     *
     * @param userSessionService tells whether the session of a token is still active
     * @return JWTConfigurer configured with a token provider that generates and validates JWT tokens.
     */
    private JWTConfigurer securityConfigurerAdapter(UserSessionService userSessionService) {
        return new JWTConfigurer(tokenProvider, jwtCookieService, tokenValidityInSecondsForPasskey, passkeyTokenRenewalService, userSessionService, maxSessionLifetimeInSeconds);
    }

    /**
     * Lets requests with the HTTP method {@code QUERY} pass, which the firewall of Spring Security rejects by default. All other checks keep their defaults.
     *
     * @return the firewall for all requests
     */
    @Bean
    public HttpFirewall httpFirewall() {
        StrictHttpFirewall firewall = new StrictHttpFirewall();
        firewall.setAllowedHttpMethods(
                Stream.of(HttpMethod.GET, HttpMethod.QUERY, HttpMethod.HEAD, HttpMethod.OPTIONS, HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)
                        .map(HttpMethod::name).toList());
        return firewall;
    }
}
