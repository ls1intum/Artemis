package de.tum.cit.aet.artemis.sharing.web;

import java.io.FilterInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.ws.rs.core.UriBuilder;

import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.web.annotation.QueryMapping;
import de.tum.cit.aet.artemis.core.web.util.ResponseUtil;
import de.tum.cit.aet.artemis.programming.dto.ImportProgrammingExerciseRequestDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.sharing.config.SharingEnabled;
import de.tum.cit.aet.artemis.sharing.connector.ShoppingBasket;
import de.tum.cit.aet.artemis.sharing.dto.SharingInfoDTO;
import de.tum.cit.aet.artemis.sharing.dto.SharingSetupInfoDTO;
import de.tum.cit.aet.artemis.sharing.service.ExerciseSharingService;
import de.tum.cit.aet.artemis.sharing.service.ProgrammingExerciseImportFromSharingService;
import de.tum.cit.aet.artemis.sharing.service.SharingConnectorService;
import de.tum.cit.aet.artemis.sharing.service.SharingException;
import de.tum.cit.aet.artemis.sharing.util.SharingChecksum;

/**
 * REST controller that orchestrates importing and exporting programming exercises
 * between Artemis and the external Sharing Platform.
 *
 * <p>
 * Active only when {@link SharingEnabled} matches; otherwise the controller is not loaded.
 * </p>
 */
@FeatureUsage(UserFeature.SHARING_PLATFORM)
@RestController
@RequestMapping("api/programming/sharing/")
@Conditional(SharingEnabled.class)
@Lazy
public class ExerciseSharingResource {

    private static final Logger log = LoggerFactory.getLogger(ExerciseSharingResource.class);

    private static final Pattern DECIMAL_PORT = Pattern.compile("[0-9]+");

    private static final String ENTITY_NAME = "programmingExercise";

    /**
     * FileInputStream wrapper that deletes the underlying temporary file on close.
     * <p>
     * Used to ensure exported archives are removed after being streamed.
     * </p>
     */
    private static final class AutoDeletingFileInputStream extends FilterInputStream {

        private final Path path;

        private AutoDeletingFileInputStream(@NonNull Path path) throws IOException {
            super(Files.newInputStream(path));
            this.path = path;
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            }
            finally {
                try {
                    Files.deleteIfExists(this.path);
                }
                catch (IOException e) {
                    log.error("Could not delete temporary file {}", this.path, e);
                }
            }
        }
    }

    public static final String SHARING_EXPORT_RESOURCE_PATH = "export";

    private final ExerciseSharingService exerciseSharingService;

    private final SharingConnectorService sharingConnectorService;

    private final ProgrammingExerciseImportFromSharingService programmingExerciseImportFromSharingService;

    private final JsonMapper jsonMapper;

    public ExerciseSharingResource(ExerciseSharingService exerciseSharingService, SharingConnectorService sharingConnectorService,
            ProgrammingExerciseImportFromSharingService programmingExerciseImportFromSharingService, JsonMapper jsonMapper) {
        this.exerciseSharingService = exerciseSharingService;
        this.sharingConnectorService = sharingConnectorService;
        this.programmingExerciseImportFromSharingService = programmingExerciseImportFromSharingService;
        this.jsonMapper = jsonMapper;
    }

    /**
     * GET {@code api/programming/sharing/import/basket}
     * <p>
     * Loads a shopping basket (a set of exercises) from the Sharing Platform after validating
     * the request using a shared-secret checksum.
     * </p>
     *
     * <h3>Validation</h3>
     * The checksum is computed over {@code returnURL} and {@code apiBaseURL} with the shared API key.
     * Requests with an invalid checksum are rejected with {@code 400 Bad Request}.
     *
     * @param basketToken opaque basket identifier issued by the Sharing Platform
     * @param returnURL   URL to which the UI should return after loading the basket
     * @param apiBaseURL  base URL of the Sharing Platform API (used for follow-up calls)
     * @param checksum    HMAC-like checksum of {@code returnURL} and {@code apiBaseURL} using the shared secret
     * @return {@code 200 OK} with the {@link ShoppingBasket}; {@code 404 Not Found} if the basket
     *         does not exist; {@code 400 Bad Request} on checksum failure
     */
    @GetMapping("import/basket")
    @EnforceAtLeastStudent
    public ResponseEntity<ShoppingBasket> loadShoppingBasket(@RequestParam String basketToken, @RequestParam String returnURL, @RequestParam String apiBaseURL,
            @RequestParam String checksum) {
        if (SharingChecksum.checkChecksum(Map.of("returnURL", returnURL, "apiBaseURL", apiBaseURL), sharingConnectorService.getSharingApiKey(), checksum)
                && sharingConnectorService.matchesConfiguredApiBaseUrl(apiBaseURL)) {
            Optional<ShoppingBasket> sharingInfoDTO = exerciseSharingService.getBasketInfo(basketToken, apiBaseURL);
            return ResponseUtil.wrapOrNotFound(sharingInfoDTO);
        }
        else {
            log.warn("Validation of the sharing information failed for a shopping basket request");
            return ResponseEntity.badRequest().build();
        }
    }

    /**
     * POST {@code api/programming/sharing/setup-import}
     * <p>
     * Creates and persists a programming exercise in Artemis based on the provided
     * {@link SharingSetupInfoDTO} received from the Sharing Platform.
     * </p>
     *
     * @param sharingSetupInfo details required to import (exercise metadata, templates, etc.)
     * @return {@code 200 OK} with the created exercise; {@code 400 Bad Request} when the basket reference is
     *         missing or does not validate; {@code 500 Internal Server Error} on import failures (e.g., VCS operations, IO/URI issues)
     */
    @PostMapping("setup-import")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ProgrammingExerciseResponseDTO> setUpFromSharingImport(@RequestBody SharingSetupInfoDTO sharingSetupInfo) {
        // The whole import is driven by the basket reference; without it the service would dereference null.
        if (sharingSetupInfo.sharingInfo() == null) {
            throw new BadRequestAlertException("The sharing information is missing", ENTITY_NAME, "sharingInfoMissing");
        }
        // The sharing information has to be valid before it is used.
        if (!isSharingInfoValid(sharingSetupInfo.sharingInfo())) {
            throw new BadRequestAlertException("The sharing information is invalid", ENTITY_NAME, "sharingInfoInvalid");
        }
        try {
            return ResponseEntity.ok(programmingExerciseImportFromSharingService.importProgrammingExerciseFromSharing(sharingSetupInfo));
        }
        catch (SharingException | IOException e) {
            log.error("Error importing exercise from sharing platform", e);
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * QUERY {@code api/programming/sharing/import/basket/exercise-details}
     * <p>
     * Returns detailed information for a single exercise referenced by its position in a basket.
     * The request must be signed using the shared checksum mechanism contained in {@link SharingInfoDTO}.
     * </p>
     *
     * @param sharingInfo basket-scoped reference to an exercise; also carries a checksum for validation
     * @return {@code 200 OK} with the exercise details; {@code 400 Bad Request}
     *         on checksum failure; {@code 404 Not Found} if the exercise cannot be resolved
     */
    // TODO: we should NOT use a POST request for a GET Operation
    @QueryMapping("import/basket/exercise-details")
    @EnforceAtLeastStudent
    public ResponseEntity<ImportProgrammingExerciseRequestDTO> getExerciseDetails(@RequestBody SharingInfoDTO sharingInfo) {
        if (!isSharingInfoValid(sharingInfo)) {
            return ResponseEntity.badRequest().build();
        }
        // The details object backs the whole create form and is posted straight back to setup-import, so the response
        // deliberately uses the very same record as that request.
        ImportProgrammingExerciseRequestDTO exerciseDetails = this.exerciseSharingService.getExerciseDetailsFromBasket(sharingInfo);
        return ResponseEntity.ok().body(exerciseDetails);
    }

    /**
     * Whether the sharing information of a request is complete, signed with the shared secret, and refers to the Sharing Platform this instance is connected to.
     * The follow-up calls to the platform use the base URL of the request, so each endpoint that makes them applies this one check.
     *
     * @param sharingInfo the sharing information of the request, may be null
     * @return true if the follow-up calls may use it
     */
    private boolean isSharingInfoValid(SharingInfoDTO sharingInfo) {
        return sharingInfo != null && StringUtils.isNotBlank(sharingInfo.returnURL()) && StringUtils.isNotBlank(sharingInfo.apiBaseURL())
                && StringUtils.isNotBlank(sharingInfo.checksum()) && sharingInfo.checkChecksum(sharingConnectorService.getSharingApiKey())
                && sharingConnectorService.matchesConfiguredApiBaseUrl(sharingInfo.apiBaseURL());
    }

    /**
     * POST {@code api/programming/sharing/export}
     * <p>
     * Exports a programming exercise to the Sharing Platform and returns a one-time URL that the client
     * can follow. The method appends a {@code callBack} parameter (the UI-return URL) to the generated link.
     * </p>
     *
     * @param callBackUrl URL the Sharing Platform should redirect to after export completes, must be an absolute http(s) URL
     * @param exerciseId  Artemis exercise identifier to export
     * @return {@code 200 OK} with a JSON-quoted URL string pointing to the Sharing Platform;
     *         {@code 400 Bad Request} if the callback URL is not an absolute http(s) URL;
     *         {@code 500 Internal Server Error} if export fails
     */
    @PostMapping(SHARING_EXPORT_RESOURCE_PATH)
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<String> exportExerciseToSharing(@RequestBody String callBackUrl, @RequestParam(name = "exerciseId") Long exerciseId) {
        if (!isAbsoluteHttpUrl(callBackUrl)) {
            throw new BadRequestAlertException("The callback URL must be an absolute http(s) URL", ENTITY_NAME, "callBackUrlInvalid");
        }
        try {
            URI uriRedirect = exerciseSharingService.exportExerciseToSharing(exerciseId).toURI();
            uriRedirect = UriBuilder.fromUri(uriRedirect).queryParam("callBack", callBackUrl).build();
            // the client expects a JSON string, so serialize it properly instead of quoting it by hand
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(jsonMapper.writeValueAsString(uriRedirect.toString()));
        }
        catch (SharingException | URISyntaxException e) {
            log.error("Error exporting exercise to sharing platform", e);
            return ResponseEntity.internalServerError().body("An error occurred while exporting the exercise");
        }
    }

    /**
     * Whether the given value is an absolute URL with the scheme http or https, a host and, if given, a numeric port.
     *
     * @param url the value to check, may be null
     * @return true if it can be handed to the Sharing Platform as callback
     */
    private static boolean isAbsoluteHttpUrl(String url) {
        if (StringUtils.isBlank(url)) {
            return false;
        }
        try {
            URI uri = new URI(url);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())) && hasHostAndValidPort(uri);
        }
        catch (URISyntaxException e) {
            return false;
        }
    }

    /**
     * Whether the authority of the URI names a host and, if it has a port, the port is numeric.
     * {@link URI#getHost()} is null for names a browser accepts, such as {@code artemis_app}, so the authority is checked as well.
     *
     * @param uri the URI to check
     * @return true if the URI has a host
     */
    private static boolean hasHostAndValidPort(URI uri) {
        String authority = uri.getRawAuthority();
        if (authority == null || authority.endsWith(":")) {
            return false;
        }
        if (uri.getHost() != null) {
            return uri.getPort() <= 65535;
        }
        String hostAndPort = authority.substring(authority.lastIndexOf('@') + 1);
        int portSeparator = hostAndPort.indexOf(':');
        if (portSeparator < 0) {
            return StringUtils.isNotBlank(hostAndPort);
        }
        String port = hostAndPort.substring(portSeparator + 1);
        return portSeparator > 0 && port.length() <= 5 && DECIMAL_PORT.matcher(port).matches() && Integer.parseInt(port) <= 65535;
    }

    /**
     * GET {@code api/programming/sharing/export/{token}}
     * <p>
     * Streams the exported exercise archive (ZIP) to the Sharing Platform. Access is guarded by
     * a token and a secondary digest parameter.
     * </p>
     *
     * <h3>Security</h3>
     * Both {@code token} and {@code sec} must be valid according to
     * {@link ExerciseSharingService#validate(String, String)}. Invalid requests return {@code 401 Unauthorized}.
     *
     * <h3>Response</h3>
     * Returns an octet-stream with the ZIP content. The underlying temporary file is deleted
     * automatically once the response stream is closed.
     *
     * @param token base64-encoded export token that identifies the exported exercise
     * @param sec   digest of the shared key for request validation
     * @return {@code 200 OK} with the ZIP stream; {@code 404 Not Found} if the token is unknown;
     *         {@code 401 Unauthorized} on failed validation; {@code 500 Internal Server Error} on IO errors
     */
    @UsageInteraction(FeatureInteraction.SYSTEM)
    @GetMapping(SHARING_EXPORT_RESOURCE_PATH + "/{token}")
    // Custom Key validation is applied
    public ResponseEntity<Resource> exportExerciseToSharing(@PathVariable("token") String token, @RequestParam("sec") String sec) {
        if (!exerciseSharingService.validate(token, sec)) {
            log.warn("Security Token of an export request is not valid");
            return ResponseEntity.status(401).build();
        }
        Optional<Path> zipFilePath = exerciseSharingService.getExportedExerciseByToken(token);

        if (zipFilePath.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        try {
            InputStreamResource resource = new InputStreamResource(new AutoDeletingFileInputStream(zipFilePath.get()));
            return ResponseEntity.ok().contentLength(zipFilePath.get().toFile().length()).contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header("filename", zipFilePath.get().toString()).body(resource);
        }
        catch (IOException e) {
            log.error("Exported file not found for token {}", token, e);
            return ResponseEntity.internalServerError().build();
        }
    }
}
