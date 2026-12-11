package de.tum.cit.aet.artemis.core.exception;

import org.springframework.security.authentication.InternalAuthenticationServiceException;

/**
 * Thrown when the person who launches has to sign in through the identity provider of the OIDC sign-in before the launch can be completed. The launch is kept under the
 * handle, which the client sends back once the person is signed in.
 */
public class LtiOidcSignInRequiredException extends InternalAuthenticationServiceException {

    private final String handle;

    /**
     * @param handle the handle under which the launch is kept until the sign-in completes it
     */
    public LtiOidcSignInRequiredException(String handle) {
        super("The launch requires a sign-in through the identity provider.");
        this.handle = handle;
    }

    public String getHandle() {
        return handle;
    }
}
