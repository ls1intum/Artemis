package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.profile.CourseLearnerProfile;

/** Raw preferences used to order and repeat learning objects. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningPreferencesDTO(int aimForGradeOrBonus, int timeInvestment, int repetitionIntensity) {

    /** The preferences of a user who has no profile for the course. */
    public static final LearningPreferencesDTO DEFAULT = new LearningPreferencesDTO(CourseLearnerProfile.DEFAULT_PROFILE_VALUE, CourseLearnerProfile.DEFAULT_PROFILE_VALUE,
            CourseLearnerProfile.DEFAULT_PROFILE_VALUE);
}
