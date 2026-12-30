package de.tum.cit.aet.artemis.atlas.web;

import static de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile.MAX_PROFILE_VALUE;
import static de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile.MIN_PROFILE_VALUE;

import java.util.Locale;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile;
import de.tum.cit.aet.artemis.atlas.dto.LearnerProfileDTO;
import de.tum.cit.aet.artemis.atlas.repository.LearnerProfileRepository;
import de.tum.cit.aet.artemis.atlas.service.profile.LearnerProfileService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Conditional(AtlasEnabled.class)
@Lazy
@FeatureUsage(UserFeature.LEARNER_PROFILE)
@RestController
@RequestMapping("api/atlas/")
public class LearnerProfileResource {

    private static final Logger log = LoggerFactory.getLogger(LearnerProfileResource.class);

    private final UserRepository userRepository;

    private final LearnerProfileRepository learnerProfileRepository;

    private final LearnerProfileService learnerProfileService;

    public LearnerProfileResource(UserRepository userRepository, LearnerProfileRepository learnerProfileRepository, LearnerProfileService learnerProfileService) {
        this.userRepository = userRepository;
        this.learnerProfileRepository = learnerProfileRepository;
        this.learnerProfileService = learnerProfileService;
    }

    /**
     * Validates that fields are within {@link LearnerProfile#MIN_PROFILE_VALUE} and {@link LearnerProfile#MAX_PROFILE_VALUE}.
     *
     * @param value     Value of the field
     * @param fieldName Field name
     */
    private void validateProfileField(int value, String fieldName) {
        if (value < MIN_PROFILE_VALUE || value > MAX_PROFILE_VALUE) {
            String message = "%s (%d) is outside valid bounds [%d, %d]".formatted(fieldName, value, MIN_PROFILE_VALUE, MAX_PROFILE_VALUE);
            throw new BadRequestAlertException(message, LearnerProfile.ENTITY_NAME, fieldName.toLowerCase(Locale.ROOT) + "OutOfBounds", true);
        }
    }

    /**
     * GET learner-profile : get the {@link LearnerProfile} of the current user if it exists, otherwise create a new profile.
     *
     * @return A ResponseEntity with a status matching the validity of the request containing the profile.
     */
    @GetMapping("learner-profile")
    @EnforceAtLeastStudent
    @Operation(summary = "Get your learner profile", description = "Creates the profile if the caller has none yet.")
    @ApiResponse(responseCode = "200", description = "The learner profile")
    public ResponseEntity<LearnerProfileDTO> getOrCreateLearnerProfile() {
        User user = userRepository.getUser();
        log.debug("REST request to get or create LearnerProfile of user {}", user.getLogin());

        return ResponseEntity.ok(LearnerProfileDTO.of(learnerProfileService.getOrCreateLearnerProfile(user)));
    }

    /**
     * PUT learner-profile : update fields in the current user's {@link LearnerProfile}.
     *
     * @param learnerProfileDTO {@link LearnerProfileDTO} object from the request body.
     * @return A ResponseEntity with a status matching the validity of the request containing the updated profile.
     */
    @PutMapping(value = "learner-profile")
    @EnforceAtLeastStudent
    @Operation(summary = "Update your feedback preferences", description = """
            Stores feedbackDetail and feedbackFormality and marks the preferences as set up. id and \
            hasSetupFeedbackPreferences are not read.""")
    @ApiResponse(responseCode = "200", description = "The updated learner profile")
    @ApiResponse(responseCode = "400", description = "A preference is not between 1 and 3.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The caller has no learner profile yet.", content = @Content)
    public ResponseEntity<LearnerProfileDTO> updateLearnerProfile(@Valid @RequestBody LearnerProfileDTO learnerProfileDTO) {
        User user = userRepository.getUser();
        log.debug("REST request to update LearnerProfile of user {}", user.getLogin());

        LearnerProfile updateProfile = learnerProfileRepository.findByUserElseThrow(user);

        validateProfileField(learnerProfileDTO.feedbackDetail(), "FeedbackDetail");
        validateProfileField(learnerProfileDTO.feedbackFormality(), "FeedbackFormality");

        updateProfile.setFeedbackDetail(learnerProfileDTO.feedbackDetail());
        updateProfile.setFeedbackFormality(learnerProfileDTO.feedbackFormality());

        // Set the flag to true when the user updates their preferences
        updateProfile.setHasSetupFeedbackPreferences(true);

        LearnerProfile result = learnerProfileRepository.save(updateProfile);
        return ResponseEntity.ok(LearnerProfileDTO.of(result));
    }
}
