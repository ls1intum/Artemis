package de.tum.cit.aet.artemis.exam.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/** A practice exam group with the exercise references needed to open its published examples. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeExamSolutionGroupDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Nullable String title,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<PracticeExamSolutionExerciseDTO> exercises) {

    /** Programming solutions use a repository download instead of the inline example viewer. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record PracticeExamSolutionExerciseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Nullable String title,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean programming) {
    }

    /** One row of the ordered solution index. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record PracticeExamSolutionRowDTO(long groupId, @Nullable String groupTitle, long exerciseId, @Nullable String exerciseTitle, boolean programming) {
    }
}
