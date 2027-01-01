package de.tum.cit.aet.artemis.communication.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.communication.dto.LinkPreviewDTO;
import de.tum.cit.aet.artemis.communication.service.linkpreview.LinkPreviewService;
import de.tum.cit.aet.artemis.communication.service.linkpreview.LinkPreviewUrlValidator;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for Link Preview.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.LINK_PREVIEWS)
@RestController
@RequestMapping("api/communication/")
public class LinkPreviewResource {

    private static final Logger log = LoggerFactory.getLogger(LinkPreviewResource.class);

    /** The start of an address in the private 172.16.0.0/12 range. */
    private static final Pattern PRIVATE_172_RANGE = Pattern.compile("^172\\.(1[6-9]|2[0-9]|3[0-1])\\.");

    private final LinkPreviewService linkPreviewService;

    // Regular expression to match valid domain names with a TLD
    private static final Pattern VALID_DOMAIN_PATTERN = Pattern.compile("^(?!-)(?:[a-zA-Z0-9-]{1,63}+\\.)++[a-zA-Z]{2,20}+$");

    public LinkPreviewResource(LinkPreviewService linkPreviewService) {
        this.linkPreviewService = linkPreviewService;
    }

    /**
     * GET /link-preview : Fetches link preview for the given URL.
     *
     * <p>
     * This endpoint validates the input URL and returns metadata (title, description, image).
     * It ensures that only public internet URLs with a valid domain and TLD are allowed.
     * </p>
     *
     * <p>
     * <b>Validation Rules:</b>
     * </p>
     * <ul>
     * <li><b>Allowed:</b> Public internet domains with a valid TLD (e.g., example.com, news.site.org).</li>
     * <li><b>Blocked:</b></li>
     * <ul>
     * <li>All IPv4 and IPv6 addresses (e.g., 192.168.1.1, 10.0.0.1, fe80::1, ::1).</li>
     * <li>Local and private network domains (e.g., localhost, intranet.local).</li>
     * <li>Non-HTTP/HTTPS URLs (e.g., ftp://, file://, javascript:).</li>
     * <li>Invalid or malformed URLs.</li>
     * </ul>
     * </ul>
     *
     * @param url The publicly accessible URL (potentially encoded) to generate a preview for.
     * @return A {@link LinkPreviewDTO} containing metadata extracted from the URL.
     * @throws BadRequestAlertException If the URL is invalid or deemed unsafe.
     */
    @Operation(summary = "Get a preview of a web page")
    @ApiResponse(responseCode = "200", description = "The preview. It has no fields if the page lacks a title, a description, an image or a URL in its Open Graph data.")
    @ApiResponse(responseCode = "400", description = "The URL is invalid or does not point to a public web page.", content = @Content)
    @GetMapping("link-preview")
    @EnforceAtLeastStudent
    public ResponseEntity<LinkPreviewDTO> getLinkPreview(
            @Parameter(description = "URL of the page, percent-encoded once more than a query parameter needs, because the server decodes the value a second time") @RequestParam String url) {
        String decodedUrl = URLDecoder.decode(url, StandardCharsets.UTF_8);
        log.debug("REST request to get link preview for URL: {}", decodedUrl);

        if (!isValidUrl(decodedUrl)) {
            log.info("Rejected link preview request for an invalid or potentially unsafe URL");
            return ResponseEntity.badRequest().build();
        }

        var linkPreview = linkPreviewService.getLinkPreview(decodedUrl);
        if (linkPreview.url() != null && !decodedUrl.equals(linkPreview.url())) {
            // Entries cached before the service returned the requested url still carry og:url; clients match the preview against the link in the message.
            linkPreview = new LinkPreviewDTO(linkPreview.title(), linkPreview.description(), linkPreview.image(), decodedUrl);
        }

        return ResponseEntity.ok(linkPreview);
    }

    /**
     * Validates if the given URL is a public internet URL with a proper domain and TLD.
     *
     * @param url The URL string to validate.
     * @return {@code true} if the URL is valid and safe, {@code false} otherwise.
     */
    private boolean isValidUrl(String url) {
        try {
            var parsedUrl = URI.create(url).toURL();
            String protocol = parsedUrl.getProtocol();

            // Allow only HTTP and HTTPS
            if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) {
                return false;
            }

            String host = parsedUrl.getHost();

            // Reject if the host is an IP address (IPv4 or IPv6)
            if (LinkPreviewUrlValidator.isIpAddress(host)) {
                return false;
            }

            // Specifically block localhost/private IPs to prevent SSRF (Server-Side Request Forgery)
            if (isPrivateNetwork(host)) {
                return false;
            }

            // Ensure the host is a valid domain with a recognized TLD
            return VALID_DOMAIN_PATTERN.matcher(host).matches();
        }
        catch (IllegalArgumentException | MalformedURLException e) {
            return false;
        }
    }

    private boolean isPrivateNetwork(String host) {
        return host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.equals("0.0.0.0") || host.startsWith("192.168.") || host.startsWith("10.")
                || PRIVATE_172_RANGE.matcher(host).lookingAt();
    }
}
