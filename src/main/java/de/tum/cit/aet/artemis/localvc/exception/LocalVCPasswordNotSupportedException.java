package de.tum.cit.aet.artemis.localvc.exception;

/**
 * Exception thrown when a git client over HTTPS presents an account password instead of a token.
 * <p>
 * Account passwords are not accepted for Git any more. Corresponds to HTTP status code 401. {@link #CLIENT_MESSAGE} is written to the git client, so it only tells the user
 * what to do instead and never says anything about the account. It is thrown for every credential that is shaped like a password, whether or not the login exists, so that it
 * does not reveal which logins do.
 */
public class LocalVCPasswordNotSupportedException extends LocalVCAuthException {

    /** The page that explains the tokens of a repository, the replacement of the password. */
    public static final String DOCUMENTATION_URL = "https://docs.artemis.tum.de/student/tools-reference/integrated-code-lifecycle#token-recommended";

    /** What git shows to the user whose password was refused. */
    public static final String CLIENT_MESSAGE = "Passwords are not supported for Git any more. Please use a repository access token instead: "
            + "open the exercise in Artemis, click the Code button and choose Token (or use SSH). See " + DOCUMENTATION_URL;

    /**
     * @param reason why the request was refused, for the server log only. It is never sent to the git client.
     */
    public LocalVCPasswordNotSupportedException(String reason) {
        // The long text is for the user, the log needs to know what happened and why.
        super("Account passwords are not accepted for Git (" + reason + ")");
    }
}
