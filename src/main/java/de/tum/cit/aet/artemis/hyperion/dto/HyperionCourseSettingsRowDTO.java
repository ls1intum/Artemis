package de.tum.cit.aet.artemis.hyperion.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;

/** Generation settings and the three course switches displayed in Smart Quizzes. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record HyperionCourseSettingsRowDTO(HyperionCourseSettings settings, boolean onlyReviewedQuestions, boolean studentPracticeEnabled,
        boolean openStudentPracticeWhenComplete) {
}
