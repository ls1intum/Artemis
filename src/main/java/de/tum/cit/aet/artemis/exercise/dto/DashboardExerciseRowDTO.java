package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;

/** Exercise columns used by the multi-course dashboard, including the fields visible only to staff. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DashboardExerciseRowDTO(long courseId, ExerciseForCourseOverviewDTO details, @Nullable ZonedDateTime solutionDate, @Nullable String gradingInstructions,
        @Nullable String exampleSolution, @Nullable String solutionModel, @Nullable String solutionExplanation, @Nullable Boolean allowOnlineIde,
        @Nullable ProgrammingLanguage programmingLanguage, @Nullable Boolean showTestNames, @Nullable Integer maxPenalty) {

    /**
     * JPQL constructor for a page that shows neither grading instructions nor example solutions.
     */
    public DashboardExerciseRowDTO(long courseId, ExerciseForCourseOverviewDTO details, @Nullable Boolean allowOnlineIde, @Nullable ProgrammingLanguage programmingLanguage,
            @Nullable Boolean showTestNames, @Nullable Integer maxPenalty) {
        this(courseId, details, null, null, null, null, null, allowOnlineIde, programmingLanguage, showTestNames, maxPenalty);
    }
}
