package de.tum.cit.aet.artemis.account.security.passkey;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.registration.WebAuthnRegistrationFilter;

import com.webauthn4j.util.exception.WebAuthnException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.service.SessionFreshnessService;
import de.tum.cit.aet.artemis.notification.domain.GlobalNotificationType;
import de.tum.cit.aet.artemis.notification.dto.MailRecipientDTO;
import de.tum.cit.aet.artemis.notification.service.GlobalNotificationSettingService;
import de.tum.cit.aet.artemis.notification.service.notifications.MailSendingService;

/**
 * Custom WebAuthn registration filter for Artemis that extends Spring Security's {@link WebAuthnRegistrationFilter}.
 * This filter sends email notifications to users when they successfully register a new passkey.
 */
public class ArtemisWebAuthnRegistrationFilter extends WebAuthnRegistrationFilter {

    private static final Logger log = LoggerFactory.getLogger(ArtemisWebAuthnRegistrationFilter.class);

    /** The error key of a registration that the verification rejected; the client reports it like any other failed registration. */
    static final String REGISTRATION_REJECTED_ERROR_KEY = "passkeyRegistrationRejected";

    static final String DEFAULT_REGISTER_CREDENTIAL_URL = "/webauthn/register";

    private final PathPatternRequestMatcher registerCredentialMatcher = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, DEFAULT_REGISTER_CREDENTIAL_URL);

    private final MailSendingService mailSendingService;

    private final UserRepository userRepository;

    private final GlobalNotificationSettingService globalNotificationSettingService;

    private final SessionFreshnessService sessionFreshnessService;

    public ArtemisWebAuthnRegistrationFilter(@NonNull UserCredentialRepository userCredentials, @NonNull WebAuthnRelyingPartyOperations rpOptions,
            MailSendingService mailSendingService, UserRepository userRepository, GlobalNotificationSettingService globalNotificationSettingService,
            SessionFreshnessService sessionFreshnessService) {
        super(userCredentials, rpOptions);
        this.mailSendingService = mailSendingService;
        this.userRepository = userRepository;
        this.globalNotificationSettingService = globalNotificationSettingService;
        this.sessionFreshnessService = sessionFreshnessService;
    }

    /**
     * Processes HTTP requests that pass through this filter.
     * Extends the parent implementation to send notification emails when a passkey is registered successfully, and to refuse a
     * registration from a session that was established before the account's credentials last changed: a passkey is a permanent
     * credential, so a session that survived a password reset must not be able to add one.
     * <p>
     * A registration that the verification rejects is answered with 400 instead of an error of the server. This happens for example when the
     * same user starts a second registration, in another tab or on another device, before the first one is finished: the server keeps one
     * challenge per user, so the first registration no longer matches it.
     *
     * @param request     The HTTP servlet request
     * @param response    The HTTP servlet response
     * @param filterChain The filter chain for invoking the next filter
     * @throws ServletException If a servlet exception occurs
     * @throws IOException      If an I/O error occurs
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        if (!isWebAuthnRegistrationRequest(request)) {
            super.doFilterInternal(request, response, filterChain);
            return;
        }
        if (!sessionFreshnessService.isCurrentSession(SecurityContextHolder.getContext().getAuthentication())) {
            SessionOutdatedResponse.write(response);
            return;
        }
        try {
            super.doFilterInternal(request, response, filterChain);
        }
        catch (WebAuthnException e) {
            log.warn("Rejected a passkey registration: {}", e.getMessage());
            writeRegistrationRejected(response);
            return;
        }

        if (response.getStatus() == HttpStatus.OK.value()) {
            User recipient = userRepository.getUser();

            if (globalNotificationSettingService.isNotificationEnabled(recipient, GlobalNotificationType.NEW_PASSKEY_ADDED)) {
                mailSendingService.buildAndSendAsync(MailRecipientDTO.from(recipient), "email.notification.newPasskey.title", "mail/notification/newPasskeyEmail", new HashMap<>());
            }
        }
    }

    private static void writeRegistrationRejected(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"status\":400,\"errorKey\":\"" + REGISTRATION_REJECTED_ERROR_KEY + "\",\"message\":\"error." + REGISTRATION_REJECTED_ERROR_KEY + "\"}");
    }

    /**
     * Determines if the current request is a WebAuthn registration request as defined by {@link WebAuthnRegistrationFilter}.
     * A request is considered a WebAuthn registration request if it is a POST request
     * to a URI ending with "webauthn/register".
     *
     * @param request The HTTP servlet request to check
     * @return true if the request is a WebAuthn registration request, false otherwise
     */
    private boolean isWebAuthnRegistrationRequest(HttpServletRequest request) {
        return registerCredentialMatcher.matches(request) && request.getMethod().equals(HttpMethod.POST.name());
    }
}
