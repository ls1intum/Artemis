package de.tum.cit.aet.artemis.core.service.connectors;

import java.util.Optional;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.dto.health.HealthMetricDTO;

/**
 * The names of the details that a health indicator reports under the same key, so that the health page can show them in the same place for every service.
 * <p>
 * An indicator that knows the answer puts it into its {@code Health} details with one of these keys. The health page
 * shows these details prominently and removes them from the raw property list:
 * <ul>
 * <li>{@link #PRODUCT}: the exact name of the product behind the service, for example {@code PostgreSQL} or {@code Redis}.</li>
 * <li>{@link #VERSION}: the version of that product.</li>
 * <li>{@link #URL}: where the service is reachable. The health page passes it through {@link #displayUrl(String)}, which removes credentials and parameters.</li>
 * <li>{@link #METRICS}: a {@code List<}{@link HealthMetricDTO}{@code >} with the numbers an administrator wants to see without opening the details,
 * for example the number of available build agents.</li>
 * </ul>
 * <p>
 * <b>External systems.</b> Artemis can only show the version of an external system (Athena, Pyris, Apollon, Hermes, Weaviate, ...) if that system tells it.
 * The convention is that the JSON body of the health endpoint of the external system carries a top-level {@code version} field with the version string.
 * {@link #versionFromJson(JsonMapper, String)} reads it and ignores a body that has none, so a system that does not report a version yet is still shown.
 */
public final class HealthDetails {

    public static final String PRODUCT = "product";

    public static final String VERSION = "version";

    public static final String URL = "url";

    public static final String METRICS = "metrics";

    /** The longest version string that is shown. A longer value is not a version, it is something that was put into the field by mistake. */
    private static final int MAX_VERSION_LENGTH = 64;

    /** The longest text that {@link #redactSecrets(String)} looks at, which bounds the time the backtracking patterns need. */
    private static final int MAX_REDACTED_TEXT_LENGTH = 4096;

    /** The part of an address in a text between {@code ://} and the path, if a '?', '#' or ';' is followed by an '@' in it. */
    private static final Pattern AMBIGUOUS_AUTHORITY_IN_TEXT = Pattern.compile("(?<=://)[^/\\s\"]*[?#;][^/\\s\"]*@[^/\\s\"]*");

    /** A user info with a password inside a longer text. The password may contain a '?' or '#', so this runs up to the last '@' in front of the path. */
    private static final Pattern USER_INFO_WITH_PASSWORD_IN_TEXT = Pattern.compile("(?<=://)[^/\\s@\"]*:[^/\\s\"]*@");

    /** The user info of an address inside a longer text, for example {@code https://user:secret@host/} in the message of a failed request. */
    private static final Pattern USER_INFO_IN_TEXT = Pattern.compile("(?<=://)[^/?#\\s@\"]+@");

    /**
     * A parameter whose name says that it carries a secret ({@code token}, {@code client_secret}, {@code X-Amz-Signature}, ...), as it appears in the address in an error message.
     */
    private static final Pattern SECRET_PARAMETER_IN_TEXT = Pattern.compile(
            "(?i)([?&;#,(][^=&;?#,()\\s]*(?:password|passwd|pwd|secret|token|key|auth|signature|sig|credential)[^=&;?#,()\\s]*=)(?:'[^']*'|\"[^\"]*\"|['\"][^'\"]*$|[^&;\\s]+)");

    /** The key-value form of MySQL and similar addresses, which carry their credentials as assignments in the address. */
    private static final Pattern KEY_VALUE_SECRET = Pattern.compile("(?i)(?:password|passwd|pwd|secret|token)\\s*=");

    private static final char[] AUTHORITY_TERMINATORS = { '/', '?', '#' };

    /** Where the parameters of an address start: a query ({@code ?}), a fragment ({@code #}) or the JDBC style of SQL Server ({@code ;}). */
    private static final char[] PARAMETER_SEPARATORS = { '?', ';', '#' };

    private HealthDetails() {
        // utility class
    }

    /**
     * Reads the version out of the JSON body of the health endpoint of an external system.
     *
     * @param mapper the mapper that parses the body
     * @param body   the response body, which may be {@code null}, blank or not JSON at all
     * @return the version, or empty if the body does not carry one; this never throws, because a missing version must not make a health check fail
     */
    public static Optional<String> versionFromJson(JsonMapper mapper, @Nullable String body) {
        if (body == null || body.isBlank()) {
            return Optional.empty();
        }
        try {
            ReportedVersion reported = mapper.readValue(body, ReportedVersion.class);
            if (reported == null) {
                // the body is the JSON literal null
                return Optional.empty();
            }
            return sanitizeVersion(reported.version() != null ? reported.version() : reported.versionNumber());
        }
        catch (JacksonException _) {
            // not JSON or not an object, the service is still shown without a version
            return Optional.empty();
        }
    }

    /**
     * Trims a reported version and drops it if it is empty or implausibly long.
     *
     * @param version the reported version, may be {@code null}
     * @return the version that can be shown, or empty
     */
    public static Optional<String> sanitizeVersion(@Nullable String version) {
        if (version == null) {
            return Optional.empty();
        }
        String trimmed = version.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_VERSION_LENGTH) {
            return Optional.empty();
        }
        return Optional.of(trimmed);
    }

    /**
     * The address of a service as it can be shown to an administrator. The user info ({@code user:password@}), the parameters ({@code ?token=...}, {@code ;password=...})
     * and the fragment are removed, because any of them may carry a secret. This works for a JDBC URL as well, which {@code java.net.URI} treats as opaque and
     * would therefore return unchanged. If an '@' is left after that, which means that the user info could not be told from the rest of the address, nothing is shown at all: a
     * missing address is better than a leaked password.
     *
     * @param url the configured address, may be {@code null} or blank
     * @return the address without credentials and parameters, or {@code null} if there is nothing safe to show
     */
    public static @Nullable String displayUrl(@Nullable String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String trimmed = url.trim();
        int authorityStart = trimmed.contains("//") ? trimmed.indexOf("//") + 2 : 0;
        // The authority ends at the path, the query or the fragment, so the user info is the part before the last '@' in front of that
        int authorityEnd = trimmed.length();
        for (char terminator : AUTHORITY_TERMINATORS) {
            int index = trimmed.indexOf(terminator, authorityStart);
            if (index >= 0) {
                authorityEnd = Math.min(authorityEnd, index);
            }
        }
        int userInfoEnd = trimmed.lastIndexOf('@', authorityEnd - 1);
        if (userInfoEnd >= authorityStart && trimmed.substring(authorityStart, userInfoEnd).indexOf(';') >= 0) {
            // A ';' before the '@' is either part of the password or the start of the parameters of SQL Server with a password that contains an '@'. Which one cannot be told.
            return null;
        }
        String withoutUserInfo = userInfoEnd >= authorityStart ? trimmed.substring(0, authorityStart) + trimmed.substring(userInfoEnd + 1) : trimmed;
        if (withoutUserInfo.indexOf('@') >= 0) {
            // An '@' that is left is either part of a parameter value ("?token=a@b") or the end of a user info whose password contains a '/', '?' or '#' ("user:pa?ss@host").
            // Which one cannot be told, and guessing would show a part of the password, so nothing is shown.
            return null;
        }
        int end = withoutUserInfo.length();
        for (char separator : PARAMETER_SEPARATORS) {
            int index = withoutUserInfo.indexOf(separator);
            if (index >= 0) {
                end = Math.min(end, index);
            }
        }
        String result = withoutUserInfo.substring(0, end);
        // The key-value form of MySQL, jdbc:mysql://(host=db,user=u,password=p)/x, carries its credentials in the address itself
        return result.isBlank() || KEY_VALUE_SECRET.matcher(result).find() ? null : result;
    }

    /**
     * Removes what looks like a user name and password in an address and the value of a parameter that usually holds a secret from a text. Exception messages of a failed
     * request quote the address, so they would show the secret that {@link #displayUrl(String)} keeps out of the address field.
     *
     * @param text a detail of an indicator, for example an error message; what is longer than 4096 characters is cut off
     * @return the text without such secrets
     */
    public static String redactSecrets(String text) {
        // The patterns backtrack, so the time they need grows faster than the text. An error message of a connector is short, a longer text is cut.
        if (text.length() > MAX_REDACTED_TEXT_LENGTH) {
            text = withoutUnfinishedAddress(text.substring(0, MAX_REDACTED_TEXT_LENGTH));
        }
        // A '?', '#' or ';' in front of an '@' before the path is either a password with such a character or a parameter value with an '@'. Which one cannot be told,
        // so all of it is masked, and neither order of the steps below could leave a part of the secret.
        String withoutAmbiguousAuthority = AMBIGUOUS_AUTHORITY_IN_TEXT.matcher(text).replaceAll("***");
        String withoutPasswordUserInfo = USER_INFO_WITH_PASSWORD_IN_TEXT.matcher(withoutAmbiguousAuthority).replaceAll("");
        String withoutUserInfo = USER_INFO_IN_TEXT.matcher(withoutPasswordUserInfo).replaceAll("");
        return SECRET_PARAMETER_IN_TEXT.matcher(withoutUserInfo).replaceAll("$1***");
    }

    /**
     * The cut of a long text may fall inside an address, so that its user info is no longer followed by the '@' that the patterns look for. What follows the last
     * {@code ://} is then dropped, unless it is already finished by a path or a space.
     */
    private static String withoutUnfinishedAddress(String cut) {
        int schemeEnd = cut.lastIndexOf("://");
        if (schemeEnd < 0) {
            return cut;
        }
        String rest = cut.substring(schemeEnd + 3);
        boolean finished = rest.chars().anyMatch(character -> character == '/' || Character.isWhitespace(character) || character == '"' || character == '\'');
        return finished ? cut : cut.substring(0, schemeEnd + 3) + "***";
    }

    /** The only part of a health response that is read here, every other field is ignored. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ReportedVersion(@Nullable String version, @Nullable String versionNumber) {
    }
}
