import { PoolDifficulty } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

/**
 * The translation key of a difficulty, the one the AI generation dialog of the quiz editor uses, so that both Hyperion screens name
 * difficulties alike.
 *
 * @param difficulty the difficulty
 */
export function difficultyLabelKey(difficulty: PoolDifficulty): string {
    return `artemisApp.quizExercise.aiGeneration.configuration.difficultyLevels.${difficulty.toLowerCase()}`;
}
