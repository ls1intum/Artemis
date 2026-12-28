import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import multipleChoiceTemplate from '../../../fixtures/exercise/quiz/multiple_choice/template.json';
import refinementSuccess from '../../../fixtures/exercise/quiz/ai-refinement-success-response.json';
import bulkRefinementSuccess from '../../../fixtures/exercise/quiz/ai-bulk-refinement-response.json';
import { showModuleFeatures } from '../../../support/moduleFeatures';
import { test } from '../../../support/fixtures';
import { Page, expect } from '@playwright/test';
import { admin } from '../../../support/users';
import { SEED_COURSES } from '../../../support/seedData';
import { ExerciseType } from '../../../support/constants';

const course = SEED_COURSES.exerciseManagement;

const REFINE_ENDPOINT = `**/api/hyperion/courses/${course.id}/quiz-exercises/refine-question`;
const BULK_REFINE_ENDPOINT = `**/api/hyperion/courses/${course.id}/quiz-exercises/refine-all-questions`;

test.describe('Quiz Exercise AI Refinement', { tag: '@fast' }, () => {
    // Block the Angular service worker: the production WAR registers ngsw-worker.js, which handles fetches before
    // Playwright's page.route can intercept them (default serviceWorkers: 'allow'), so the mocked Hyperion responses
    // below would be silently bypassed and the request would reach the real (non-existent) server endpoint instead.
    test.use({ serviceWorkers: 'block' });

    let quizExercise: QuizExercise;

    test.beforeEach('Create quiz with two MC questions and navigate to editor', async ({ page, login, exerciseAPIRequests }) => {
        await showModuleFeatures(page, 'hyperion');
        await login(admin);
        quizExercise = await exerciseAPIRequests.createQuizExercise({
            body: { course },
            quizQuestions: [multipleChoiceTemplate, { ...multipleChoiceTemplate, title: '<Some title> 2' }],
        });
        await page.goto(`/course-management/${course.id}/quiz-exercises/${quizExercise.id}/edit`);
    });

    test.afterEach('Delete quiz exercise', ({ cleanup }) => cleanup.deleteExercise(ExerciseType.QUIZ, quizExercise?.id));

    const firstQuestionTitle = (page: Page) => page.getByTestId('mc-question-title').first();

    /** Opens the refinement panel of the first question. */
    const openPanel = async (page: Page) => {
        await page.getByTestId('quiz-question-refine').first().click();
        const panel = page.locator('jhi-quiz-ai-question-refinement-panel').first();
        await expect(panel.getByTestId('refinement-textarea')).toBeVisible();
        return panel;
    };

    const refineFirstQuestion = async (page: Page) => {
        const panel = await openPanel(page);
        await panel.getByTestId('refinement-textarea').fill('Make this question harder');
        await panel.getByTestId('refinement-submit-button').click();
        return panel;
    };

    test('The refinement panel submits only with an instruction and is empty when it is opened again', async ({ page }) => {
        const panel = await openPanel(page);
        const textarea = panel.getByTestId('refinement-textarea');
        const submitButton = panel.getByTestId('refinement-submit-button');
        await expect(textarea).toHaveValue('');
        await expect(submitButton).toBeDisabled();
        await textarea.fill('Make harder');
        await expect(submitButton).toBeEnabled();
        await textarea.fill('');
        await expect(submitButton).toBeDisabled();

        await textarea.fill('Some instruction');
        await page.getByTestId('quiz-question-refine').first().click();
        await expect(textarea).toBeHidden();
        await openPanel(page);
        await expect(textarea).toHaveValue('');
    });

    test('Refines a question, shows the progress and the reasoning, and keeps the refined question when the reasoning is dismissed', async ({ page }) => {
        let answerRequest: () => void;
        const requestMayBeAnswered = new Promise<void>((resolve) => (answerRequest = resolve));
        await page.route(REFINE_ENDPOINT, async (route) => {
            await requestMayBeAnswered;
            await route.fulfill({ json: refinementSuccess });
        });

        const panel = await refineFirstQuestion(page);
        const submitButton = panel.getByTestId('refinement-submit-button');
        await expect(submitButton.locator('fa-icon[animation="spin"]')).toBeVisible();
        await expect(submitButton).toBeDisabled();

        answerRequest!();
        const reasoningCard = panel.getByTestId('refinement-explanation-card');
        await expect(reasoningCard.getByTestId('refinement-explanation-text')).toContainText(refinementSuccess.reasoning);
        await expect(firstQuestionTitle(page)).toHaveValue(refinementSuccess.question.title);

        await reasoningCard.getByTestId('refinement-dismiss-button').click();
        await expect(reasoningCard).toBeHidden();
        await expect(firstQuestionTitle(page)).toHaveValue(refinementSuccess.question.title);
    });

    test('Restores the question as it was before the refinement', async ({ page }) => {
        await page.route(REFINE_ENDPOINT, (route) => route.fulfill({ json: refinementSuccess }));
        const panel = await refineFirstQuestion(page);
        await expect(firstQuestionTitle(page)).toHaveValue(refinementSuccess.question.title);

        await panel.getByTestId('refinement-restore-button').click();
        await expect(panel.getByTestId('refinement-explanation-card')).toBeHidden();
        await expect(firstQuestionTitle(page)).toHaveValue(multipleChoiceTemplate.title);
    });

    test('Shows an error alert and keeps the question when the refinement fails', async ({ page }) => {
        await page.route(REFINE_ENDPOINT, (route) => route.fulfill({ status: 500, json: { message: 'Internal Server Error' } }));
        const panel = await refineFirstQuestion(page);

        await expect(page.locator('[data-testid="alert"][data-alert-type="danger"]')).toBeVisible();
        await expect(panel.getByTestId('refinement-explanation-card')).toBeHidden();
        await expect(firstQuestionTitle(page)).toHaveValue(multipleChoiceTemplate.title);
    });

    test.describe('Refinement of all questions', () => {
        const openButton = (page: Page) => page.getByRole('button', { name: 'Refine all questions with AI' });
        const instruction = (page: Page) => page.getByRole('textbox', { name: 'Describe how to refine all multiple-choice questions' });

        test('The floating button opens the instruction field and comes back when the field is closed', async ({ page }) => {
            await openButton(page).click();
            await expect(instruction(page)).toBeVisible();
            await expect(openButton(page)).toBeHidden();

            await page.getByTestId('global-refinement-close').click();
            await expect(instruction(page)).toBeHidden();
            await expect(openButton(page)).toBeVisible();
        });

        test('Refines all multiple choice questions, and one of them can be restored while the other stays refined', async ({ page }) => {
            await page.route(BULK_REFINE_ENDPOINT, (route) => route.fulfill({ json: bulkRefinementSuccess }));
            await openButton(page).click();
            await instruction(page).fill('Add explanations to all answer options');
            await page.getByRole('button', { name: 'Submit', exact: true }).click();

            // Every question shows the reasoning of its own refinement.
            const reasoningCards = page.locator('jhi-quiz-ai-question-refinement-panel').getByTestId('refinement-explanation-card');
            await expect(reasoningCards).toHaveCount(2);

            await reasoningCards.first().getByTestId('refinement-restore-button').click();
            await expect(reasoningCards).toHaveCount(1);
        });
    });
});
