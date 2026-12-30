package de.tum.cit.aet.artemis.atlas.web.admin;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.dto.ScienceEnabledCourseDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceResearchExportAuditDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceResearchExportRequestDTO;
import de.tum.cit.aet.artemis.atlas.service.ScienceCourseService;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.dto.CourseForRoleAssignmentDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * Admin REST controller for managing science data collection and exports.
 */
@Conditional(AtlasEnabled.class)
@FeatureUsage(UserFeature.SCIENCE_ADMINISTRATION)
@FeatureToggle(Feature.Science)
@EnforceAdmin
@Lazy
@RestController
@RequestMapping("api/atlas/admin/science/")
public class AdminScienceResource {

    private static final int MAX_SEARCH_TERM_LENGTH = 100;

    private static final String FORBIDDEN = "The caller has no administrator access, or the Science feature toggle is disabled.";

    private final ScienceCourseService scienceCourseService;

    public AdminScienceResource(ScienceCourseService scienceCourseService) {
        this.scienceCourseService = scienceCourseService;
    }

    /**
     * GET courses : Returns the science-enabled course history.
     *
     * @return the ResponseEntity with status 200 (OK) and the enabled-course history
     */
    @GetMapping("courses")
    @Operation(summary = "List the courses that collect or collected science data")
    @ApiResponse(responseCode = "200", description = "The courses, the last changed first")
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<List<ScienceEnabledCourseDTO>> getScienceEnabledCourseHistory() {
        return ResponseEntity.ok(scienceCourseService.getEnabledCourseHistory());
    }

    /**
     * GET selectable-courses : Searches the courses an administrator can enable science data collection for, by a part
     * of their title or short name. A blank search term finds nothing.
     *
     * @param searchTerm the text to look for in the title and the short name of the courses, at most 100 characters
     * @param size       the maximum number of courses to return
     * @return the ResponseEntity with status 200 (OK) and the matching courses, best match first
     */
    @GetMapping("selectable-courses")
    @Operation(summary = "Search the courses that can collect science data", description = "Finds courses by a part of their title or short name. A blank search term finds nothing.")
    @ApiResponse(responseCode = "200", description = "The matching courses, best match first")
    @ApiResponse(responseCode = "400", description = "searchTerm is longer than 100 characters, or size is not between 1 and 50.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<List<CourseForRoleAssignmentDTO>> searchSelectableCourses(@RequestParam(defaultValue = "") @Size(max = MAX_SEARCH_TERM_LENGTH) String searchTerm,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        return ResponseEntity.ok(scienceCourseService.searchSelectableCourses(searchTerm, size));
    }

    /**
     * PUT courses/{courseId} : Enables science data collection for a course.
     *
     * @param courseId the id of the course
     * @return the ResponseEntity with status 200 (OK) and the enabled-course entry
     */
    @PutMapping("courses/{courseId}")
    @Operation(summary = "Enable science data collection for a course")
    @ApiResponse(responseCode = "200", description = "The enabled course")
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The course does not exist.", content = @Content)
    public ResponseEntity<ScienceEnabledCourseDTO> enableScienceForCourse(@PathVariable long courseId) {
        return ResponseEntity.ok(scienceCourseService.enableCourse(courseId));
    }

    /**
     * DELETE courses/{courseId} : Disables science data collection for a course.
     *
     * @param courseId the id of the course
     * @return the ResponseEntity with status 200 (OK) and the updated enabled-course entry
     */
    @DeleteMapping("courses/{courseId}")
    @Operation(summary = "Disable science data collection for a course", description = "Keeps the course in the list as inactive, and keeps the collected data.")
    @ApiResponse(responseCode = "200", description = "The disabled course")
    @ApiResponse(responseCode = "400", description = "The course never collected science data.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<ScienceEnabledCourseDTO> disableScienceForCourse(@PathVariable long courseId) {
        return ResponseEntity.ok(scienceCourseService.disableCourse(courseId));
    }

    /**
     * GET export-audits : Returns the immutable science research export audit history.
     *
     * @return the ResponseEntity with status 200 (OK) and the export audit history
     */
    @GetMapping("export-audits")
    @Operation(summary = "List the past research exports", description = "Each entry shows who exported which data for what purpose.")
    @ApiResponse(responseCode = "200", description = "The exports, the latest first")
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<List<ScienceResearchExportAuditDTO>> getScienceResearchExportAudits() {
        return ResponseEntity.ok(scienceCourseService.getResearchExportAudits());
    }

    /**
     * POST exports : Creates a pseudonymized science research CSV export.
     *
     * @param request the export filter and purpose
     * @return the ResponseEntity with status 200 (OK) and the generated CSV file
     * @throws IOException if the generated file cannot be streamed
     */
    // The server writes the CSV to a temporary file and streams it, but the administration client receives it as a Blob,
    // which browsers buffer whole before the download starts. That is the platform's standard download shape - repository
    // and submission exports ship far larger payloads the same way - and it bounds this endpoint at what one browser can
    // hold. It is adequate because a research export covers one course a handful of times per semester; an export sized
    // to exhaust that would need a different contract for every export in Artemis, not just this one.
    @PostMapping("exports")
    @Operation(summary = "Export science events for research", description = """
            Creates a CSV file with pseudonymized identities and records the export in the audit history. Leave out eventTypes \
            to export every type.""")
    @ApiResponse(responseCode = "200", description = "The CSV file; its name is in the Content-Disposition header.", content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "courseIds or eventTypes is empty, purpose is blank or longer than 1000 characters, or from is after to.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<Resource> createScienceResearchExport(@RequestBody @Valid ScienceResearchExportRequestDTO request) throws IOException {
        var export = scienceCourseService.createResearchExport(request);
        String filename = "science-research-export-" + ZonedDateTime.now().toInstant().toEpochMilli() + ".csv";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
        InputStreamResource body = new InputStreamResource(export.open());
        return ResponseEntity.ok().headers(headers).contentLength(export.contentLength()).contentType(new MediaType("text", "csv")).body(body);
    }
}
