package de.tum.cit.aet.artemis.lti.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Holds LTI authentication response details.
 *
 * @param targetLinkUri        URI targeted in the LTI process.
 * @param ltiIdToken           LTI service provided ID token.
 * @param clientRegistrationId Client's registration ID with LTI service.
 * @param oidcSignInHandle     Set when the person has to sign in through the identity provider first: the handle under which the launch is kept until the client
 *                                 completes it after the sign-in.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record Lti13AuthenticationResponse(String targetLinkUri, String ltiIdToken, String clientRegistrationId, @Nullable String oidcSignInHandle) {
}
