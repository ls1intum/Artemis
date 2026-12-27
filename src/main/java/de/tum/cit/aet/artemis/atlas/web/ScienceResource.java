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
    public ResponseEntity<Void> deleteScienceDataForCurrentUser(@PathVariable long courseId) {
        scienceCourseService.deleteScienceDataForCurrentUser(courseId);
        return ResponseEntity.ok().build();
    }
}
