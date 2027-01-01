package de.tum.cit.aet.artemis.atlas.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.atlas.AbstractAtlasIntegrationTest;
import de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile;
import de.tum.cit.aet.artemis.atlas.dto.LearnerProfileDTO;
import de.tum.cit.aet.artemis.atlas.repository.LearnerProfileRepository;
import de.tum.cit.aet.artemis.atlas.service.profile.LearnerProfileService;

class LearnerProfileResourceTest extends AbstractAtlasIntegrationTest {

    private static final String TEST_PREFIX = "learnerprofileresource";

    @Autowired
    private LearnerProfileRepository learnerProfileRepository;

    @Autowired
    private UserUtilService userUtilService;

    private User testUser;

    private LearnerProfile testProfile;

    @BeforeEach
    void setup() {
        // Create and save the user
        testUser = userUtilService.createAndSaveUser(TEST_PREFIX + "student1");

        // The profile holds the key to the account, so it is saved on its own. The account survives between test
        // methods and may only ever have one profile, so an existing one is reset rather than replaced.
        testProfile = learnerProfileRepository.findByUser(testUser).orElseGet(LearnerProfile::new);
        testProfile.setUser(testUser);
        testProfile.setFeedbackDetail(1);
        testProfile.setFeedbackFormality(1);
        testProfile.setHasSetupFeedbackPreferences(true);
        testProfile = learnerProfileRepository.save(testProfile);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetLearnerProfile_Success() throws Exception {
        LearnerProfileDTO response = request.get("/api/atlas/learner-profile", HttpStatus.OK, LearnerProfileDTO.class);

        assertThat(response).isNotNull();
        assertThat(response.id()).isEqualTo(testProfile.getId());
        assertThat(response.feedbackDetail()).isEqualTo(1);
        assertThat(response.feedbackFormality()).isEqualTo(1);
        assertThat(response.hasSetupFeedbackPreferences()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetLearnerProfile_ProfileNotFound_ReturnsDefaultsWithoutStoring() throws Exception {
        // Delete the profile to simulate a user without a profile
        learnerProfileRepository.delete(testProfile);

        LearnerProfileDTO response = request.get("/api/atlas/learner-profile", HttpStatus.OK, LearnerProfileDTO.class);
        assertThat(response).isEqualTo(LearnerProfileDTO.DEFAULT);
        assertThat(learnerProfileRepository.findByUser(testUser)).isEmpty();
    }

    @Test
    void testGetOrCreateLearnerProfile_CreatedConcurrently_ReturnsExistingProfile() {
        // A concurrent request created the profile after this one looked for it: the first lookup misses it, later ones read the database
        LearnerProfileRepository racingRepository = mock(LearnerProfileRepository.class, delegatesTo(learnerProfileRepository));
        doAnswer(invocation -> Optional.empty()).doAnswer(delegatesTo(learnerProfileRepository)).when(racingRepository).findByUser(testUser);

        LearnerProfile profile = new LearnerProfileService(racingRepository).getOrCreateLearnerProfile(testUser);

        // The attempt to create a second profile failed on the unique constraint, and the existing profile is returned instead
        verify(racingRepository).save(any(LearnerProfile.class));
        assertThat(profile.getId()).isEqualTo(testProfile.getId());
        assertThat(profile.getFeedbackDetail()).isEqualTo(1);
        assertThat(learnerProfileRepository.findAllByUserIn(Set.of(testUser))).extracting(LearnerProfile::getId).containsExactly(testProfile.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_Success() throws Exception {
        LearnerProfileDTO updateDTO = new LearnerProfileDTO(testProfile.getId(), 1, // feedbackDetail
                1, // feedbackFormality
                true);

        LearnerProfileDTO response = request.putWithResponseBody("/api/atlas/learner-profile", updateDTO, LearnerProfileDTO.class, HttpStatus.OK);

        assertThat(response).isNotNull();
        assertThat(response.id()).isEqualTo(testProfile.getId());
        assertThat(response.feedbackDetail()).isEqualTo(1);
        assertThat(response.feedbackFormality()).isEqualTo(1);
        assertThat(response.hasSetupFeedbackPreferences()).isTrue();

        // Verify the profile was actually updated in the database
        LearnerProfile updatedProfile = learnerProfileRepository.findByUser(testUser).orElseThrow();
        assertThat(updatedProfile.getFeedbackDetail()).isEqualTo(1);
        assertThat(updatedProfile.getFeedbackFormality()).isEqualTo(1);
        assertThat(updatedProfile.hasSetupFeedbackPreferences()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_AllFieldsAtBoundaries() throws Exception {
        // Test minimum values (all true for booleans)
        LearnerProfileDTO minDTO = new LearnerProfileDTO(testProfile.getId(), 1, // feedbackDetail
                1, // feedbackFormality
                true);

        LearnerProfileDTO minResponse = request.putWithResponseBody("/api/atlas/learner-profile", minDTO, LearnerProfileDTO.class, HttpStatus.OK);
        assertThat(minResponse.feedbackDetail()).isEqualTo(1);
        assertThat(minResponse.feedbackFormality()).isEqualTo(1);
        assertThat(minResponse.hasSetupFeedbackPreferences()).isTrue();

        // Test maximum values (all false for booleans)
        LearnerProfileDTO maxDTO = new LearnerProfileDTO(testProfile.getId(), 3, // feedbackDetail
                3, // feedbackFormality
                false);

        LearnerProfileDTO maxResponse = request.putWithResponseBody("/api/atlas/learner-profile", maxDTO, LearnerProfileDTO.class, HttpStatus.OK);
        assertThat(maxResponse.feedbackDetail()).isEqualTo(3);
        assertThat(maxResponse.feedbackFormality()).isEqualTo(3);
        assertThat(maxResponse.hasSetupFeedbackPreferences()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_ProfileNotFound_CreatesProfile() throws Exception {
        // Delete the profile to simulate a user without a profile
        learnerProfileRepository.delete(testProfile);

        // The GET request returns id 0 for a user without a profile, and the client sends it back
        LearnerProfileDTO updateDTO = new LearnerProfileDTO(0, 1, 3, true);

        LearnerProfileDTO response = request.putWithResponseBody("/api/atlas/learner-profile", updateDTO, LearnerProfileDTO.class, HttpStatus.OK);

        LearnerProfile createdProfile = learnerProfileRepository.findByUser(testUser).orElseThrow();
        assertThat(response).isEqualTo(new LearnerProfileDTO(createdProfile.getId(), 1, 3, true));
        assertThat(LearnerProfileDTO.of(createdProfile)).isEqualTo(response);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_NoChanges() throws Exception {
        // Update with the same values
        LearnerProfileDTO updateDTO = new LearnerProfileDTO(testProfile.getId(), 1, // Same as original
                1, // Same as original
                true);

        LearnerProfileDTO response = request.putWithResponseBody("/api/atlas/learner-profile", updateDTO, LearnerProfileDTO.class, HttpStatus.OK);

        assertThat(response).isNotNull();
        assertThat(response.feedbackDetail()).isEqualTo(1);
        assertThat(response.feedbackFormality()).isEqualTo(1);
        assertThat(response.hasSetupFeedbackPreferences()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_SequentialUpdates() throws Exception {
        // First update
        LearnerProfileDTO firstUpdate = new LearnerProfileDTO(testProfile.getId(), 1, 1, true);

        LearnerProfileDTO firstResponse = request.putWithResponseBody("/api/atlas/learner-profile", firstUpdate, LearnerProfileDTO.class, HttpStatus.OK);
        assertThat(firstResponse.feedbackDetail()).isEqualTo(1);
        assertThat(firstResponse.feedbackFormality()).isEqualTo(1);
        assertThat(firstResponse.hasSetupFeedbackPreferences()).isTrue();

        // Second update
        LearnerProfileDTO secondUpdate = new LearnerProfileDTO(testProfile.getId(), 3, 3, false);

        LearnerProfileDTO secondResponse = request.putWithResponseBody("/api/atlas/learner-profile", secondUpdate, LearnerProfileDTO.class, HttpStatus.OK);
        assertThat(secondResponse.feedbackDetail()).isEqualTo(3);
        assertThat(secondResponse.feedbackFormality()).isEqualTo(3);
        assertThat(secondResponse.hasSetupFeedbackPreferences()).isTrue();

        // Verify final state in database
        LearnerProfile finalProfile = learnerProfileRepository.findByUser(testUser).orElseThrow();
        assertThat(finalProfile.getFeedbackDetail()).isEqualTo(3);
        assertThat(finalProfile.getFeedbackFormality()).isEqualTo(3);
        assertThat(finalProfile.hasSetupFeedbackPreferences()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_FeedbackDetailBelowMinimum_ReturnsBadRequest() throws Exception {
        LearnerProfileDTO updateDTO = new LearnerProfileDTO(testProfile.getId(), 0, // Below minimum (1)
                2, // Valid feedbackFormality
                true);

        request.put("/api/atlas/learner-profile", updateDTO, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_FeedbackDetailAboveMaximum_ReturnsBadRequest() throws Exception {
        LearnerProfileDTO updateDTO = new LearnerProfileDTO(testProfile.getId(), 4, // Above maximum (3)
                2, // Valid feedbackFormality
                true);

        request.put("/api/atlas/learner-profile", updateDTO, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_FeedbackFormalityBelowMinimum_ReturnsBadRequest() throws Exception {
        LearnerProfileDTO updateDTO = new LearnerProfileDTO(testProfile.getId(), 2, // Valid feedbackDetail
                0, // Below minimum (1)
                true);

        request.put("/api/atlas/learner-profile", updateDTO, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_FeedbackFormalityAboveMaximum_ReturnsBadRequest() throws Exception {
        LearnerProfileDTO updateDTO = new LearnerProfileDTO(testProfile.getId(), 2, // Valid feedbackDetail
                4, // Above maximum (3)
                true);

        request.put("/api/atlas/learner-profile", updateDTO, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_BothFieldsOutOfRange_ReturnsBadRequest() throws Exception {
        LearnerProfileDTO updateDTO = new LearnerProfileDTO(testProfile.getId(), 0, // Below minimum (1)
                4, // Above maximum (3)
                true);

        request.put("/api/atlas/learner-profile", updateDTO, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLearnerProfile_ValidBoundaryValues_Success() throws Exception {
        // Test minimum values
        LearnerProfileDTO minDTO = new LearnerProfileDTO(testProfile.getId(), 1, // Minimum value
                1, // Minimum value
                true);

        LearnerProfileDTO minResponse = request.putWithResponseBody("/api/atlas/learner-profile", minDTO, LearnerProfileDTO.class, HttpStatus.OK);
        assertThat(minResponse.feedbackDetail()).isEqualTo(1);
        assertThat(minResponse.feedbackFormality()).isEqualTo(1);

        // Test maximum values
        LearnerProfileDTO maxDTO = new LearnerProfileDTO(testProfile.getId(), 3, // Maximum value
                3, // Maximum value
                false);

        LearnerProfileDTO maxResponse = request.putWithResponseBody("/api/atlas/learner-profile", maxDTO, LearnerProfileDTO.class, HttpStatus.OK);
        assertThat(maxResponse.feedbackDetail()).isEqualTo(3);
        assertThat(maxResponse.feedbackFormality()).isEqualTo(3);
    }
}
