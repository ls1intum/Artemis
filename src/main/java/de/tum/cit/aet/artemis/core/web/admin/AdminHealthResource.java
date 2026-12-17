package de.tum.cit.aet.artemis.core.web.admin;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
     * {@code GET /health} : returns the status of every service with the history of the last 30 minutes.
     * <p>
     * Without {@code live}, the result of the latest check is returned at once together with its age, and the services are checked now only if there is no such result.
     * With {@code live=true}, every service is checked now, which takes as long as the slowest service needs to answer. The response must not be cached by the browser or by a
     * proxy in either case.
     *
     * @param live whether to check every service now instead of returning the latest check
     * @return the overview of all services, grouped
     */
    @GetMapping("health")
    public ResponseEntity<SystemHealthOverviewDTO> getHealth(@RequestParam(defaultValue = "false") boolean live) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(systemHealthService.getOverview(live));
    }
}
