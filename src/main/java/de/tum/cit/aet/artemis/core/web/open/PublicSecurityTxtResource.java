package de.tum.cit.aet.artemis.core.web.open;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;

/**
 * REST controller for the {@code security.txt} file (<a href="https://www.rfc-editor.org/rfc/rfc9116">RFC 9116</a>), which tells security researchers where to report a
 * vulnerability of this Artemis instance.
 * <p>
 * The contact is the operator contact {@code info.contact}, so every deployment publishes its own and none without one. The file is generated per request because RFC 9116
 * requires an {@code Expires} field: a fixed date would make the file stale, so the date always lies {@link #VALIDITY} ahead of the request.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.LEGAL_PAGES)
@RestController
@RequestMapping(".well-known/") // Intentionally not prefixed with "core", the location is fixed by the RFC
public class PublicSecurityTxtResource {

    /** Recommended to be below one year by RFC 9116. */
    static final Duration VALIDITY = Duration.ofDays(180);

    private static final String PATH = "/.well-known/security.txt";

    /** Besides letters and digits, the characters of a mailbox that may stand in a mailto URI as they are. */
    private static final String MAILBOX_CHARACTERS = "-._~!$'()*+,;=:@";

    private static final Pattern TRAILING_SLASHES = Pattern.compile("/+$");

    private final String contact;

    private final String serverUrl;

    public PublicSecurityTxtResource(@Value("${info.contact:}") String contact, @Value("${server.url:}") String serverUrl) {
        this.contact = contact.trim();
        this.serverUrl = serverUrl.trim();
    }

    /**
     * GET /.well-known/security.txt : Where to report a vulnerability of this instance.
     * Not secured as researchers need to read it without an account.
     *
     * @return the ResponseEntity with status 200 (OK) and the file as plain text, or 404 (Not Found) if the operator has configured no contact
     */
    @UsageInteraction(FeatureInteraction.SYSTEM)
    @GetMapping(value = "security.txt", produces = "text/plain;charset=UTF-8")
    @ManualConfig
    public ResponseEntity<String> getSecurityTxt() {
        if (contact.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/plain;charset=UTF-8")).body(buildSecurityTxt(Instant.now()));
    }

    /**
     * Builds the file for a point in time.
     *
     * @param now the time of the request, from which the expiry is derived
     * @return the fields of the file, one per line
     */
    String buildSecurityTxt(Instant now) {
        StringBuilder file = new StringBuilder();
        file.append("Contact: ").append(contactUri()).append('\n');
        file.append("Expires: ").append(DateTimeFormatter.ISO_INSTANT.format(now.plus(VALIDITY).truncatedTo(ChronoUnit.SECONDS))).append('\n');
        file.append("Preferred-Languages: en, de\n");
        // RFC 9116 only allows a canonical location over HTTPS
        if (serverUrl.toLowerCase(Locale.ROOT).startsWith("https://")) {
            file.append("Canonical: ").append(TRAILING_SLASHES.matcher(serverUrl).replaceAll("")).append(PATH).append('\n');
        }
        return file.toString();
    }

    private String contactUri() {
        String lowerCase = contact.toLowerCase(Locale.ROOT);
        boolean hasScheme = lowerCase.startsWith("mailto:") || lowerCase.startsWith("https://") || lowerCase.startsWith("tel:");
        return hasScheme ? contact : "mailto:" + percentEncodeMailbox(contact);
    }

    /**
     * Percent-encodes the characters of an email address that would end the mailbox of a mailto URI (RFC 6068, section 2), such as {@code #} or {@code ?}.
     * Only a raw address is encoded, a contact that already is a URI is kept as the operator wrote it.
     */
    private static String percentEncodeMailbox(String address) {
        StringBuilder encoded = new StringBuilder(address.length());
        for (byte octet : address.getBytes(StandardCharsets.UTF_8)) {
            boolean ascii = octet >= 0;
            if (ascii && (Character.isLetterOrDigit(octet) || MAILBOX_CHARACTERS.indexOf(octet) >= 0)) {
                encoded.append((char) octet);
            }
            else {
                encoded.append('%').append(HexFormat.of().withUpperCase().toHexDigits(octet));
            }
        }
        return encoded.toString();
    }
}
