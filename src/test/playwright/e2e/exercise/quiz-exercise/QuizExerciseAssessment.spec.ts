import multipleChoiceQuizTemplate from '../../../fixtures/exercise/quiz/multiple_choice/template.json';
import shortAnswerQuizTemplate from '../../../fixtures/exercise/quiz/short_answer/template.json';
import { admin, studentOne } from '../../../support/users';
import { test } from '../../../support/fixtures';
import { ExerciseType } from '../../../support/constants';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { SEED_COURSES } from '../../../support/seedData';
import { asAdmin } from '../../../support/utils';
import { ExerciseAPIRequests } from '../../../support/requests/ExerciseAPIRequests';

const course = { id: SEED_COURSES.quizAssessment.id } as any;

test.describe('Quiz Exercise Assessment', { tag: '@fast' }, () => {
    const quizzes: QuizExercise[] = [];

    test.afterEach('Delete the quizzes', ({ cleanup }) => quizzes.splice(0).forEach((quiz) => cleanup.deleteExercise(ExerciseType.QUIZ, quiz.id)));

    test('Assesses the submissions of a multiple choice and a short answer quiz automatically', async ({ browser, login, page, exerciseAPIRequests, exerciseResult }) => {
        // The duration of the quizzes and the evaluation after it do not fit into the time of a fast test on a busy runner.
        test.slow();
        await login(admin);
        for (const quizQuestions of [[multipleChoiceQuizTemplate], [shortAnswerQuizTemplate]]) {
            const quiz = await exerciseAPIRequests.createQuizExercise({ body: { course }, quizQuestions, duration: 10 });
            quizzes.push(quiz);
            await exerciseAPIRequests.setQuizVisible(quiz.id!);
        }
        const [multipleChoiceQuiz, shortAnswerQuiz] = quizzes;
        await login(studentOne);

        // Both quizzes run at the same time, so the test waits only once for the end. The student is already logged in and has ten seconds to submit.
        await asAdmin(browser, async (_examAPIRequests, adminPage) => {
            const adminExerciseAPIRequests = new ExerciseAPIRequests(adminPage);
            await adminExerciseAPIRequests.startQuizNow(multipleChoiceQuiz.id!);
            await adminExerciseAPIRequests.startQuizNow(shortAnswerQuiz.id!);
        });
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
