package de.tum.cit.aet.artemis.videosource.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.videosource.domain.GocastBindingConnectionStatus;
import de.tum.cit.aet.artemis.videosource.dto.GocastApprovalStartDTO;
import de.tum.cit.aet.artemis.videosource.dto.GocastBindingDTO;
import de.tum.cit.aet.artemis.videosource.service.GocastBindingService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Lazy
@Profile(PROFILE_CORE)
@FeatureUsage(UserFeature.LECTURE_AUTHORING)
@RestController
@RequestMapping("api/videosource/courses/{courseId}/")
public class GocastIntegrationResource {

    private final Optional<GocastBindingService> bindingService;

    public GocastIntegrationResource(Optional<GocastBindingService> bindingService) {
        this.bindingService = bindingService;
    }

    /**
     * POST binding/refresh : checks the connection of the course with TUM.Live and returns its current state. It is a POST because it stores what TUM.Live
     * reports: the current course name and whether the permission was revoked.
     *
     * @param courseId the id of the course
     * @return the current state of the connection
     */
    @PostMapping("binding/refresh")
    @UsageInteraction(FeatureInteraction.VIEW)
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<GocastBindingDTO> refreshBinding(@PathVariable long courseId) {
        return ResponseEntity.ok(bindingService.map(service -> service.getBinding(courseId))
                .orElseGet(() -> new GocastBindingDTO(false, GocastBindingConnectionStatus.UNLINKED, null, null, null, null, null, false)));
    }

    @PostMapping("binding/approval")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<GocastApprovalStartDTO> startApproval(@PathVariable long courseId) {
        return ResponseEntity.ok(requiredService().startApproval(courseId));
    }

    @DeleteMapping("binding")
    @EnforceAtLeastInstructorInCourse
    @ApiResponse(responseCode = "204", description = "The course was disconnected.")
    public ResponseEntity<Void> unlink(@PathVariable long courseId) {
        requiredService().unlink(courseId);
        return ResponseEntity.noContent().build();
    }

    private GocastBindingService requiredService() {
        return bindingService.orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "TUM.Live course connection is not configured"));
    }
}
