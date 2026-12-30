package de.tum.cit.aet.artemis.atlas.web;

import java.util.List;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.dto.ScienceConsentUpdateDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceCourseConsentDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceCourseConsentSettingsDTO;
import de.tum.cit.aet.artemis.atlas.dto.ScienceEventDTO;
import de.tum.cit.aet.artemis.atlas.service.ScienceCourseService;
import de.tum.cit.aet.artemis.atlas.service.ScienceEventService;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller providing the science related endpoints.
 */
@Conditional(AtlasEnabled.class)
@FeatureToggle(Feature.Science)
@Lazy
@FeatureUsage(UserFeature.SCIENCE)
@RestController
@RequestMapping("api/atlas/")
public class ScienceResource {

    private static final String TOGGLE_DISABLED = "The Science feature toggle is disabled.";

    private static final String COURSE_NOT_FOUND = "The course does not exist.";

    private static final Logger log = LoggerFactory.getLogger(ScienceResource.class);

    private final ScienceEventService scienceEventService;

    private final ScienceCourseService scienceCourseService;

    public ScienceResource(ScienceEventService scienceEventService, ScienceCourseService scienceCourseService) {
        this.scienceEventService = scienceEventService;
        this.scienceCourseService = scienceCourseService;
    }

    /**
     * PUT science : Logs an event of the given type in the event list
     *
     * @param event the type of the event that should be logged
     * @return the ResponseEntity with status 200 (OK)
     */
    @PutMapping(value = "science")
    @EnforceAtLeastStudent
    @Operation(summary = "Log a science event", description = """
            Stores the event only if the course collects science data and the caller has agreed to it. An event without a \
            type or a course, and an event type that records a consent decision or a deletion, is ignored.""")
    @ApiResponse(responseCode = "200", description = "The event was stored or ignored. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The event type is unknown.", content = @Content)
    @ApiResponse(responseCode = "403", description = TOGGLE_DISABLED, content = @Content)
    public ResponseEntity<Void> science(@RequestBody ScienceEventDTO event) {
        log.debug("REST request to log science event of type {}", event);
        scienceEventService.logEvent(event);
        return ResponseEntity.ok().build();
    }

    /**
     * PUT science/courses/{courseId}/consent : Stores the current user's consent state for a course.
     *
     * @param courseId      the id of the course
     * @param consentUpdate the updated consent state
     * @return the ResponseEntity with status 204 (No Content)
     */
    @PutMapping("science/courses/{courseId}/consent")
    @EnforceAtLeastStudent
    @Operation(summary = "Store your science consent for a course", description = "A stored consent can be withdrawn even after the course stopped collecting data or the caller left it.")
    @ApiResponse(responseCode = "204", description = "The decision was stored. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "active is missing, or the course does not collect science data.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least a student in the course, or the Science feature toggle is disabled.", content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    public ResponseEntity<Void> saveConsentForCurrentUser(@PathVariable long courseId, @RequestBody @Valid ScienceConsentUpdateDTO consentUpdate) {
        scienceCourseService.saveConsentForCurrentUser(courseId, consentUpdate.active());
        return ResponseEntity.noContent().build();
    }

    /**
     * GET science/consents : Returns the current user's course-level science consent states.
     *
     * @return the ResponseEntity with status 200 (OK) and the consent states
     */
    @GetMapping("science/consents")
    @EnforceAtLeastStudent
    @Operation(summary = "List your science consents", description = "Lists the courses that collect or collected science data and that the caller can access or has decided for.")
    @ApiResponse(responseCode = "200", description = "The consents. active is omitted while the caller has not decided.")
    @ApiResponse(responseCode = "403", description = TOGGLE_DISABLED, content = @Content)
    public ResponseEntity<List<ScienceCourseConsentSettingsDTO>> getConsentsForCurrentUser() {
        return ResponseEntity.ok(scienceCourseService.getConsentsForCurrentUser());
    }

    /**
     * GET science/courses/{courseId}/consent : Returns the current user's consent state for one course.
     * <p>
     * The client loads it on every course entry to decide whether it may log learning events, so a call says nothing
     * about anyone opening the consent settings.
     *
     * @param courseId the id of the course
     * @return the ResponseEntity with status 200 (OK) and the consent state
     */
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("science/courses/{courseId}/consent")
    @EnforceAtLeastStudent
    @Operation(summary = "Get your science consent for a course")
    @ApiResponse(responseCode = "200", description = "The consent. active is omitted while the caller has not decided.")
    @ApiResponse(responseCode = "403", description = "The caller is not at least a student in the course and never decided for it, or the Science feature toggle is disabled.", content = @Content)
    public ResponseEntity<ScienceCourseConsentDTO> getConsentForCurrentUser(@PathVariable long courseId) {
        return ResponseEntity.ok(scienceCourseService.getConsentForCurrentUser(courseId));
    }

    /**
     * DELETE science/courses/{courseId}/data : Deletes the current user's science interaction data for a course.
     *
     * @param courseId the id of the course
     * @return the ResponseEntity with status 200 (OK)
     */
    @DeleteMapping("science/courses/{courseId}/data")
    @EnforceAtLeastStudent
    @Operation(summary = "Delete your science data of a course", description = "Deletes the logged interactions. The consent and its history are kept.")
    @ApiResponse(responseCode = "200", description = "The data was deleted. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least a student in the course and never decided for it, or the Science feature toggle is disabled.", content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    public ResponseEntity<Void> deleteScienceDataForCurrentUser(@PathVariable long courseId) {
        scienceCourseService.deleteScienceDataForCurrentUser(courseId);
        return ResponseEntity.ok().build();
    }
}
