package de.tum.cit.aet.artemis.core.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.File;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.admin.domain.DataExport;
import de.tum.cit.aet.artemis.admin.domain.DataExportState;
import de.tum.cit.aet.artemis.admin.dto.DataExportDTO;
import de.tum.cit.aet.artemis.admin.dto.RequestDataExportDTO;
import de.tum.cit.aet.artemis.admin.repository.DataExportRepository;
import de.tum.cit.aet.artemis.admin.service.export.DataExportService;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for data exports.
 * It contains the REST endpoints for requesting, downloading data exports and checking if a data export can be requested or downloaded.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.PERSONAL_DATA_EXPORT)
@RestController
@RequestMapping("api/core/")
public class DataExportResource {

    private final int DAYS_BETWEEN_DATA_EXPORTS;

    private final DataExportService dataExportService;

    private final DataExportRepository dataExportRepository;

    private final UserRepository userRepository;

    public DataExportResource(@Value("${artemis.data-export.days-between-data-exports:14}") int daysBetweenDataExports, DataExportService dataExportService,
            DataExportRepository dataExportRepository, UserRepository userRepository) {
        this.DAYS_BETWEEN_DATA_EXPORTS = daysBetweenDataExports;
        this.dataExportService = dataExportService;
        this.dataExportRepository = dataExportRepository;
        this.userRepository = userRepository;
    }

    /**
     * POST /data-exports: Request a data export for the currently logged-in user.
     *
     * @return the ResponseEntity with status 200 (OK) and with body the DTO containing the id of the data export that was created, its state and when it was requested
     */
    @PostMapping("data-exports")
    @EnforceAtLeastStudent
    @Operation(summary = "Request an export of the own data", description = "The server creates the export later and tells the user by email.")
    @ApiResponse(responseCode = "200", description = "The export that was requested.")
    @ApiResponse(responseCode = "403", description = "The last request is too recent.", content = @Content)
    public ResponseEntity<RequestDataExportDTO> requestDataExport() {
        if (!canRequestDataExport()) {
            throw new AccessForbiddenException("You can only request a data export every " + DAYS_BETWEEN_DATA_EXPORTS + " days");
        }
        return ResponseEntity.ok(dataExportService.requestDataExport());
    }

    /**
     * Checks if the user can request a new data export.
     * <p>
     * This is the case if the user has not requested a data export yet or if the last data export was created more than DAYS_BETWEEN_DATA_EXPORTS days ago.
     *
     * @return true if the user can request a new data export, false otherwise
     */
    private boolean canRequestDataExport() {
        var user = userRepository.getUser();
        var dataExports = dataExportRepository.findAllDataExportsByUserIdOrderByRequestDateDesc(user.getId());
        if (dataExports.isEmpty()) {
            return true;
        }
        // because we order by request date desc, the first data export is the latest one
        var latestDataExport = dataExports.getFirst();
        var olderThanDaysBetweenDataExports = Duration.between(latestDataExport.getCreatedDate().atZone(ZoneId.systemDefault()), ZonedDateTime.now())
                .toDays() >= DAYS_BETWEEN_DATA_EXPORTS;

        return olderThanDaysBetweenDataExports || latestDataExport.getDataExportState() == DataExportState.FAILED;
    }

    /**
     * GET /data-exports/{dataExportId}: Download the data export for the given id.
     * <p>
     * We check if the user is the owner of the data export and if the data export can be downloaded.
     * If this is the case, we return a resource containing the data export zip file.
     * The file name is set to the name of the zip file.
     * The content disposition header is set to attachment so that the browser will download the file instead of displaying it.
     * The client records the download with {@link #markDataExportAsDownloaded(long)}.
     *
     * @param dataExportId the id of the data export to download
     * @param response     the response that gets the cookie with which the client notices the start of the download
     * @return the ResponseEntity with status 200 (OK) and with body the resource containing the data export zip file
     */
    @GetMapping("data-exports/{dataExportId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Resource> downloadDataExport(@PathVariable long dataExportId, HttpServletResponse response) {
        DataExport dataExport = dataExportRepository.findByIdElseThrow(dataExportId);
        currentlyLoggedInUserIsOwnerOfDataExportElseThrow(dataExport);
        dataExportService.checkDataExportCanBeDownloadedElseThrow(dataExport);
        Resource resource = dataExportService.downloadDataExport(dataExport, response);
        File finalZipFile = Path.of(dataExport.getFilePath()).toFile();
        ContentDisposition contentDisposition = ContentDisposition.builder("attachment").filename(finalZipFile.getName()).build();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(contentDisposition);
        return ResponseEntity.ok().contentLength(finalZipFile.length()).headers(headers).contentType(MediaType.APPLICATION_OCTET_STREAM).header("filename", finalZipFile.getName())
                .body(resource);
    }

    /**
     * PUT /data-exports/{dataExportId}/mark-as-downloaded: Store that the logged-in user downloaded the data export with the given id.
     *
     * @param dataExportId the id of the downloaded data export
     * @return the ResponseEntity with status 200 (OK)
     */
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @PutMapping("data-exports/{dataExportId}/mark-as-downloaded")
    @EnforceAtLeastStudent
    @Operation(summary = "Store that the user downloaded an export of the own data", description = "The client calls this when the server starts to send the file.")
    @ApiResponse(responseCode = "200", description = "The time of the download is stored.")
    @ApiResponse(responseCode = "403", description = "The export belongs to another user, or it cannot be downloaded in its current state.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The export or its file does not exist.", content = @Content)
    public ResponseEntity<Void> markDataExportAsDownloaded(@Parameter(description = "The id of the export.") @PathVariable long dataExportId) {
        DataExport dataExport = dataExportRepository.findByIdElseThrow(dataExportId);
        currentlyLoggedInUserIsOwnerOfDataExportElseThrow(dataExport);
        dataExportService.recordDownload(dataExport);
        return ResponseEntity.ok().build();
    }

    /**
     * Checks if the currently logged-in user is the owner of the given data export.
     *
     * @param dataExport the data export that needs to be checked
     * @throws AccessForbiddenException if logged-in user isn't the owner of the data export
     */
    private void currentlyLoggedInUserIsOwnerOfDataExportElseThrow(@NonNull DataExport dataExport) {
        if (!currentlyLoggedInUserIsOwnerOfDataExport(dataExport)) {
            throw new AccessForbiddenException("data export", dataExport.getId());
        }
    }

    /**
     * Checks if the currently logged-in user is owner of the given data export.
     *
     * @param dataExport the data export that needs to be checked
     * @return true if the user is the owner of the data export, false otherwise
     */
    private boolean currentlyLoggedInUserIsOwnerOfDataExport(DataExport dataExport) {
        if (dataExport.getUser() == null) {
            return false;
        }
        else {
            return dataExport.getUser().getLogin().equals(userRepository.getUser().getLogin());
        }
    }

    /**
     * GET /data-exports/can-request: Check if the logged-in user can request a data export.
     *
     * @return the ResponseEntity with status 200 (OK) and with body true if the user can request a data export, false otherwise
     */
    @GetMapping("data-exports/can-request")
    @EnforceAtLeastStudent
    @Operation(summary = "Check whether the user can request an export of the own data")
    @ApiResponse(responseCode = "200", description = "True if the user can request an export now.")
    public ResponseEntity<Boolean> canRequestExport() {
        return ResponseEntity.ok(canRequestDataExport());
    }

    /**
     * GET /data-exports/can-download: Check if the logged-in user can download any data export.
     *
     * @return the ResponseEntity with status 200 (OK) and with body the data export DTO with the id of the export that can be downloaded or a DTO with an id of null if no export
     *         can be downloaded
     */
    @GetMapping("data-exports/can-download")
    @EnforceAtLeastStudent
    @Operation(summary = "Get the export of the own data that can be downloaded")
    @ApiResponse(responseCode = "200", description = "The newest export that can be downloaded, or the newest one without its id if none can be downloaded. Without any export, all fields are absent.")
    public ResponseEntity<DataExportDTO> canDownloadAnyExport() {
        return ResponseEntity.ok(dataExportService.canDownloadAnyDataExport());
    }

    /**
     * GET /data-exports/{dataExportId}/can-download: Check if the logged-in user can download the data export with the given id.
     *
     * @param dataExportId the id of the data export that should be checked
     * @return the ResponseEntity with status 200 (OK) and with body true if the user can download the data export, false otherwise
     */
    @GetMapping("data-exports/{dataExportId}/can-download")
    @EnforceAtLeastStudent
    @Operation(summary = "Check whether a certain export of the own data can be downloaded")
    @ApiResponse(responseCode = "200", description = "True if the export can be downloaded.")
    @ApiResponse(responseCode = "403", description = "The export belongs to another user.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The export does not exist.", content = @Content)
    public ResponseEntity<Boolean> canDownloadSpecificExport(@Parameter(description = "The id of the export.") @PathVariable long dataExportId) {
        return ResponseEntity.ok(canDownloadSpecificDataExport(dataExportId));
    }

    /**
     * Checks if the data export with the given id can be downloaded.
     *
     * @param dataExportId the id of the data export to check
     * @return true if the data export can be downloaded, false otherwise
     * @throws EntityNotFoundException  if the data export or the user could not be found
     * @throws AccessForbiddenException if the user is not allowed to download the data export
     */
    private boolean canDownloadSpecificDataExport(long dataExportId) throws EntityNotFoundException, AccessForbiddenException {
        var dataExport = dataExportRepository.findByIdElseThrow(dataExportId);
        currentlyLoggedInUserIsOwnerOfDataExportElseThrow(dataExport);
        return dataExport.getDataExportState().isDownloadable();
    }

}
