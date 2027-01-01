package de.tum.cit.aet.artemis.assessment.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What decides how much of the assessment of an example submission a tutor may see.
 *
 * @param exerciseId      the id of the exercise the example belongs to
 * @param usedForTutorial whether tutors have to assess the example themselves, null if that was never decided
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExampleSubmissionInfoDTO(long exerciseId, @Nullable Boolean usedForTutorial) {

    public boolean isUsedForTutorial() {
        return Boolean.TRUE.equals(usedForTutorial);
    }
}
