package de.tum.cit.aet.artemis.atlas.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO representing the competency progress of the whole course.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseCompetencyProgressDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long competencyId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long numberOfStudents, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long numberOfMasteredStudents,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double averageStudentScore) {
}
