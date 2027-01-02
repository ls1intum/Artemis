package de.tum.cit.aet.artemis.hyperion.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;

/**
 * The stored values of a pool question from which its {@link QuizQuestionPoolItemDTO} is built, as the repository reads them.
 *
 * @param id              the id of the pool item
 * @param lectureUnitId   the lecture unit the question was generated from
 * @param language        the language of the question
 * @param questionType    the type of the question
 * @param difficulty      the difficulty band of the question
 * @param reviewState     whether an instructor excluded the question
 * @param testedLines     the IDs of the lines the question tests, such as {@code p4.2}
 * @param question        the question
 * @param generatorModel  the model that generated the question
 * @param judgeModel      the model that judged the question
 * @param updatedAt       when the item last changed
 * @param reviewedAt      time of the last review
 * @param editedAt        time of the last edit
 * @param materialChanged whether the source has changed
 * @param version         version for reviewing and editing
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolItemRowDTO(Long id, Long lectureUnitId, QuizQuestionGenerationLanguage language, QuizQuestionGenerationType questionType,
        QuizQuestionDifficulty difficulty, QuizQuestionReviewState reviewState, @Nullable List<String> testedLines, @Nullable GeneratedQuizQuestionDTO question,
        @Nullable String generatorModel, @Nullable String judgeModel, ZonedDateTime updatedAt, @Nullable ZonedDateTime reviewedAt, @Nullable ZonedDateTime editedAt,
        boolean materialChanged, Long version) {
}
