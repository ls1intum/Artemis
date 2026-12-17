package de.tum.cit.aet.artemis.core.web.admin;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.dto.health.SystemHealthOverviewDTO;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.health.SystemHealthService;

/**
 * REST controller for the health page of the administration, which shows the status of Artemis and every service it depends on.
 */
@Profile(PROFILE_CORE)
@EnforceAdmin
@Lazy
@FeatureUsage(UserFeature.MONITORING)
@RestController
@RequestMapping("api/core/admin/")
public class AdminHealthResource {

    private final SystemHealthService systemHealthService;

    public AdminHealthResource(SystemHealthService systemHealthService) {
        this.systemHealthService = systemHealthService;
    }

    /**
     * {@code GET /health} : checks every service now and returns the result with the history of the last 30 minutes.
     * <p>
     * The services are checked on every call, so the response must not be cached by the browser or by a proxy.
     *
     * @return the overview of all services, grouped
     */
    @GetMapping("health")
    public ResponseEntity<SystemHealthOverviewDTO> getHealth() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(systemHealthService.getOverview(true));
    }
}
