package de.tum.cit.aet.artemis.core.web.open;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.util.Pair;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.saml2.provider.service.authentication.Saml2AssertionAuthentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.dto.OIDCCodeExchangeDTO;
import de.tum.cit.aet.artemis.account.exception.UserNotActivatedException;
import de.tum.cit.aet.artemis.account.security.SAML2Service;
import de.tum.cit.aet.artemis.account.service.ArtemisSuccessfulLoginService;
import de.tum.cit.aet.artemis.account.service.OIDCExchangeCodeService;
import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.core.dto.vm.LoginVM;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceNothing;
import de.tum.cit.aet.artemis.core.security.annotations.LimitRequestsPerMinute;
import de.tum.cit.aet.artemis.core.security.jwt.AuthenticationMethod;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.security.jwt.JWTFilter;
import de.tum.cit.aet.artemis.core.security.jwt.JwtWithSource;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HttpRequestUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller to authenticate users.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.SIGN_IN)
@RestController
@RequestMapping("api/core/public/")
public class PublicUserJwtResource {

    private static final Logger log = LoggerFactory.getLogger(PublicUserJwtResource.class);

    private final JWTCookieService jwtCookieService;

    private final TokenProvider tokenProvider;

    private final UserSessionService userSessionService;

    private final Optional<OIDCExchangeCodeService> oidcExchangeCodeService;

    private final AuthenticationManager authenticationManager;

    private final ArtemisSuccessfulLoginService artemisSuccessfulLoginService;

    private final Optional<SAML2Service> saml2Service;

    private final RateLimitService rateLimitService;

    public PublicUserJwtResource(JWTCookieService jwtCookieService, AuthenticationManager authenticationManager, ArtemisSuccessfulLoginService artemisSuccessfulLoginService,
            Optional<SAML2Service> saml2Service, Optional<OIDCExchangeCodeService> oidcExchangeCodeService, RateLimitService rateLimitService, TokenProvider tokenProvider,
            UserSessionService userSessionService) {
        this.rateLimitService = rateLimitService;
        this.jwtCookieService = jwtCookieService;
        this.oidcExchangeCodeService = oidcExchangeCodeService;
        this.authenticationManager = authenticationManager;
        this.artemisSuccessfulLoginService = artemisSuccessfulLoginService;
        this.saml2Service = saml2Service;
        this.tokenProvider = tokenProvider;
        this.userSessionService = userSessionService;
    }

    /**
     * Authenticate a User with username and password. This method is used for the login of users via the Artemis web application.
     *
     * @param loginVM     user credentials View Mode
     * @param userAgent   User Agent string from the request header, used to identify the client environment
     * @param tool        optional Tool Token Type to define the scope of the token
     * @param returnToken whether the token is also returned in the response body. Clients that cannot use the cookie, such as tools, opt in with this flag. A request with a
     *                        {@code tool} opts in as well. The web application relies on the cookie and does not send it.
     * @param request     HTTP request object, used to get the client environment information
     * @param response    HTTP response object, used to set the JWT cookie
     * @return if successful status 200 (ok), with a map holding the access_token only when the request opted in (an empty map otherwise). Every credential that the
     *         authentication manager refuses answers an empty body with status 401 (unauthorized) - the same status for all
     *         of them, so that the response does not say which check refused. A malformed request still answers 400 and an
     *         exhausted rate limit 429, both before the credentials are looked at. The rate limit also holds for one login name: once it has had
     *         {@link RateLimitType#FAILED_LOGIN} wrong passwords in a minute, further logins for it are answered with 429 until the budget refills, whatever the
     *         client address.
     */
    @PostMapping("authenticate")
    @EnforceNothing
    @LimitRequestsPerMinute(type = RateLimitType.AUTHENTICATION)
    @Operation(summary = "Sign in with a password", description = "Sets the cookie of the session.")
    @ApiResponse(responseCode = "200", description = "The user is signed in.")
    @ApiResponse(responseCode = "400", description = "The request is not valid.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The sign-in was refused.", content = @Content)
    @ApiResponse(responseCode = "429", description = "There were too many requests.", content = @Content)
    public ResponseEntity<Map<String, String>> authenticate(@Valid @RequestBody LoginVM loginVM,
            // The browser sends the header itself, and only tools without cookies ask for the token, so a client from the specification sets none of the three.
            @Parameter(hidden = true) @RequestHeader(HttpHeaders.USER_AGENT) String userAgent,
            @Parameter(hidden = true) @RequestParam(name = "tool", required = false) @Nullable ToolTokenType tool,
            @Parameter(hidden = true) @RequestParam(name = "returnToken", defaultValue = "false") boolean returnToken, HttpServletRequest request, HttpServletResponse response) {

        var username = loginVM.getUsername();
        var password = loginVM.getPassword();
        SecurityUtils.checkUsernameAndPasswordValidity(username, password);

        UsernamePasswordAuthenticationToken authenticationToken = new UsernamePasswordAuthenticationToken(username, password);
        String failedLoginKey = username.trim().toLowerCase(Locale.ROOT);
        rateLimitService.enforceBudget(failedLoginKey, RateLimitType.FAILED_LOGIN);

        boolean reservationHeld = true;
        try {
            authenticationToken.setDetails(Pair.of("userAgent", userAgent));
            Authentication authentication = authenticationManager.authenticate(authenticationToken);
            rateLimitService.refundBudget(failedLoginKey, RateLimitType.FAILED_LOGIN);
            reservationHeld = false;
            SecurityContextHolder.getContext().setAuthentication(authentication);
            boolean rememberMe = loginVM.isRememberMe() != null && loginVM.isRememberMe();

            ResponseCookie responseCookie = jwtCookieService.buildLoginCookie(rememberMe, tool);
            response.addHeader(HttpHeaders.SET_COOKIE, responseCookie.toString());
            // The resolved login rather than what was typed: an email address would not find the user again
            artemisSuccessfulLoginService.sendLoginEmail(authentication.getName(), AuthenticationMethod.PASSWORD, HttpRequestUtils.getClientEnvironment(request));

            boolean tokenInBody = returnToken || tool != null;
            return ResponseEntity.ok(tokenInBody ? Map.of("access_token", responseCookie.getValue()) : Map.of());
        }
        catch (BadCredentialsException ex) {
            // The message is logged as well: the provider raises this for more than a wrong password - a bot account is
            // refused with it too - and without the message those cases are indistinguishable in the log.
            log.warn("Wrong credentials during login for user {}: {}", loginVM.getUsername(), ex.getMessage());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        catch (UserNotActivatedException | ProviderNotFoundException | AccountStatusException ex) {
            // The other ways a login can be refused. ProviderNotFoundException is what an unknown login ends in, because the
            // provider returns null for a user it does not know, and then none produced a result. UserNotActivatedException and the account-status exceptions speak for themselves.
            //
            // Without this, all of them reached the generic exception handler and the caller got a 500. A refused login is
            // not a server fault, and answering it with a server error sends an operator looking for an outage while telling
            // the client nothing it can act on. The reason is logged; the response says no more than "unauthorized", the
            // same as for a wrong password, so it does not become an oracle for which part refused.
            log.warn("Login for user {} was refused ({}): {}", loginVM.getUsername(), ex.getClass().getSimpleName(), ex.getMessage());
            // An unknown login ends here as ProviderNotFoundException and keeps the reserved token, so that trying names is throttled like trying passwords
            if (!(ex instanceof ProviderNotFoundException)) {
                rateLimitService.refundBudget(failedLoginKey, RateLimitType.FAILED_LOGIN);
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        catch (RuntimeException ex) {
            // The login failed for a reason that is not about the credentials, so it does not count against the budget. A reservation that the successful
            // authentication gave back already is not given back a second time, which would restore a token that another request used.
            if (reservationHeld) {
                rateLimitService.refundBudget(failedLoginKey, RateLimitType.FAILED_LOGIN);
            }
            throw ex;
        }
    }

    /**
     * Authorizes a User logged in with SAML2
     *
     * @param body     the body of the request. "true" to remember the user.
     * @param response HTTP response
     * @param request  HTTP request
     * @return the ResponseEntity with status 200 (ok), 401 (unauthorized) or 403 (user not activated, or an account that the identity provider does not manage)
     */
    @PostMapping("saml2")
    @EnforceNothing
    // A JSON body would put quotes around the word, and the handler reads the body as it is.
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @Operation(summary = "Sign in after the login at the SAML2 identity provider", description = "Sets the cookie of the session. The body is the word true to remember the user.")
    @ApiResponse(responseCode = "200", description = "The user is signed in.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The body is missing, or the sign-in was refused.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The sign-in was refused.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The sign-in was refused.", content = @Content)
    public ResponseEntity<Void> authorizeSAML2(@RequestBody final String body, HttpServletResponse response, HttpServletRequest request) {
        if (saml2Service.isEmpty()) {
            throw new AccessForbiddenException("SAML2 is disabled");
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        // Spring Security's SAML2 provider hands out a Saml2AssertionAuthentication whose credentials are the accessor
        // for the validated response. Reading the attributes from there rather than from the principal is what replaces
        // the deprecated Saml2AuthenticatedPrincipal.
        if (authentication == null || !authentication.isAuthenticated() || !(authentication instanceof final Saml2AssertionAuthentication saml2Authentication)) {
            return new ResponseEntity<>(HttpStatus.UNAUTHORIZED);
        }

        log.debug("SAML2 authentication: {}", authentication);

        try {
            authentication = saml2Service.get().handleAuthentication(authentication, saml2Authentication.getCredentials(), request);
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }
        catch (UserNotActivatedException | AccessForbiddenException e) {
            // If a not activated user were not caught, a 401 would be returned. That does not match the actual reason and would trigger authentication in the client.
            // The same holds for a login name that belongs to an account that the identity provider does not manage: the client shows the message instead of a bare "Forbidden"
            return ResponseEntity.status(HttpStatus.FORBIDDEN).header("X-artemisApp-error", e.getMessage()).build();
        }

        final boolean rememberMe = Boolean.parseBoolean(body);
        ResponseCookie responseCookie = jwtCookieService.buildLoginCookie(rememberMe, null);
        response.addHeader(HttpHeaders.SET_COOKIE, responseCookie.toString());

        return ResponseEntity.ok().build();
    }

    /**
     * Exchanges a single-use OIDC code and PKCE code_verifier for a JWT authentication token.
     *
     * @param exchangeDTO Request body containing the single-use exchange code and PKCE code_verifier.
     * @return ResponseEntity with the JWT token as plain text and Cache-Control: no-store, or 404 (Not Found) if verification fails.
     */
    @PostMapping("exchange-code")
    @EnforceNothing
    @LimitRequestsPerMinute(type = RateLimitType.AUTHENTICATION)
    public ResponseEntity<String> exchangeCodeToJwtToken(@RequestBody OIDCCodeExchangeDTO exchangeDTO) {
        if (oidcExchangeCodeService.isEmpty() || exchangeDTO == null || exchangeDTO.code() == null || exchangeDTO.codeVerifier() == null) {
            return ResponseEntity.notFound().build();
        }
        String jwtToken = oidcExchangeCodeService.get().redeemCode(exchangeDTO.code(), exchangeDTO.codeVerifier());
        if (jwtToken == null || jwtToken.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").header(HttpHeaders.PRAGMA, "no-cache").body(jwtToken);
    }

    /**
     * Ends the session of the request and removes the cookie containing the jwt
     * Is public to make sure a logout can even occur when there is some issue with the authentication
     *
     * @param request  HTTP request
     * @param response HTTP response
     * @return the ResponseEntity with status 200 (OK)
     */
    @PostMapping("logout")
    @EnforceNothing
    @Operation(summary = "Sign out", description = "Ends the session of the request and removes its cookie. Does nothing else if nobody is signed in.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) throws ServletException {
        request.logout();
        JwtWithSource jwtWithSource = JWTFilter.extractValidJwt(request, tokenProvider);
        if (jwtWithSource != null) {
            String sessionId = tokenProvider.getSessionId(jwtWithSource.jwt());
            // A previous renewal of the same pre-upgrade cookie may already have started a session.
            userSessionService.endSession(sessionId != null ? sessionId : JWTFilter.digestOf(jwtWithSource.jwt()));
        }
        // Logout needs to build the same cookie (secure, httpOnly and sameSite='Lax'), or browsers will ignore the header and not unset the cookie
        ResponseCookie responseCookie = jwtCookieService.buildLogoutCookie();
        response.addHeader(HttpHeaders.SET_COOKIE, responseCookie.toString());
        return ResponseEntity.ok().build();
    }
}
