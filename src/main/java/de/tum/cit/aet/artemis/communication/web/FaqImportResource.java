package de.tum.cit.aet.artemis.communication.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.Faq;
import de.tum.cit.aet.artemis.communication.dto.FaqDTO;
import de.tum.cit.aet.artemis.communication.dto.FaqImportSearchResultDTO;
import de.tum.cit.aet.artemis.communication.dto.ImportFaqsDTO;
import de.tum.cit.aet.artemis.communication.service.FaqImportService;
import de.tum.cit.aet.artemis.communication.service.FaqService;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.FaqSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/** REST endpoints for finding and copying individual FAQs into a course. */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.FAQ)
@RestController
@RequestMapping("api/communication/")
public class FaqImportResource {

    private static final Logger log = LoggerFactory.getLogger(FaqImportResource.class);

    private static final String FORBIDDEN = "The caller is not an instructor in the course, or the course does not exist and the caller is no administrator.";

    private final FaqImportService faqImportService;

    private final UserRepository userRepository;

    private final FaqService faqService;

    private final Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService;

    /**
     * Creates the FAQ import endpoints and their optional global-search integration.
     *
     * @param faqImportService                searches and persists FAQ copies
     * @param userRepository                  loads the caller for source authorization
     * @param faqService                      ingests accepted copies into Iris when enabled
     * @param searchableEntityWeaviateService indexes copies when global search is available
     */
    public FaqImportResource(FaqImportService faqImportService, UserRepository userRepository, FaqService faqService,
            Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService) {
        this.faqImportService = faqImportService;
        this.userRepository = userRepository;
        this.faqService = faqService;
        this.searchableEntityWeaviateService = searchableEntityWeaviateService;
    }

    /**
     * Searches FAQs the caller can read in other courses.
     *
     * @param courseId   the target course, where instructor access is required
     * @param searchTerm a literal substring of the question, answer, or course name
     * @param page       the zero-based index of a page of ten results
     * @return the matching page, with source courses and the exact total
     */
    @Operation(summary = "Search the FAQs of other courses for an import", description = """
            Requires the instructor role in the course. Finds the accepted FAQs of the courses the caller takes part in, and all FAQs of the courses \
            where the caller is at least a tutor. An administrator with admin access finds the FAQs of all courses.""")
    @ApiResponse(responseCode = "200", description = "A page of ten FAQs")
    @ApiResponse(responseCode = "400", description = "The search text has more than 200 characters, or the page is negative.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @GetMapping("courses/{courseId}/faqs/for-import")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<FaqImportSearchResultDTO> searchForImport(@PathVariable long courseId,
            @Parameter(description = "Literal, case-insensitive substring of the question, answer or source course title; an empty term matches every visible FAQ") @RequestParam(defaultValue = "") @Size(max = 200) String searchTerm,
            @Parameter(description = "Zero-based page of ten results, ordered by question and ID") @RequestParam(defaultValue = "0") @Min(0) int page) {
        return ResponseEntity.ok(faqImportService.searchForImport(courseId, searchTerm, page, userRepository.getUserWithAuthorities()));
    }

    /**
     * Copies selected FAQs after rechecking every source FAQ's visibility.
     *
     * @param courseId the target course, where instructor access is required
     * @param options  the selected source IDs
     * @return the created copies; source FAQs are unchanged
     */
    @Operation(summary = "Copy FAQs of other courses into a course", description = "Requires the instructor role in the course. Copies all selected FAQs or none.")
    @ApiResponse(responseCode = "201", description = "The created copies")
    @ApiResponse(responseCode = "400", description = "The selection is empty, has more than 500 FAQs, or names an FAQ that does not exist or belongs to this course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course, the course does not exist and the caller is no administrator, or the caller cannot see a selected FAQ.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course does not exist. Only an administrator gets this answer.", content = @Content)
    @PostMapping("courses/{courseId}/faqs/import")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<FaqDTO>> importSelected(@PathVariable long courseId, @Valid @RequestBody ImportFaqsDTO options) {
        var imported = faqImportService.importSelectedFaqs(courseId, options.faqIds(), userRepository.getUserWithAuthorities());
        imported.forEach(this::indexImportedFaq);
        return ResponseEntity.created(URI.create("/api/communication/courses/" + courseId + "/faqs")).body(imported.stream().map(FaqDTO::new).toList());
    }

    /**
     * Updates Iris and global search independently after the copy has been committed.
     * Integration failures are logged without changing the successful import response, preventing duplicate copies on retry.
     *
     * @param faq persisted FAQ copy with its target course loaded
     */
    private void indexImportedFaq(Faq faq) {
        try {
            faqService.autoIngestFaqIntoPyris(faq.getId());
        }
        catch (RuntimeException e) {
            log.warn("Could not ingest imported FAQ {} into Iris", faq.getId(), e);
        }
        try {
            searchableEntityWeaviateService.ifPresent(service -> service.upsertFaqAsync(FaqSearchableEntityDTO.fromFaq(faq)));
        }
        catch (RuntimeException e) {
            log.warn("Could not index imported FAQ {} for global search", faq.getId(), e);
        }
    }

}
