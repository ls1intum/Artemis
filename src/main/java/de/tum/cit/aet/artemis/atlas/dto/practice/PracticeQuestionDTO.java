package de.tum.cit.aet.artemis.atlas.dto.practice;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeQuestionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, String title, String text, @Nullable String hint, @Nullable String explanation,
        Double points, @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = "multiple-choice") String type, List<PracticeAnswerOptionDTO> answerOptions,
        Boolean singleChoice) {
}
