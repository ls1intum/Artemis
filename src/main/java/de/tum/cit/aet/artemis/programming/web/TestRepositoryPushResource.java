package de.tum.cit.aet.artemis.programming.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO;
import de.tum.cit.aet.artemis.programming.service.TestRepositoryPushService;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.PROGRAMMING_REPOSITORY_HISTORY)
@RestController
@RequestMapping("api/programming/")
public class TestRepositoryPushResource {

    private final TestRepositoryPushService history;

    public TestRepositoryPushResource(TestRepositoryPushService history) {
        this.history = history;
    }

    /**
     * Retrieves the most recent changes to an exercise's tests repository with the solution and template builds they triggered.
     *
     * @param exerciseId the programming exercise
     * @param beforeId   the last push on the previous page, absent for the newest page
     * @param size       the number of changes to show, between 1 and 50
     * @return the changes and the cursor for the next page, if any
     */
    @GetMapping("programming-exercises/{exerciseId}/test-repository-pushes")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<TestRepositoryPushPageDTO> getTestRepositoryPushes(@PathVariable long exerciseId, @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "20") int size) {
        if (size < 1 || size > 50 || (beforeId != null && beforeId <= 0)) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(history.history(exerciseId, beforeId, size));
    }
}
