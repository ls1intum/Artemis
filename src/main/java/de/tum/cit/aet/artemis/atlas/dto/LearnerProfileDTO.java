package de.tum.cit.aet.artemis.atlas.dto;

import static de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile.DEFAULT_PROFILE_VALUE;
import static de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile.MAX_PROFILE_VALUE;
import static de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile.MIN_PROFILE_VALUE;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearnerProfileDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Min(MIN_PROFILE_VALUE) @Max(MAX_PROFILE_VALUE) int feedbackDetail,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Min(MIN_PROFILE_VALUE) @Max(MAX_PROFILE_VALUE) int feedbackFormality, boolean hasSetupFeedbackPreferences) {

    /** The preferences of a user who has no learner profile. There is no profile to refer to, so the id is 0. */
    public static final LearnerProfileDTO DEFAULT = new LearnerProfileDTO(0, DEFAULT_PROFILE_VALUE, DEFAULT_PROFILE_VALUE, false);

    /**
     * Creates LearnerProfileDTO from given LearnerProfile.
     *
     * @param learnerProfile The given LearnerProfile
     * @return LearnerProfile DTO for transfer
     */
    public static LearnerProfileDTO of(LearnerProfile learnerProfile) {
        if (learnerProfile == null || learnerProfile.getId() == null) {
            return null;
        }
        return new LearnerProfileDTO(learnerProfile.getId(), clamp(learnerProfile.getFeedbackDetail()), clamp(learnerProfile.getFeedbackFormality()),
                learnerProfile.hasSetupFeedbackPreferences());
    }

    /**
     * Creates a copy of this profile with a course-level default for a field the student has not explicitly set.
     * <p>
     * A student who has never opened the feedback preferences page still has {@code feedbackDetail}/
     * {@code feedbackFormality} - both sit at {@code LearnerProfile.DEFAULT_PROFILE_VALUE} - so
     * {@link #hasSetupFeedbackPreferences()} is what actually tells an explicit choice from that untouched default. Only
     * when it is {@code false} does a course default (if the instructor set one) take over; a student who has set
     * their own preference always keeps it, regardless of what the course requests.
     *
     * @param courseDefaultFeedbackDetail    the course's default feedback detail, or a non-positive value for "not set"
     * @param courseDefaultFeedbackFormality the course's default feedback formality, or a non-positive value for "not set"
     * @return the resulting DTO
     */
    public LearnerProfileDTO withCourseDefaults(int courseDefaultFeedbackDetail, int courseDefaultFeedbackFormality) {
        if (hasSetupFeedbackPreferences) {
            return this;
        }
        return new LearnerProfileDTO(id, courseDefaultFeedbackDetail > 0 ? clamp(courseDefaultFeedbackDetail) : feedbackDetail,
                courseDefaultFeedbackFormality > 0 ? clamp(courseDefaultFeedbackFormality) : feedbackFormality, false);
    }

    /**
     * Moves a stored value outside of the allowed range to the nearest limit.
     *
     * @return a copy with both preferences between {@link LearnerProfile#MIN_PROFILE_VALUE} and {@link LearnerProfile#MAX_PROFILE_VALUE}
     */
    public LearnerProfileDTO withValuesInRange() {
        return new LearnerProfileDTO(id, clamp(feedbackDetail), clamp(feedbackFormality), hasSetupFeedbackPreferences);
    }

    /**
     * Creates a {@link LearnerProfileDTO} from the course-level defaults alone, for a student without a learner profile,
     * as when Atlas is disabled. There is no profile to refer to, so the id is 0; Athena does not read it.
     *
     * @param courseDefaultFeedbackDetail    the course's default feedback detail, or a non-positive value for "not set"
     * @param courseDefaultFeedbackFormality the course's default feedback formality, or a non-positive value for "not set"
     * @return the resulting DTO, or null if the course sets neither default
     */
    public static LearnerProfileDTO ofCourseDefaults(int courseDefaultFeedbackDetail, int courseDefaultFeedbackFormality) {
        if (courseDefaultFeedbackDetail <= 0 && courseDefaultFeedbackFormality <= 0) {
            return null;
        }
        int feedbackDetail = courseDefaultFeedbackDetail > 0 ? clamp(courseDefaultFeedbackDetail) : DEFAULT_PROFILE_VALUE;
        int feedbackFormality = courseDefaultFeedbackFormality > 0 ? clamp(courseDefaultFeedbackFormality) : DEFAULT_PROFILE_VALUE;
        return new LearnerProfileDTO(0, feedbackDetail, feedbackFormality, false);
    }

    /**
     * Clamps the given value to be within the range of {@link LearnerProfile#MIN_PROFILE_VALUE} and {@link LearnerProfile#MAX_PROFILE_VALUE}.
     *
     * @param value The value to clamp
     * @return The clamped value
     */
    private static int clamp(int value) {
        return Math.max(MIN_PROFILE_VALUE, Math.min(MAX_PROFILE_VALUE, value));
    }
}
