package de.tum.cit.aet.artemis.assessment.dto;

import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.BonusStrategy;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;

/** The values of a grading scale with the title and the points of the course or exam it belongs to. The grade steps are read separately. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record GradingScaleRowDTO(long id, @Nullable GradeType gradeType, @Nullable BonusStrategy bonusStrategy, @Nullable String plagiarismGrade,
        @Nullable String noParticipationGrade, @Nullable Integer presentationsNumber, @Nullable Double presentationsWeight, @Nullable Long courseId, @Nullable String courseTitle,
        @Nullable Integer courseMaxPoints, @Nullable String examTitle, @Nullable Integer examMaxPoints) {

    /**
     * Builds the grading scale without its bonus sources, which the list of grading scales does not show.
     *
     * @param gradeSteps the grade steps of this scale
     * @return the grading scale
     */
    public GradingScaleDTO toGradingScale(Set<GradeStepDTO> gradeSteps) {
        String title = courseId != null ? courseTitle : examTitle;
        Integer maxPoints = courseId != null ? Objects.requireNonNullElse(courseMaxPoints, 0) : examMaxPoints;
        var steps = new GradeStepsDTO(title, gradeType, gradeSteps, maxPoints, plagiarismGrade, noParticipationGrade, presentationsNumber, presentationsWeight);
        return new GradingScaleDTO(id, steps, bonusStrategy, Set.of());
    }
}
