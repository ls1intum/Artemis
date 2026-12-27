import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import multipleChoiceTemplate from '../../../fixtures/exercise/quiz/multiple_choice/template.json';
import { admin } from '../../../support/users';
import { generateUUID, readResponseJson } from '../../../support/utils';
import { showModuleFeatures } from '../../../support/moduleFeatures';
import { test } from '../../../support/fixtures';
import { expect } from '@playwright/test';
import { promises as fs } from 'fs';
import { SEED_COURSES } from '../../../support/seedData';
import dayjs from 'dayjs';
import { expectExerciseFormLayout } from '../../../support/exerciseFormLayoutAssertions';
import { expectInside, expectNoOverlap, forEachViewport, measure } from '../../../support/layout';
import { ExerciseType } from '../../../support/constants';

const course = SEED_COURSES.exerciseManagement;

test.describe('Quiz Exercise Management', { tag: '@fast' }, () => {
    test.describe('Quiz Exercise Creation', () => {
        let createdQuizId: number | undefined;

        test.beforeEach('Open the creation form', async ({ login, quizExerciseCreation }) => {
            createdQuizId = undefined;
            await login(admin, `/course-management/${course.id}/quiz-exercises/new`);
            await quizExerciseCreation.setTitle('Quiz Exercise ' + generateUUID());
        });

        test.afterEach('Delete created quiz', ({ cleanup }) => {
            if (createdQuizId) {
                cleanup.deleteExercise(ExerciseType.QUIZ, createdQuizId);
                createdQuizId = undefined;
            }
        });

        test('Creates a Quiz with Multiple Choice', async ({ page, quizExerciseCreation }) => {
            const title = 'Multiple Choice Quiz';
            await quizExerciseCreation.addMultipleChoiceQuestion(title);
            const quizResponse = await quizExerciseCreation.saveQuiz();
            const quiz: QuizExercise = await readResponseJson(quizResponse);
            createdQuizId = quiz.id;
            await page.goto(`/course-management/${course.id}/quiz-exercises/${quiz.id}/preview`);
            await expect(page.getByText(title)).toBeVisible();
        });

        test('Creates a Quiz with Drag and Drop', async ({ page, quizExerciseCreation }) => {
            // DnD question creation involves a background image upload, two mouse drag
            // sequences, a Monaco editor mount, and a quiz save (with its own 60s response
            // wait). Cumulative cost routinely overruns the 60s @fast budget under multi-node
            // CI load; observed worst case ~130s including the preview-page render. Lift the
            // per-test timeout to 180s via test.slow().
            test.slow();
            const quizQuestionTitle = 'Quiz Question';
            await quizExerciseCreation.addDragAndDropQuestion(quizQuestionTitle);
            const response = await quizExerciseCreation.saveQuiz();
            const quiz = await readResponseJson<QuizExercise>(response);
            createdQuizId = quiz.id;
            await page.goto(`/course-management/${course.id}/quiz-exercises/${quiz.id}/preview`);
            // The quiz-preview page mounts its question component lazily; under load the
            // visible text can take >5s default-expect-timeout to appear. Extend to 30s.
            await expect(page.getByText(quizQuestionTitle)).toBeVisible({ timeout: 30000 });
        });
    });

    test('Keeps the form header on one line and opens a section at every width', async ({ login, page }) => {
        await login(admin, `/course-management/${course.id}/quiz-exercises/new`);
        await expectExerciseFormLayout(page, page.locator('#jhi-quiz-exercise-heading-create'));
    });

    test.describe('Quiz Exercise Deletion', () => {
        let quizExercise: QuizExercise;

        test.beforeEach('Create quiz exercise', async ({ login, exerciseAPIRequests }) => {
            await login(admin);
            quizExercise = await exerciseAPIRequests.createQuizExercise({ body: { course }, quizQuestions: [multipleChoiceTemplate] });
        });

        test('Deletes a quiz exercise', async ({ login, courseManagementExercises }) => {
            await login(admin, `/course-management/${course.id}/exercises`);
            await courseManagementExercises.deleteQuizExercise(quizExercise);
            await expect(courseManagementExercises.getExercise(quizExercise.id!)).not.toBeAttached();
        });
    });

    test.describe('Quiz Exercise Export', () => {
        let quizExercise: QuizExercise;

        test.beforeEach('Create quiz exercise', async ({ login, exerciseAPIRequests }) => {
            await login(admin);
            quizExercise = await exerciseAPIRequests.createQuizExercise({ body: { course }, quizQuestions: [multipleChoiceTemplate] });
        });

        test('Export quiz exercise questions', async ({ page, login, courseManagementExercises, quizExerciseOverview }) => {
            await login(admin, `/course-management/${course.id}/exercises`);
            await courseManagementExercises.openQuizExerciseDetailsPage(quizExercise.id!);
            const downloadPromise = page.waitForEvent('download');
            await quizExerciseOverview.exportQuizQuestions();
            const download = await downloadPromise;
            expect(download.suggestedFilename()).toBe(`${quizExercise.title}.json`);
            const exportedQuestions = JSON.parse(await fs.readFile(await download.path(), 'utf8'));
            expect(exportedQuestions).toMatchObject([multipleChoiceTemplate]);
        });
    });

    test('Keeps German evaluation and variant actions readable on narrow screens', async ({ cleanup, login, page, exerciseAPIRequests }) => {
        await showModuleFeatures(page, 'hyperion');
        // Localize this browser without changing the seeded administrator's preference for other workers.
        await page.route('**/api/core/public/account', async (route) => {
            const response = await route.fetch();
            const account = await response.json();
            account.langKey = 'de';
            await route.fulfill({ response, json: account });
        });
        await login(admin);
        const quiz = await exerciseAPIRequests.createQuizExercise({
            body: { course },
            quizQuestions: [multipleChoiceTemplate],
            releaseDate: dayjs().subtract(3, 'hour'),
            startOfWorkingTime: dayjs().subtract(2, 'hour'),
            dueDate: dayjs().subtract(1, 'hour'),
        });
        try {
            await page.goto(`/course-management/${course.id}/quiz-exercises/${quiz.id}`);
            await expect(page.locator('html')).toHaveAttribute('lang', 'de');
            const editing = page.getByTestId('exercise-editing-actions');
            // The toolbar holds the navigation, editing and more actions, so it is looked up by its own test id
            const toolbar = page.getByTestId('exercise-actions-toolbar');
            const controls = [
                editing.getByRole('link', { name: 'Überarbeiten', exact: true }),
                editing.getByTestId('quiz-evaluate-button').getByRole('button'),
                editing.getByTestId('create-variant-ai-button').getByRole('button'),
            ];
            await expect(controls[1]).toHaveAccessibleName('Quiz auswerten');
            const checkActions = async () => {
                for (const name of ['Teilnahmen', 'Statistiken', 'Vorschau', 'Lösung']) {
                    const navigation = toolbar.getByRole('link', { name, exact: true });
                    await expect.poll(async () => (await measure(navigation, { name })).width, { message: `${name} remains a compact button` }).toBeLessThanOrEqual(240);
                }
                for (const [index, control] of controls.entries()) {
                    const name = ['Re-evaluate', 'Evaluate quiz', 'Create Variant'][index];
                    await expectInside(control, toolbar, ['top', 'right', 'bottom', 'left'], { name: `${name} stays inside the quiz toolbar` });
                    await expect.poll(async () => (await measure(control, { name })).width, { message: `${name} retains a usable width` }).toBeGreaterThanOrEqual(32);
                    await expect.poll(async () => (await measure(control, { name })).height, { message: `${name} uses at most two text lines` }).toBeLessThanOrEqual(64);
                }
                await expectNoOverlap(controls, { name: 'Re-evaluate, Evaluate quiz and Create Variant' });
            };
            await forEachViewport(page, checkActions);
            await test.step('390px phone with the management sidebar', async () => {
                await page.setViewportSize({ width: 390, height: 844 });
                await checkActions();
            });
        } finally {
            cleanup.deleteExercise(ExerciseType.QUIZ, quiz.id);
        }
    });

    // Seed courses are persistent — no cleanup needed
});
