package de.tum.cit.aet.artemis.atlas.web.admin;

import java.net.URI;
import java.net.URISyntaxException;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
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
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.StandardizedCompetency;
import de.tum.cit.aet.artemis.atlas.dto.standardizedCompetency.KnowledgeAreaRequestDTO;
import de.tum.cit.aet.artemis.atlas.dto.standardizedCompetency.KnowledgeAreaResultDTO;
import de.tum.cit.aet.artemis.atlas.dto.standardizedCompetency.StandardizedCompetencyCatalogDTO;
import de.tum.cit.aet.artemis.atlas.dto.standardizedCompetency.StandardizedCompetencyRequestDTO;
import de.tum.cit.aet.artemis.atlas.dto.standardizedCompetency.StandardizedCompetencyResultDTO;
import de.tum.cit.aet.artemis.atlas.service.competency.KnowledgeAreaService;
import de.tum.cit.aet.artemis.atlas.service.competency.StandardizedCompetencyService;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * Admin REST controller for managing {@link StandardizedCompetency} entities.
 */
@Conditional(AtlasEnabled.class)
@FeatureToggle(Feature.StandardizedCompetencies)
@EnforceAdmin
@Lazy
@FeatureUsage(UserFeature.STANDARDIZED_COMPETENCIES)
@RestController
@RequestMapping("api/atlas/admin/")
public class AdminStandardizedCompetencyResource {

    private static final Logger log = LoggerFactory.getLogger(AdminStandardizedCompetencyResource.class);

    private static final String FORBIDDEN = "The caller has no administrator access, or the StandardizedCompetencies feature toggle is disabled.";

    private static final String INVALID_COMPETENCY = "The title or the knowledge area is missing, or a field is too long.";

    private final StandardizedCompetencyService standardizedCompetencyService;

    private final KnowledgeAreaService knowledgeAreaService;

    private final JsonMapper objectMapper;

    public AdminStandardizedCompetencyResource(StandardizedCompetencyService standardizedCompetencyService, KnowledgeAreaService knowledgeAreaService, JsonMapper objectMapper) {
        this.standardizedCompetencyService = standardizedCompetencyService;
        this.knowledgeAreaService = knowledgeAreaService;
        this.objectMapper = objectMapper;
    }

    /**
     * POST admin/standardized-competencies : Creates a new standardized competency
     *
     * @param competency the standardized competency that should be created
     * @return the ResponseEntity with status 201 (Created) and with body containing the new standardized competency
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PostMapping("standardized-competencies")
    @Operation(summary = "Create a standardized competency")
    @ApiResponse(responseCode = "201", description = "The standardized competency was created.")
    @ApiResponse(responseCode = "400", description = INVALID_COMPETENCY, content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The knowledge area or the source does not exist.", content = @Content)
    public ResponseEntity<StandardizedCompetencyResultDTO> createStandardizedCompetency(@RequestBody @Valid StandardizedCompetencyRequestDTO competency) throws URISyntaxException {
        log.debug("REST request to create standardized competency : {}", competency);

        var persistedCompetency = standardizedCompetencyService.createStandardizedCompetency(competency);

        return ResponseEntity.created(new URI("/api/standardized-competencies/" + persistedCompetency.getId())).body(StandardizedCompetencyResultDTO.of(persistedCompetency));
    }

    /**
     * PUT admin/standardized-competencies/{competencyId} : Updates an existing standardized competency
     *
     * @param competencyId the id of the competency that should be updated
     * @param competency   the updated competency
     * @return the ResponseEntity with status 200 (OK) and with body the updated standardized competency
     */
    @PutMapping("standardized-competencies/{competencyId}")
    @Operation(summary = "Update a standardized competency")
    @ApiResponse(responseCode = "200", description = "The updated standardized competency")
    @ApiResponse(responseCode = "400", description = INVALID_COMPETENCY, content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The standardized competency, the knowledge area or the source does not exist.", content = @Content)
    public ResponseEntity<StandardizedCompetencyResultDTO> updateStandardizedCompetency(@PathVariable long competencyId,
            @RequestBody @Valid StandardizedCompetencyRequestDTO competency) {
        log.debug("REST request to update standardized competency : {}", competency);

        var persistedCompetency = standardizedCompetencyService.updateStandardizedCompetency(competencyId, competency);

        return ResponseEntity.ok(StandardizedCompetencyResultDTO.of(persistedCompetency));
    }

    /**
     * DELETE admin/standardized-competencies/{competencyId} : Deletes a standardized competency
     *
     * @param competencyId the id of the competency that should be deleted
     * @return the ResponseEntity with status 200 (OK)
     */
    @DeleteMapping("standardized-competencies/{competencyId}")
    @Operation(summary = "Delete a standardized competency")
    @ApiResponse(responseCode = "200", description = "The standardized competency was deleted. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The standardized competency does not exist.", content = @Content)
    public ResponseEntity<Void> deleteStandardizedCompetency(@PathVariable long competencyId) {
        log.debug("REST request to delete standardized competency : {}", competencyId);

        standardizedCompetencyService.deleteStandardizedCompetencyElseThrow(competencyId);

        return ResponseEntity.ok().build();
    }

    /**
     * POST admin/standardized-competencies/knowledge-areas : Creates a new knowledge area
     *
     * @param knowledgeArea the knowledge area that should be created
     * @return the ResponseEntity with status 201 (Created) and with body containing the new knowledge area
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PostMapping("standardized-competencies/knowledge-areas")
    @Operation(summary = "Create a knowledge area", description = "Without parentId, the knowledge area is at the top level.")
    @ApiResponse(responseCode = "201", description = "The knowledge area was created.")
    @ApiResponse(responseCode = "400", description = "The title or the short title is missing, or a field is too long.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The parent does not exist.", content = @Content)
    public ResponseEntity<KnowledgeAreaResultDTO> createKnowledgeArea(@RequestBody @Valid KnowledgeAreaRequestDTO knowledgeArea) throws URISyntaxException {
        log.debug("REST request to create knowledge area : {}", knowledgeArea);

        var persistedKnowledgeArea = knowledgeAreaService.createKnowledgeArea(knowledgeArea);

        return ResponseEntity.created(new URI("/api/standardized-competencies/knowledge-areas" + persistedKnowledgeArea.getId()))
                .body(KnowledgeAreaResultDTO.of(persistedKnowledgeArea));
    }

    /**
     * PUT admin/standardized-competencies/knowledge-areas/{knowledgeAreaId} : Updates an existing knowledge area
     *
     * @param knowledgeAreaId the id of the knowledge area that should be updated
     * @param knowledgeArea   the updated knowledge area
     * @return the ResponseEntity with status 200 (OK) and with body the updated knowledge area
     */
    @PutMapping("standardized-competencies/knowledge-areas/{knowledgeAreaId}")
    @Operation(summary = "Update a knowledge area", description = "Without parentId, the knowledge area moves to the top level.")
    @ApiResponse(responseCode = "200", description = "The updated knowledge area")
    @ApiResponse(responseCode = "400", description = "The title or the short title is missing, a field is too long, or the parent is the knowledge area itself or one of its descendants.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The knowledge area or the parent does not exist.", content = @Content)
    public ResponseEntity<KnowledgeAreaResultDTO> updateKnowledgeArea(@PathVariable long knowledgeAreaId, @RequestBody @Valid KnowledgeAreaRequestDTO knowledgeArea) {
        log.debug("REST request to update knowledge area : {}", knowledgeArea);

        var persistedKnowledgeArea = knowledgeAreaService.updateKnowledgeArea(knowledgeAreaId, knowledgeArea);

        return ResponseEntity.ok(KnowledgeAreaResultDTO.of(persistedKnowledgeArea));
    }

    /**
     * DELETE admin/standardized-competencies/knowledge-areas/{knowledgeAreaId} : Deletes a knowledge area
     *
     * @param knowledgeAreaId the id of the knowledge area that should be deleted
     * @return the ResponseEntity with status 200 (OK)
     */
    @DeleteMapping("standardized-competencies/knowledge-areas/{knowledgeAreaId}")
    @Operation(summary = "Delete a knowledge area", description = "Also deletes its descendants and their competencies.")
    @ApiResponse(responseCode = "200", description = "The knowledge area was deleted. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    @ApiResponse(responseCode = "404", description = "The knowledge area does not exist.", content = @Content)
    public ResponseEntity<Void> deleteKnowledgeArea(@PathVariable long knowledgeAreaId) {
        log.debug("REST request to delete knowledge area : {}", knowledgeAreaId);

        knowledgeAreaService.deleteKnowledgeAreaElseThrow(knowledgeAreaId);

        return ResponseEntity.ok().build();
    }

    /**
     * PUT admin/standardized-competencies/import : Imports a catalog of standardized competencies, knowledge areas and sources
     *
     * @param standardizedCompetencyCatalogDTO the DTO containing the standardized competency catalog
     * @return the ResponseEntity with status 200 (OK)
     */
    @PutMapping("standardized-competencies/import")
    @Operation(summary = "Import a catalog of standardized competencies", description = "Adds the knowledge areas, competencies and sources of the catalog to the existing ones.")
    @ApiResponse(responseCode = "200", description = "The catalog was imported. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "A title or a short title is missing, a field is too long, or a competency refers to a source that is not in the catalog.", content = @Content)
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<Void> importStandardizedCompetencyCatalog(@RequestBody @Valid StandardizedCompetencyCatalogDTO standardizedCompetencyCatalogDTO) {
        log.debug("REST request to import standardized competency catalog");

        standardizedCompetencyService.importStandardizedCompetencyCatalog(standardizedCompetencyCatalogDTO);

        return ResponseEntity.ok().build();
    }

    /**
     * GET admin/standardized-competencies/export : Exports the catalog of standardized competencies, knowledge areas and sources of this Artemis instance
     *
     * @return the ResponseEntity with status 200 (OK) and the body containing the standardized competency catalog
     */
    @GetMapping("standardized-competencies/export")
    @Operation(summary = "Export the catalog of standardized competencies", description = "Returns the catalog in the format that the import accepts.")
    @ApiResponse(responseCode = "200", description = "The catalog; its file name is in the Content-Disposition header.", content = @Content(mediaType = "application/json", schema = @Schema(implementation = StandardizedCompetencyCatalogDTO.class)))
    @ApiResponse(responseCode = "403", description = FORBIDDEN, content = @Content)
    public ResponseEntity<String> exportStandardizedCompetencyCatalog() {
        log.debug("REST request to export standardized competency catalog");

        var catalog = standardizedCompetencyService.exportStandardizedCompetencyCatalog();
        var catalogJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(catalog);

        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.setContentType(MediaType.APPLICATION_JSON);
        responseHeaders.setContentDispositionFormData("attachment", "competencies.json");

        return ResponseEntity.ok().headers(responseHeaders).body(catalogJson);
    }
}
