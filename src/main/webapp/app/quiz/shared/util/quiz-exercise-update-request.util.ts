import { convertDateFromClient } from 'app/foundation/util/date.utils';
import { QuizExercise, QuizMode } from 'app/quiz/shared/entities/quiz-exercise.model';
import { toCategoryStrings, toCompetencyLinks } from 'app/quiz/shared/util/quiz-exercise-creation-request.util';
import { toQuizQuestionRequest } from 'app/quiz/shared/util/quiz-question-request.util';
import { UpdateQuizExercise } from 'app/openapi/model/update-quiz-exercise';

export function toUpdateQuizExercise(quizExercise: QuizExercise): UpdateQuizExercise {
    return {
        type: 'update',
        title: quizExercise.title,
        channelName: quizExercise.channelName,
        categories: toCategoryStrings(quizExercise.categories),
        competencyLinks: toCompetencyLinks(quizExercise.competencyLinks) ?? [],
        difficulty: quizExercise.difficulty,
        duration: quizExercise.duration,
        randomizeQuestionOrder: quizExercise.randomizeQuestionOrder,
        quizMode: quizExercise.quizMode,
        // The editor may still hold a start time from before the mode changed. The server would check it, although only a joint start has one.
        // Without a joint start or batches, a saved start time does not apply any more either.
        quizBatches: quizExercise.quizBatches
            ?.filter((batch) => quizExercise.quizMode === QuizMode.SYNCHRONIZED || (quizExercise.quizMode === QuizMode.BATCHED && batch.id !== undefined))
            .map((batch) => ({ id: batch.id, startTime: convertDateFromClient(batch.startTime), password: batch.password })),
        releaseDate: convertDateFromClient(quizExercise.releaseDate),
        startDate: convertDateFromClient(quizExercise.startDate),
        // The server calculates the due date of a joint start. The editor may still hold one from before the mode changed.
        dueDate: quizExercise.quizMode === QuizMode.SYNCHRONIZED ? undefined : convertDateFromClient(quizExercise.dueDate),
        includedInOverallScore: quizExercise.includedInOverallScore,
        // Saved parts keep their ids; parts added in the editor are referenced by their client-side temporary ids.
        quizQuestions: quizExercise.quizQuestions?.map((question) => toQuizQuestionRequest(question, (part) => part.id)),
    };
}
