package de.tum.cit.aet.artemis.hyperion.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;

/**
 * The stored values of a pool question from which its {@link QuizQuestionPoolItemDTO} is built, as the repository reads them.
 *
 * @param id             the id of the pool item
 * @param lectureUnitId  the lecture unit the question was generated from
 * @param language       the language of the question
 * @param questionType   the type of the question
 * @param difficulty     the difficulty band of the question
 * @param reviewState    whether an instructor excluded the question
 * @param testedLines    the IDs of the lines the question tests, such as {@code p4.2}
 * @param question       the question
 * @param generatorModel the model that generated the question
 * @param judgeModel     the model that judged the question
 * @param updatedAt      when the item last changed
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionPoolItemRowDTO(Long id, Long lectureUnitId, QuizQuestionGenerationLanguage language, QuizQuestionGenerationType questionType,
        QuizQuestionDifficulty difficulty, QuizQuestionReviewState reviewState, @Nullable List<String> testedLines, @Nullable GeneratedQuizQuestionDTO question,
        @Nullable String generatorModel, @Nullable String judgeModel, ZonedDateTime updatedAt) {

    /**
     * Reads the values from an item that is loaded anyway, because it was changed or drawn.
     *
     * @param item the item
     * @return its values
     */
    public static QuizQuestionPoolItemRowDTO of(QuizQuestionPoolItem item) {
        return new QuizQuestionPoolItemRowDTO(item.getId(), item.getLectureUnitId(), item.getLanguage(), item.getQuestionType(), item.getDifficulty(), item.getReviewState(),
                item.getTestedLines(), item.getQuestion(), item.getGeneratorModel(), item.getJudgeModel(), item.getUpdatedAt());
    }
}
