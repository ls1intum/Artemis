import { GeneratedQuestionType } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.types';
import { PoolDifficulty } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

/**
 * The translation key of a question type, the one the AI generation dialog of the quiz editor uses, so that both Hyperion screens name types
 * alike.
 *
 * @param type the question type
 */
export function questionTypeLabelKey(type: GeneratedQuestionType): string {
    return `artemisApp.quizExercise.aiGeneration.types.${type}`;
}

/**
 * The translation key of a difficulty, the one the AI generation dialog of the quiz editor uses, so that both Hyperion screens name
 * difficulties alike.
 *
 * @param difficulty the difficulty
 */
export function difficultyLabelKey(difficulty: PoolDifficulty): string {
    return `artemisApp.quizExercise.aiGeneration.configuration.difficultyLevels.${difficulty.toLowerCase()}`;
}
