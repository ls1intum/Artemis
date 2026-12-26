package de.tum.cit.aet.artemis.atlas.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;

import jakarta.validation.constraints.NotBlank;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyGraphNodeDTO(@NotBlank String id, String label, ZonedDateTime softDueDate, Double value, CompetencyNodeValueType valueType) implements Serializable {

    public enum CompetencyNodeValueType {
        MASTERY_PROGRESS, AVERAGE_MASTERY_PROGRESS,
    }

    /** Instructor graphs display a course-wide average in the range from zero to one. */
    public CompetencyGraphNodeDTO(long id, String label, ZonedDateTime softDueDate, double average) {
        this(Long.toString(id), label, softDueDate, average, CompetencyNodeValueType.AVERAGE_MASTERY_PROGRESS);
    }

    /** Student graphs display the whole percentage reached towards the mastery threshold. */
    public CompetencyGraphNodeDTO(long id, String label, ZonedDateTime softDueDate, int masteryThreshold, @Nullable Double progress, @Nullable Double confidence) {
        this(Long.toString(id), label, softDueDate, Math.floor(CompetencyProgressService.calculateMasteryProgress(progress, confidence, masteryThreshold) * 100),
                CompetencyNodeValueType.MASTERY_PROGRESS);
    }
}
