package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.profile.CourseLearnerProfile;

/** Raw preferences used to order and repeat learning objects. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LearningPreferencesDTO(int aimForGradeOrBonus, int timeInvestment, int repetitionIntensity) {

    public static LearningPreferencesDTO of(CourseLearnerProfile profile) {
        return new LearningPreferencesDTO(profile.getAimForGradeOrBonus(), profile.getTimeInvestment(), profile.getRepetitionIntensity());
    }
}
