package de.tum.cit.aet.artemis.globalsearch.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.web.util.PaginationUtil.generatePaginationHttpHeaders;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import de.tum.cit.aet.artemis.core.config.ArtemisConfigHelper;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.globalsearch.config.WeaviateEnabled;
import de.tum.cit.aet.artemis.globalsearch.config.WeaviateHealthIndicator;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.domain.IngestionCoverageStatus;
import de.tum.cit.aet.artemis.globalsearch.dto.IndexOverviewDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.IndexedCollectionCountDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.IngestionCoverageDTO;
import de.tum.cit.aet.artemis.globalsearch.service.CoverageRecomputeService;
import de.tum.cit.aet.artemis.globalsearch.service.IngestionCoverageWeaviateReadService;
import de.tum.cit.aet.artemis.iris.api.IrisHealthApi;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * Admin-only endpoints for the ingestion-observability dashboard: the index overview, the stored per-course coverage
 * projection (cross-course views), a live-per-page coverage view (default matrix view), and the refresh of the projection.
 * Only available when Weaviate is enabled; every endpoint requires admin.
 */
@Profile(PROFILE_CORE)
@Conditional(WeaviateEnabled.class)
@EnforceAdmin
@Lazy
@RestController
@RequestMapping("api/global-search/admin/")
@FeatureUsage(UserFeature.INGESTION_DASHBOARD)
public class IngestionCoverageResource {

    /**
     * Upper bound on the page size for the live per-page view. Every course on the page that has lecture units costs
     * four external Weaviate aggregations, one per content collection, because
     * {@link de.tum.cit.aet.artemis.globalsearch.service.IngestionCoverageWeaviateReadService#readPresentContentUnitIds}
     * groups per course rather than per page. The request cost therefore grows with the page size, and the shared
     * {@link Pageable} resolver's default ceiling of 2000 would let one request issue thousands of external calls.
     * <p>
     * The value is the largest page size the dashboard's paginator actually offers, so every choice a user can make in
     * the UI stays valid and only out-of-band requests are rejected. The stored-projection endpoint below reads one
     * local table and is deliberately not bounded by this constant.
     */
    private static final int MAX_LIVE_PAGE_SIZE = 200;

    /** The Iris content collections shown in the overview, addressed by their exact (unprefixed) names. */
    private static final List<String> IRIS_CONTENT_COLLECTIONS = List.of(IngestionCoverageWeaviateReadService.LECTURES_COLLECTION,
            IngestionCoverageWeaviateReadService.LECTURE_TRANSCRIPTIONS_COLLECTION, IngestionCoverageWeaviateReadService.LECTURE_UNIT_SEGMENTS_COLLECTION,
            IngestionCoverageWeaviateReadService.LECTURE_UNITS_COLLECTION);

    // Optional only so OpenAPI docs generation can start without the indicator; at runtime both share WeaviateEnabled, so it is always present.
    private final Optional<WeaviateHealthIndicator> weaviateHealthIndicator;

    private final IngestionCoverageWeaviateReadService weaviateReadService;

    private final CoverageRecomputeService coverageRecomputeService;

    private final ArtemisConfigHelper artemisConfigHelper = new ArtemisConfigHelper();

    private final Environment environment;

    private final Optional<IrisHealthApi> irisHealthApi;

    public IngestionCoverageResource(Optional<WeaviateHealthIndicator> weaviateHealthIndicator, IngestionCoverageWeaviateReadService weaviateReadService,
            CoverageRecomputeService coverageRecomputeService, Environment environment, Optional<IrisHealthApi> irisHealthApi) {
        this.weaviateHealthIndicator = weaviateHealthIndicator;
        this.weaviateReadService = weaviateReadService;
        this.coverageRecomputeService = coverageRecomputeService;
        this.environment = environment;
        this.irisHealthApi = irisHealthApi;
    }

    /**
     * GET .../index/overview : Weaviate reachability + address, whether Iris is enabled, and the live object count of each
     * tracked collection (a collection that cannot be read is reported unavailable, not an error).
     *
     * @return the index overview
     */
    @GetMapping("index/overview")
    public ResponseEntity<IndexOverviewDTO> getIndexOverview() {
        Health health = weaviateHealthIndicator.orElseThrow().health();
        boolean reachable = health.getStatus() == Status.UP;
        String address = String.valueOf(health.getDetails().get(HealthDetails.URL));
        boolean irisEnabled = artemisConfigHelper.isIrisEnabled(environment);
        // Enabled says the module is switched on; reachable says Iris answered. Reporting only the former reads as
        // healthy while Iris is down, which is the state an admin most needs to see.
        boolean irisReachable = irisHealthApi.map(IrisHealthApi::isReachable).orElse(false);

        List<IndexedCollectionCountDTO> collections = new ArrayList<>();
        collections.add(toCountDto(SearchableEntitySchema.COLLECTION_NAME, weaviateReadService.countPrefixedCollection(SearchableEntitySchema.COLLECTION_NAME)));
        for (String collection : IRIS_CONTENT_COLLECTIONS) {
            collections.add(toCountDto(collection, weaviateReadService.countExternalCollection(collection)));
        }
        return ResponseEntity.ok(new IndexOverviewDTO(reachable, address, irisEnabled, irisReachable, collections));
    }

    /**
     * GET .../coverage : the stored per-course coverage projection for the cross-course matrix views (worst-first,
     * release-date, most-recent-ingestion, status/active filter), paginated and sorted on the projection columns and
     * optionally narrowed by a course-title search. Only reads the stored rows; a caller that needs fresh ones sends
     * {@link #refreshCoverage(boolean)} first.
     *
     * @param status   an optional status to filter by
     * @param active   an optional active/inactive course filter
     * @param search   an optional case-insensitive course-title search, applied alongside the filters rather than
     *                     instead of them
     * @param pageable the page and sort
     * @return the requested page of stored coverage rows
     */
    @GetMapping("coverage")
    @ApiResponse(responseCode = "200", headers = @Header(name = "X-Total-Count", schema = @Schema(type = "integer", format = "int64")))
    public ResponseEntity<List<IngestionCoverageDTO>> getStoredCoverage(@RequestParam(required = false) IngestionCoverageStatus status,
            @RequestParam(required = false) Boolean active, @RequestParam(required = false) String search, @ParameterObject Pageable pageable) {
        Page<IngestionCoverageDTO> page = coverageRecomputeService.readStoredCoverage(status, active, search, pageable);
        HttpHeaders headers = generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return new ResponseEntity<>(page.getContent(), headers, HttpStatus.OK);
    }

    /**
     * GET .../coverage/page : the default matrix view - coverage computed LIVE for just the visible page of courses,
     * selected by DB-native sort and an optional title search. Always fresh; never reads the stored projection.
     *
     * @param search   an optional case-insensitive course-title search
     * @param pageable the page and sort (on course columns)
     * @return the requested page of live-computed coverage
     * @throws ResponseStatusException 400 if the page size exceeds {@link #MAX_LIVE_PAGE_SIZE}
     */
    @GetMapping("coverage/page")
    @ApiResponse(responseCode = "200", headers = @Header(name = "X-Total-Count", schema = @Schema(type = "integer", format = "int64")))
    public ResponseEntity<List<IngestionCoverageDTO>> getLiveCoveragePage(@RequestParam(required = false) String search, @ParameterObject Pageable pageable) {
        if (pageable.getPageSize() > MAX_LIVE_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The page size must not be greater than " + MAX_LIVE_PAGE_SIZE);
        }
        Page<IngestionCoverageDTO> page = coverageRecomputeService.computeLiveCoveragePage(search, pageable);
        HttpHeaders headers = generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return new ResponseEntity<>(page.getContent(), headers, HttpStatus.OK);
    }

    /**
     * POST .../coverage/refresh : recomputes the whole projection and answers once it is done, so the read that follows
     * returns the new rows. The refresh button always recomputes; the stored views ask for it only when the projection is
     * stale.
     *
     * @param onlyIfStale whether to keep a projection that is still fresh instead of recomputing it
     * @return 200 once the projection is up to date, or 503 if the recompute could not run or failed
     */
    @PostMapping("coverage/refresh")
    @ApiResponse(responseCode = "200", description = "Coverage is up to date", content = @Content)
    @ApiResponse(responseCode = "503", description = "Coverage could not be recomputed", content = @Content)
    public ResponseEntity<Void> refreshCoverage(@RequestParam(defaultValue = "false") boolean onlyIfStale) {
        CoverageRecomputeService.RecomputeOutcome outcome = onlyIfStale ? coverageRecomputeService.triggerRecomputeIfStale() : coverageRecomputeService.forceRecompute();
        return switch (outcome) {
            case FRESH, RECOMPUTED -> ResponseEntity.ok().build();
            case FAILED, LOCK_TIMEOUT -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        };
    }

    private static IndexedCollectionCountDTO toCountDto(String collection, OptionalLong count) {
        return count.isPresent() ? IndexedCollectionCountDTO.of(collection, count.getAsLong()) : IndexedCollectionCountDTO.unavailable(collection);
    }
}
