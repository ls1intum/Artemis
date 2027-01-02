package de.tum.cit.aet.artemis.account.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Duration;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.security.jwt.JWTFilter;
import de.tum.cit.aet.artemis.core.security.jwt.JwtWithSource;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.SessionFreshnessService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.VS_CODE_EXTENSION)
@RestController
@SuppressWarnings("deprecation")
@RequestMapping("api/account/")
public class TokenResource {

    private final JWTCookieService jwtCookieService;

    private final TokenProvider tokenProvider;

    private final SessionFreshnessService sessionFreshnessService;

    public TokenResource(JWTCookieService jwtCookieService, TokenProvider tokenProvider, SessionFreshnessService sessionFreshnessService) {
        this.jwtCookieService = jwtCookieService;
        this.tokenProvider = tokenProvider;
        this.sessionFreshnessService = sessionFreshnessService;
    }

    /**
     * Sends a tool token back as cookie or bearer token
     *
     * @param tool     the tool for which the token is requested
     * @param asCookie if true the token replaces the login cookie and keeps its session
     * @param request  HTTP request
     * @param response HTTP response
     * @return the ResponseEntity with status 200 (ok), 401 (unauthorized) and depending on the asCookie flag a bearer token in the body. The token is also refused if the
     *         session was established before the credentials of the account last changed. The tool token ends with the session it was created from.
     */
    @PostMapping("tool-token")
    @EnforceAtLeastStudent
    @Operation(summary = "Create a token for a tool", description = "The token is valid for at most one day and ends with the session of this request.")
    @ApiResponse(responseCode = "200", description = "The token as plain text.", content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "The tool is missing or unknown.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The request has no valid session, or the credentials of the account changed after this sign-in, so the user must sign in again.", content = @Content)
    public ResponseEntity<String> convertCookieToToolToken(@Parameter(description = "The tool that will use the token.") @RequestParam(name = "tool") ToolTokenType tool,
            @Parameter(description = "Whether the token also replaces the login cookie.") @RequestParam(name = "as-cookie", defaultValue = "false") boolean asCookie,
            HttpServletRequest request, HttpServletResponse response) {
        JwtWithSource jwtWithSource = JWTFilter.extractValidJwt(request, tokenProvider);

        if (jwtWithSource == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        sessionFreshnessService.requireCurrentSession();

        // get validity of the token
        long tokenRemainingTime = tokenProvider.getExpirationDate(jwtWithSource.jwt()).getTime() - System.currentTimeMillis();

        // 1 day validity
        long maxDuration = Duration.ofDays(1).toMillis();
        ResponseCookie responseCookie = jwtCookieService.buildToolCookie(Math.min(tokenRemainingTime, maxDuration), tool);

        if (asCookie) {
            response.addHeader(HttpHeaders.SET_COOKIE, responseCookie.toString());
        }
        return ResponseEntity.ok(responseCookie.getValue());
    }
}
