package de.tum.cit.aet.artemis.assessment.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.GradeType;

/**
 * The own values of a grading scale that are shown together with its grade steps.
 *
 * @param id                   the id of the grading scale
 * @param gradeType            whether the scale gives grades or bonus points
 * @param plagiarismGrade      the special grade for plagiarism, or null for the default one
 * @param noParticipationGrade the special grade without a participation, or null for the default one
 * @param presentationsNumber  the number of graded presentations, or null if there are none
 * @param presentationsWeight  the weight of the graded presentations in percent, or null if there are none
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record GradingScaleSettingsDTO(long id, GradeType gradeType, @Nullable String plagiarismGrade, @Nullable String noParticipationGrade, @Nullable Integer presentationsNumber,
        @Nullable Double presentationsWeight) {
}
