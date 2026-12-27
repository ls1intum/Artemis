import multipleChoiceQuizTemplate from '../../../fixtures/exercise/quiz/multiple_choice/template.json';
import shortAnswerQuizTemplate from '../../../fixtures/exercise/quiz/short_answer/template.json';
import { admin, studentOne } from '../../../support/users';
import { test } from '../../../support/fixtures';
import { ExerciseType } from '../../../support/constants';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { SEED_COURSES } from '../../../support/seedData';

const course = { id: SEED_COURSES.quizAssessment.id } as any;

test.describe('Quiz Exercise Assessment', { tag: '@fast' }, () => {
    const quizzes: QuizExercise[] = [];

    test.afterEach('Delete the quizzes', ({ cleanup }) => quizzes.splice(0).forEach((quiz) => cleanup.deleteExercise(ExerciseType.QUIZ, quiz.id)));

    test('Assesses the submissions of a multiple choice and a short answer quiz automatically', async ({ login, page, exerciseAPIRequests, exerciseResult }) => {
        // The duration of the quizzes and the evaluation after it do not fit into the time of a fast test on a busy runner.
        test.slow();
        // Both quizzes run at the same time, so the test waits only once for the end.
        await login(admin);
        for (const quizQuestions of [[multipleChoiceQuizTemplate], [shortAnswerQuizTemplate]]) {
            const quiz = await exerciseAPIRequests.createQuizExercise({ body: { course }, quizQuestions, duration: 10 });
            quizzes.push(quiz);
            await exerciseAPIRequests.setQuizVisible(quiz.id!);
            await exerciseAPIRequests.startQuizNow(quiz.id!);
        }
        const [multipleChoiceQuiz, shortAnswerQuiz] = quizzes;

        await login(studentOne);
        await exerciseAPIRequests.startExerciseParticipation(multipleChoiceQuiz.id!);
        await exerciseAPIRequests.createMultipleChoiceSubmission(multipleChoiceQuiz, [0, 2]);
        await exerciseAPIRequests.startExerciseParticipation(shortAnswerQuiz.id!);
        await exerciseAPIRequests.createShortAnswerSubmission(shortAnswerQuiz, ['give', 'let', 'run', 'desert']);

        await page.goto(`/courses/${course.id}/exercises/${multipleChoiceQuiz.id}`);
        await exerciseResult.shouldShowScore(50);
        await page.goto(`/courses/${course.id}/exercises/${shortAnswerQuiz.id}`);
        await exerciseResult.shouldShowScore(66.7);
    });
});
