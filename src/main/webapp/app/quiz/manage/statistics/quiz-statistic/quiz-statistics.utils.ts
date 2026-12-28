import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { round } from 'app/foundation/util/utils';

/**
 * calculate the maximal  possible Score for the quiz
 * @param quizExercise the exercise the score should be computed
 * @return (int): sum over the Scores of all questions
 */
export function calculateMaxScore(quizExercise: Pick<QuizExercise, 'maxPoints'> & { quizQuestions?: { points?: number }[] }) {
    let result = 0;

    if (quizExercise.quizQuestions) {
        quizExercise.quizQuestions.forEach(function (question) {
            result = result + question.points!;
        });
    } else {
        result = quizExercise.maxPoints!;
    }
    return result;
}

/**
 * Returns the value as a percentage of the participants, rounded to one decimal, or 0 without participants.
 */
export function percentageOfParticipants(value: number, participants: number): number {
    return participants ? round((value / participants) * 100, 1) : 0;
}

/**
 * Formats the value together with its percentage of the participants, for example "53 (82.8%)".
 */
export function formatParticipantShare(value: number, participants: number): string {
    return `${value} (${percentageOfParticipants(value, participants)}%)`;
}
