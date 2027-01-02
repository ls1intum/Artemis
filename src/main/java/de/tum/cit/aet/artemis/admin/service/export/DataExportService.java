package de.tum.cit.aet.artemis.admin.service.export;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.admin.domain.DataExport;
import de.tum.cit.aet.artemis.admin.domain.DataExportState;
import de.tum.cit.aet.artemis.admin.dto.DataExportDTO;
import de.tum.cit.aet.artemis.admin.dto.RequestDataExportDTO;
import de.tum.cit.aet.artemis.admin.repository.DataExportRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.service.FileService;

/**
 * Service Implementation for managing the data export in accordance with Art. 15 GDPR.
 * This service is responsible for downloading, deleting data exports and checking if a data export can be requested.
 * For creating data exports, see {@link DataExportCreationService}.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class DataExportService {

    private final int DAYS_BETWEEN_DATA_EXPORTS;

    private final UserRepository userRepository;

    private final DataExportRepository dataExportRepository;

    private final FileService fileService;

    private final JWTCookieService jwtCookieService;

    private static final Logger log = LoggerFactory.getLogger(DataExportService.class);

    public DataExportService(@Value("${artemis.data-export.days-between-data-exports:14}") int daysBetweenDataExports, UserRepository userRepository,
            DataExportRepository dataExportRepository, FileService fileService, JWTCookieService jwtCookieService) {
        this.DAYS_BETWEEN_DATA_EXPORTS = daysBetweenDataExports;
        this.userRepository = userRepository;
        this.dataExportRepository = dataExportRepository;
        this.fileService = fileService;
        this.jwtCookieService = jwtCookieService;
    }

    /**
     * Requests a data export for the given user.
     * This will create a new DataExport object in the database and start the creation of the data export.
     *
     * @return the created DataExport object
     */
    public RequestDataExportDTO requestDataExport() {
        DataExport dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.REQUESTED);
        User user = userRepository.getUser();
        dataExport.setUser(user);
        dataExport = dataExportRepository.save(dataExport);
        return new RequestDataExportDTO(dataExport.getId(), dataExport.getDataExportState(), dataExport.getCreatedDate().atZone(ZoneId.systemDefault()));
    }

    /**
     * Request a data export for another user (not yourself) as admin.
     *
     * @param login the login of the user to create the data export for, not the login of the requesting admin user
     * @return a RequestDataExportDTO containing the id of the data export and the state of the data export
     */
    public RequestDataExportDTO requestDataExportForUserAsAdmin(String login) {
        DataExport dataExport = new DataExport();
        dataExport.setDataExportState(DataExportState.REQUESTED);
        User user = userRepository.getUserByLoginElseThrow(login);
        dataExport.setUser(user);
        dataExport = dataExportRepository.save(dataExport);
        return new RequestDataExportDTO(dataExport.getId(), dataExport.getDataExportState(), dataExport.getCreatedDate().atZone(ZoneId.systemDefault()));
    }

    /**
     * Opens the file of the data export for the download. {@link #recordDownload} stores that the user downloaded it.
     *
     * @param dataExport the data export to download
     * @param response   the response that gets the cookie with which the client notices the start of the download
     * @return the resource that streams the data export file
     * @throws EntityNotFoundException      if the file of the data export does not exist on this instance, either because it is gone or because it was written to
     *                                          a folder that the instances do not share
     * @throws InternalServerErrorException if the file exists but could not be opened
     */
    public Resource downloadDataExport(DataExport dataExport, HttpServletResponse response) {
        var filePath = checkFileIsReadableElseThrow(dataExport);
        try {
            var file = new InputStreamResource(Files.newInputStream(filePath));
            addDownloadStartedCookie(dataExport, response);
            return file;
        }
        catch (IOException e) {
            log.error("Could not open data export file", e);
            throw new InternalServerErrorException("Could not find data export file");
        }
    }

    /**
     * Tells the client that the server sends the file. The browser handles the download itself, so the client cannot see the response otherwise, and the request for the file must
     * not write into the database. The client calls the endpoint that uses {@link #recordDownload} after it finds the cookie.
     */
    private void addDownloadStartedCookie(DataExport dataExport, HttpServletResponse response) {
        String name = "data-export-" + dataExport.getId() + "-download-started";
        var cookie = ResponseCookie.from(name, "true").httpOnly(false) // NOSONAR java:S3330 - reviewed, the client reads this cookie and it contains nothing secret
                .sameSite("Strict").secure(jwtCookieService.isSecureCookie()).path("/").maxAge(Duration.ofMinutes(1)).build();
        // not through the headers of the ResponseEntity, because these replace a renewed login cookie
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /**
     * Stores the download date and that the data export has been downloaded, unless its file cannot be read on this instance.
     *
     * @param dataExport the data export that the user downloads
     * @throws AccessForbiddenException if the data export is not in a downloadable state
     * @throws EntityNotFoundException  if the file of the data export does not exist on this instance
     */
    public void recordDownload(DataExport dataExport) {
        checkDataExportCanBeDownloadedElseThrow(dataExport);
        checkFileIsReadableElseThrow(dataExport);
        dataExport.setDownloadDate(ZonedDateTime.now());
        dataExport.setDataExportState(DataExportState.DOWNLOADED);
        dataExportRepository.save(dataExport);
    }

    private static Path checkFileIsReadableElseThrow(DataExport dataExport) {
        var filePath = Path.of(dataExport.getFilePath());
        if (!Files.isReadable(filePath)) {
            log.warn("The file of data export {} cannot be read on this instance: {}. If the instances do not share artemis.data-export-path, it is on another one.",
                    dataExport.getId(), filePath);
            throw new EntityNotFoundException("Data export file", dataExport.getId());
        }
        return filePath;
    }

    /**
     * Checks if the user can download any data export.
     *
     * @return a DataExportDTO containing the id of the data export to download or null if no data export can be downloaded
     */
    public DataExportDTO canDownloadAnyDataExport() {
        var noDataExport = new DataExportDTO(null, null, null, null);
        var user = userRepository.getUser();
        var dataExportsFromUser = dataExportRepository.findAllDataExportsByUserIdOrderByRequestDateDesc(user.getId());
        if (dataExportsFromUser.isEmpty()) {
            return noDataExport;
        }
        for (var dataExport : dataExportsFromUser) {
            if (dataExport.getDataExportState().isDownloadable()) {
                ZonedDateTime nextRequestDate = retrieveNextRequestDate(dataExport);
                return new DataExportDTO(dataExport.getId(), dataExport.getDataExportState(), dataExport.getCreatedDate().atZone(ZoneId.systemDefault()), nextRequestDate);
            }
        }
        var latestDataExport = dataExportsFromUser.getFirst();
        return new DataExportDTO(null, latestDataExport.getDataExportState(), latestDataExport.getCreatedDate().atZone(ZoneId.systemDefault()),
                retrieveNextRequestDate(latestDataExport));
    }

    /**
     * Calculates the next date when the user can request a data export.
     * <p>
     * This is the date when the last data export was requested (stored in the createdDate) + the constant DAYS_BETWEEN_DATA_EXPORTS.
     * By default, DAYS_BETWEEN_DATA_EXPORTS is set to 14 days.
     * This can be changed by setting the property artemis.data-export.days-between-data-exports in the application.yml file.
     *
     * @param dataExport the data export for which the next request date should be calculated
     * @return the next date when the user can request a data export
     */
    @NonNull
    private ZonedDateTime retrieveNextRequestDate(DataExport dataExport) {
        return dataExport.getCreatedDate().atZone(ZoneId.systemDefault()).plusDays(DAYS_BETWEEN_DATA_EXPORTS);
    }

    /**
     * Deletes the given data export and sets the state to DELETED or DOWNLOADED_DELETED depending on whether the export has been downloaded or not.
     * Also sets the filePath to null so that the UI knows the file is no longer available.
     *
     * @param dataExport the data export to delete
     */
    public void deleteDataExportAndSetDataExportState(DataExport dataExport) {
        if (dataExport.getFilePath() == null) {
            return;
        }
        fileService.schedulePathForDeletion(Path.of(dataExport.getFilePath()), 2);
        if (dataExport.getDataExportState().hasBeenDownloaded()) {
            dataExport.setDataExportState(DataExportState.DOWNLOADED_DELETED);
        }
        else {
            dataExport.setDataExportState(DataExportState.DELETED);
        }
        dataExport.setFilePath(null);
        dataExportRepository.save(dataExport);
    }

    /**
     * Checks if the data export can be downloaded.
     * <p>
     * The data export can be downloaded if its state is either EMAIL_SENT, EMAIL_FAILED, or DOWNLOADED.
     *
     * @param dataExport the data export to check
     * @throws AccessForbiddenException if the data export is not in a downloadable state
     */
    public void checkDataExportCanBeDownloadedElseThrow(DataExport dataExport) {
        if (!dataExport.getDataExportState().isDownloadable()) {
            throw new AccessForbiddenException("Data export has either not been created or already been deleted");
        }
    }

}
