package de.tum.cit.aet.artemis.exam.web.room.admin;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDeletionSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomImportPreviewDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomUploadInformationDTO;
import de.tum.cit.aet.artemis.exam.service.ExamRoomService;
import de.tum.cit.aet.artemis.exam.web.room.ExamRoomManagementResource;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for admin-only exam room management operations: importing rooms from their JSON files, exporting them
 * as such files, and deleting them. See the description of {@link ExamRoomManagementResource} for an explanation of the
 * available features, and the administrator documentation on exam rooms for the file format.
 */
@Conditional(ExamEnabled.class)
@EnforceAdmin
@Lazy
@FeatureUsage(UserFeature.EXAM_ROOMS)
@RestController
@RequestMapping("api/exam/rooms/admin/")
public class AdminExamRoomManagementResource {

    private static final Logger log = LoggerFactory.getLogger(AdminExamRoomManagementResource.class);

    private static final String ENTITY_NAME = "examRoom";

    private final ExamRoomService examRoomService;

    private final MultipartProperties multipartProperties;

    public AdminExamRoomManagementResource(ExamRoomService examRoomService, MultipartProperties multipartProperties) {
        this.examRoomService = examRoomService;
        this.multipartProperties = multipartProperties;
    }

    /**
     * POST /exam/rooms/admin/upload: Import exam rooms from their JSON files. A room whose room number exists already
     * replaces the existing room. Nothing is saved if any file does not follow the exam room format.
     *
     * @param files JSON files of single rooms, named after the room number, and ZIP files of such JSON files. Each room file has the following properties:
     *                  "number" : alternative room number (optional),
     *                  "name" : room name,
     *                  "shortname" : alternative room name (optional),
     *                  "building" : short enclosing building name,
     *                  "rows" : list of rows,
     *                  "layouts" : layouts by name
     * @return a response entity with status 200 and information about the import.
     */
    @PostMapping(value = "upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ExamRoomUploadInformationDTO> uploadExamRooms(@RequestParam("files") List<MultipartFile> files) {
        log.debug("REST request to import exam rooms from {} files", files.size());
        checkFileSizes(files);
        return ResponseEntity.ok(examRoomService.importExamRoomFiles(files));
    }

    /**
     * POST /exam/rooms/admin/upload/preview: Check exam room files without saving them.
     *
     * @param files the files, as for {@link #uploadExamRooms}
     * @return a response entity with status 200, the rooms an import would save, and the reasons why files do not follow the format
     */
    @PostMapping(value = "upload/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ExamRoomImportPreviewDTO> previewExamRoomUpload(@RequestParam("files") List<MultipartFile> files) {
        log.debug("REST request to check {} exam room files", files.size());
        checkFileSizes(files);
        return ResponseEntity.ok(examRoomService.previewImport(files));
    }

    private void checkFileSizes(List<MultipartFile> files) {
        final DataSize maxSize = multipartProperties.getMaxFileSize();
        final long maxBytes = maxSize.toBytes();
        if (maxBytes > 0 && files.stream().anyMatch(file -> file.getSize() > maxBytes)) {
            throw new BadRequestAlertException("The rooms file exceeds the %s limit".formatted(maxSize.toString()), ENTITY_NAME, "room.fileTooLarge",
                    Map.of("maxSize", maxSize.toString()));
        }
    }

    /**
     * GET /exam/rooms/admin/overview: Get overview over the exam room DB status without the context of an exam.
     *
     * @return a response entity with status 200 and information about the exam room DB status.
     */
    @GetMapping("overview")
    public ResponseEntity<ExamRoomOverviewDTO> getAdminExamRoomOverview() {
        log.debug("REST request to get exam room overview as admin");
        return ResponseEntity.ok(examRoomService.getExamRoomOverview());
    }

    /**
     * GET /exam/rooms/admin/room/{roomNumber}: Get the seating plan and layouts of the newest version of an exam room.
     *
     * @param roomNumber the room number
     * @return a response entity with status 200 and the room, or 404 if there is no room with this room number
     */
    @GetMapping("room/{roomNumber}")
    public ResponseEntity<ExamRoomDetailsDTO> getAdminExamRoomDetails(@PathVariable String roomNumber) {
        log.debug("REST request to get exam room {} as admin", roomNumber);
        return ResponseEntity.ok(examRoomService.getExamRoomDetails(roomNumber));
    }

    /**
     * GET /exam/rooms/admin/room/{roomNumber}/file: Export the newest version of an exam room as its JSON file, which can be imported again.
     *
     * @param roomNumber the room number
     * @return a response entity with status 200 and the JSON file, or 404 if there is no room with this room number
     */
    @GetMapping("room/{roomNumber}/file")
    @ApiResponse(responseCode = "200", description = "The JSON file of the room, named after the room number.", content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE, schema = @Schema(type = "string", format = "binary")))
    public ResponseEntity<byte[]> exportExamRoom(@PathVariable String roomNumber) {
        log.debug("REST request to export exam room {}", roomNumber);
        return asAttachment(examRoomService.exportExamRoom(roomNumber));
    }

    /**
     * GET /exam/rooms/admin/export: Export the newest version of all exam rooms as a ZIP file of their JSON files, which can be imported again.
     *
     * @return a response entity with status 200 and the ZIP file
     */
    @GetMapping("export")
    @ApiResponse(responseCode = "200", description = "A ZIP file with the JSON file of each room.", content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE, schema = @Schema(type = "string", format = "binary")))
    public ResponseEntity<byte[]> exportAllExamRooms() {
        log.debug("REST request to export all exam rooms");
        return asAttachment(examRoomService.exportAllExamRooms());
    }

    private static ResponseEntity<byte[]> asAttachment(ExamRoomService.ExportedFile file) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString()).header("filename", file.fileName())
                .contentLength(file.content().length).body(file.content());
    }

    /**
     * DELETE /exam/rooms/admin/room/{roomNumber}: Delete an exam room with all its versions. A room that an exam uses cannot be deleted.
     *
     * @param roomNumber the room number
     * @return a response entity with status 200 and the number of deleted versions, 404 if there is no room with this room number, or 400 if an exam uses the room
     */
    @DeleteMapping("room/{roomNumber}")
    public ResponseEntity<ExamRoomDeletionSummaryDTO> deleteExamRoom(@PathVariable String roomNumber) {
        log.info("REST request to delete exam room {}", roomNumber);
        return ResponseEntity.ok(examRoomService.deleteExamRoom(roomNumber));
    }

    /**
     * DELETE /exam/rooms/admin/outdated-and-unused: Delete all outdated and unused exam rooms.
     *
     * @return a response entity with status 200 and a summary of the deletion process.
     */
    @DeleteMapping("outdated-and-unused")
    public ResponseEntity<ExamRoomDeletionSummaryDTO> deleteAllOutdatedAndUnusedExamRooms() {
        log.debug("REST request to delete all outdated and unused exam rooms");
        return ResponseEntity.ok(examRoomService.deleteAllOutdatedAndUnusedExamRooms());
    }
}
