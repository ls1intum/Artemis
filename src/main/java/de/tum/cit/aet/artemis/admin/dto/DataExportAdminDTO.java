package de.tum.cit.aet.artemis.admin.dto;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.admin.domain.DataExportState;

/**
 * DTO for admin data export overview, including user information.
 *
 * @param id                   the id of the data export
 * @param userId               the id of the user who requested the export
 * @param userLogin            the login of the user
 * @param userName             the name of the user
 * @param dataExportState      the current state of the export
 * @param createdDate          when the export was requested
 * @param creationFinishedDate when the export creation was completed (null if not yet created)
 * @param downloadable         whether the export can be downloaded (file exists and state allows download)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DataExportAdminDTO(long id, Long userId, String userLogin, String userName, DataExportState dataExportState, ZonedDateTime createdDate,
        ZonedDateTime creationFinishedDate, boolean downloadable) {

    /**
     * Used by the query of the admin overview. An export can be downloaded when its file exists and its state allows it.
     */
    public DataExportAdminDTO(long id, Long userId, String userLogin, String userFirstName, String userLastName, DataExportState dataExportState, Instant createdDate,
            ZonedDateTime creationFinishedDate, String filePath) {
        this(id, userId, userLogin, User.displayName(userFirstName, userLastName, userLogin), dataExportState,
                createdDate != null ? createdDate.atZone(ZoneId.systemDefault()) : null, creationFinishedDate, filePath != null && dataExportState.isDownloadable());
    }
}
