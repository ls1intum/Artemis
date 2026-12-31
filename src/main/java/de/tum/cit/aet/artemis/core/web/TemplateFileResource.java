package de.tum.cit.aet.artemis.core.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for static programming and course templates.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.LECTURE_UNITS)
@RestController
@RequestMapping("api/core/")
public class TemplateFileResource {

    private static final Logger log = LoggerFactory.getLogger(TemplateFileResource.class);

    private final ResourceLoaderService resourceLoaderService;

    public TemplateFileResource(ResourceLoaderService resourceLoaderService) {
        this.resourceLoaderService = resourceLoaderService;
    }

    /**
     * GET /files/templates/:language/:projectType : Get the readme template of a programming language and a project type.
     * <p>
     * The readme file contains the default problem statement for new programming exercises.
     *
     * @param language    The programming language for which the template file should be returned
     * @param projectType The project type for which the template file should be returned. If it has no template of its own, the one of the language is returned.
     * @return The requested file, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.PROGRAMMING_AUTHORING)
    @GetMapping("files/templates/{language}/{projectType}")
    @EnforceAtLeastStudent
    @Operation(summary = "Get the default problem statement for a programming language and a project type")
    @ApiResponse(responseCode = "200", description = "The problem statement as Markdown. A project type without its own one gets that of the language.", content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "The programming language or the project type is unknown.", content = @Content)
    @ApiResponse(responseCode = "404", description = "There is no problem statement for the programming language.", content = @Content)
    public ResponseEntity<byte[]> getTemplateFile(@Parameter(description = "The programming language.") @PathVariable ProgrammingLanguage language,
            @Parameter(description = "The project type.") @PathVariable ProjectType projectType) {
        log.debug("REST request to get readme file for programming language {} and project type {}", language, projectType);
        return getTemplateFileContentWithResponse(language, projectType.name().toLowerCase(Locale.ROOT));
    }

    /**
     * GET /files/templates/:language : Get the readme template of a programming language.
     * <p>
     * The readme file contains the default problem statement for new programming exercises.
     *
     * @param language The programming language for which the template file should be returned
     * @return The requested file, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.PROGRAMMING_AUTHORING)
    @GetMapping("files/templates/{language}")
    @EnforceAtLeastStudent
    @Operation(summary = "Get the default problem statement for a programming language")
    @ApiResponse(responseCode = "200", description = "The problem statement as Markdown.", content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "The programming language is unknown.", content = @Content)
    @ApiResponse(responseCode = "404", description = "There is no problem statement for the programming language.", content = @Content)
    public ResponseEntity<byte[]> getTemplateFileOfLanguage(@Parameter(description = "The programming language.") @PathVariable ProgrammingLanguage language) {
        log.debug("REST request to get readme file for programming language {}", language);
        return getTemplateFileContentWithResponse(language, "");
    }

    private ResponseEntity<byte[]> getTemplateFileContentWithResponse(ProgrammingLanguage language, String projectTypePrefix) {
        String languagePrefix = language.name().toLowerCase(Locale.ROOT);
        try {
            Resource fileResource = resourceLoaderService.getResource(Path.of("templates", languagePrefix, projectTypePrefix, "readme"));
            if (!fileResource.exists() && !projectTypePrefix.isEmpty()) {
                // Load without project type if not found with project type
                fileResource = resourceLoaderService.getResource(Path.of("templates", languagePrefix, "readme"));
            }
            byte[] fileContent;
            try (InputStream inputStream = fileResource.getInputStream()) {
                fileContent = inputStream.readAllBytes();
            }
            HttpHeaders responseHeaders = new HttpHeaders();
            responseHeaders.setContentType(MediaType.TEXT_PLAIN);
            return new ResponseEntity<>(fileContent, responseHeaders, HttpStatus.OK);
        }
        catch (IOException ex) {
            log.debug("Error when retrieving template file : {}", ex.getMessage());
            HttpHeaders responseHeaders = new HttpHeaders();
            return new ResponseEntity<>(null, responseHeaders, HttpStatus.NOT_FOUND);
        }
    }

    /**
     * GET /files/templates/code-of-conduct : Get the Code of Conduct template
     *
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.CONVERSATION_ORGANIZATION)
    @GetMapping("files/templates/code-of-conduct")
    @EnforceAtLeastStudent
    @Operation(summary = "Get the template for the code of conduct of a course")
    @ApiResponse(responseCode = "200", description = "The template as Markdown.", content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "503", description = "The template cannot be read. The body is the reason as plain text.", content = @Content)
    public ResponseEntity<String> getCourseCodeOfConduct() throws IOException {
        // TODO: store a Constant
        var templatePath = Path.of("templates", "codeofconduct", "README.md");
        log.debug("REST request to get template : {}", templatePath);
        var resource = resourceLoaderService.getResource(templatePath);
        try (InputStream inputStream = resource.getInputStream()) {
            return ResponseEntity.ok(new String(inputStream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

}
