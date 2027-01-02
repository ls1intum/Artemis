package de.tum.cit.aet.artemis.core.web.admin;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.core.dto.FileUploadResponseDTO;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.file.FileUploadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for files that administrators upload outside of a course.
 */
@Profile(PROFILE_CORE)
@EnforceAdmin
@Lazy
@FeatureUsage(UserFeature.MARKDOWN_UPLOADS)
@RestController
@RequestMapping("api/core/admin/")
public class AdminFileResource {

    private static final Logger log = LoggerFactory.getLogger(AdminFileResource.class);

    private final FileUploadService fileUploadService;

    public AdminFileResource(FileUploadService fileUploadService) {
        this.fileUploadService = fileUploadService;
    }

    /**
     * POST /admin/markdown-file-upload : Upload a new file for markdown that does not belong to a course, such as for the legal documents.
     * The editors of course content upload through {@code POST /markdown-file-upload}, which checks the role in the course.
     *
     * @param file         The file to save
     * @param keepFileName specifies if original file name should be kept
     * @return The path of the file
     */
    @PostMapping(value = "markdown-file-upload", produces = MediaType.APPLICATION_JSON_VALUE)
    // The mapping names no content type, so the specification would describe a JSON body.
    @RequestBody(required = true, content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE, schema = @Schema(type = "object", requiredProperties = "file"), schemaProperties = @SchemaProperty(name = "file", schema = @Schema(type = "string", format = "binary"))))
    @Operation(summary = "Upload a file for a Markdown text outside of a course, such as a legal document")
    @ApiResponse(responseCode = "201", description = "The file is stored.")
    @ApiResponse(responseCode = "400", description = "The file is missing, or its type is not allowed.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an administrator, or the server requires a sign-in with an approved passkey.", content = @Content)
    @ApiResponse(responseCode = "413", description = "The file is larger than the server accepts.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file could not be stored.", content = @Content)
    public ResponseEntity<FileUploadResponseDTO> saveMarkdownFile(@RequestParam(value = "file") MultipartFile file,
            @Parameter(description = "Whether the stored name contains the original file name.") @RequestParam(defaultValue = "false") boolean keepFileName) {
        log.debug("REST request to upload file for markdown outside of a course: {}", file.getOriginalFilename());
        URI uri = fileUploadService.saveMarkdownFile(file, keepFileName);
        return ResponseEntity.created(uri).body(new FileUploadResponseDTO(uri.toString()));
    }
}
