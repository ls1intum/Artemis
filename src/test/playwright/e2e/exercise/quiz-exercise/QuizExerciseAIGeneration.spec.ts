import { showModuleFeatures } from '../../../support/moduleFeatures';
import { test } from '../../../support/fixtures';
import { Page, expect } from '@playwright/test';
import { admin } from '../../../support/users';
import { generateUUID } from '../../../support/utils';
import { SEED_COURSES } from '../../../support/seedData';
import generationResponse from '../../../fixtures/exercise/quiz/ai-generation-response.json';

const course = SEED_COURSES.exerciseManagement;

const GENERATE_ENDPOINT = `**/api/hyperion/courses/${course.id}/quiz-exercises/generate-questions`;

test.describe('Quiz Exercise AI Generation', { tag: '@fast' }, () => {
    // Block the Angular service worker: the production WAR registers ngsw-worker.js, which handles fetches before
    // Playwright's page.route can intercept them (default serviceWorkers: 'allow'), so the mocked Hyperion responses
    // below would be silently bypassed and the request would reach the real (non-existent) server endpoint instead.
    test.use({ serviceWorkers: 'block' });

    // Competencies created via API during a test, deleted in afterEach to avoid accumulating in the shared seed course.
    let createdCompetencyIds: number[] = [];

    test.beforeEach('Open the creation form of a quiz with Hyperion enabled', async ({ page, login, quizExerciseCreation }) => {
        createdCompetencyIds = [];
        await showModuleFeatures(page, 'hyperion');
        await login(admin, `/course-management/${course.id}/quiz-exercises/new`);
        await quizExerciseCreation.setTitle('AI Gen Quiz ' + generateUUID());
        // The quiz is never saved (tests only open the creation form), so there is no persisted quiz to clean up.
    });

    test.afterEach('Delete competencies created during the test', async ({ login, courseManagementAPIRequests }) => {
        if (createdCompetencyIds.length) {
            await login(admin);
            for (const competencyId of createdCompetencyIds) {
                await courseManagementAPIRequests.deleteCompetency(course, competencyId);
            }
            createdCompetencyIds = [];
        }
    });

    const openDialog = async (page: Page) => {
        await page.getByTestId('quiz-generate-with-ai').click();
        const dialog = page.getByTestId('quiz-ai-generation-modal');
        await expect(dialog).toBeVisible();
        return dialog;
    };

    test('The dialog closes with the button in its preview panel, without adding questions', async ({ page }) => {
        const dialog = await openDialog(page);
        // The dialog hides its header, so the button in the preview panel is the only one that closes it.
        const closeButton = dialog.getByTestId('quiz-ai-close-button');
        await expect(closeButton).toHaveAccessibleName('Close');
        await expect(page.getByRole('dialog').getByRole('button', { name: 'Close', exact: true })).toHaveCount(1);

        await closeButton.click();
        await expect(dialog).toBeHidden();
        await expect(page.locator('.question')).toHaveCount(0);
    });

    test('Questions can only be generated with a topic and at least one question type', async ({ page }) => {
        const dialog = await openDialog(page);
        const topic = dialog.locator('#quiz-ai-topic');
        const generateButton = dialog.getByTestId('quiz-ai-generate-button');
        await expect(topic).toHaveValue('');
        await expect(generateButton).toBeDisabled();
        await topic.fill('Sorting');
        await expect(generateButton).toBeEnabled();
        await topic.fill('');
        await expect(generateButton).toBeDisabled();
        await topic.fill('Sorting');
        await expect(generateButton).toBeEnabled();

        // Single choice is the only type that is selected by default.
        await dialog.getByText('Single Choice').click();
        await expect(generateButton).toBeDisabled();
        await dialog.getByText('Multiple Choice').click();
        await expect(generateButton).toBeEnabled();
    });

    test('Generates questions of the selected types for a topic, shows them with rendered Markdown and adds them to the quiz', async ({ page }) => {
        let answerRequest: () => void;
        const requestMayBeAnswered = new Promise<void>((resolve) => (answerRequest = resolve));
        await page.route(GENERATE_ENDPOINT, async (route) => {
            await requestMayBeAnswered;
            await route.fulfill({ json: generationResponse });
        });

        const dialog = await openDialog(page);
        await dialog.locator('#quiz-ai-topic').fill('Data Structures');
        // Single choice is selected by default.
        await dialog.getByText('True/False').click();
        const generationRequest = page.waitForRequest(GENERATE_ENDPOINT);
        await dialog.getByTestId('quiz-ai-generate-button').click();
        const { questionTypes } = (await generationRequest).postDataJSON();
        expect(questionTypes).toHaveLength(2);
        expect(questionTypes).toEqual(expect.arrayContaining(['single-choice', 'true-false']));

        await expect(dialog.getByTestId('quiz-ai-generate-loading')).toBeVisible();
        await expect(dialog.getByTestId('quiz-ai-generate-button')).toBeDisabled();
        answerRequest!();

        const cards = dialog.locator('jhi-quiz-ai-generated-question-card');
        await expect(cards).toHaveCount(3);
        // The text of the first question contains **time complexity** and `O(log n)`.
        const firstQuestionText = cards.first().getByTestId('question-text');
        await expect(firstQuestionText.locator('strong')).toBeVisible();
        await expect(firstQuestionText.locator('code')).toBeVisible();

        await dialog.getByTestId('quiz-ai-add-to-quiz').click();
        await expect(dialog).toBeHidden();
        await expect(page.locator('.question')).toHaveCount(3);
    });

    test('Competency mode asks for competencies instead of a topic and sends the selected ones', async ({ page, courseManagementAPIRequests }) => {
        const competencyTitle = 'Recursion ' + generateUUID();
        const competency = await courseManagementAPIRequests.createCompetency(course, competencyTitle);
        createdCompetencyIds.push(competency.id);
        await page.route(GENERATE_ENDPOINT, (route) => route.fulfill({ json: generationResponse }));

        const dialog = await openDialog(page);
        await dialog.getByTestId('quiz-ai-mode-competency-graph').click();
        await expect(dialog.locator('#quiz-ai-topic')).toBeHidden();
        await expect(dialog.getByTestId('quiz-ai-competencies')).toBeVisible();

        // The course has other competencies as well, so the option is picked by its unique title.
        // The options render in an overlay outside the dialog, so they are looked up on the page.
        const competencySelect = dialog.locator('#quiz-ai-competencies');
        await competencySelect.click();
        await page.getByTestId('quiz-ai-competency-option').filter({ hasText: competencyTitle }).click();
        // Close the overlay: its backdrop covers the dialog, so Escape on the trigger is the way out.
        await competencySelect.press('Escape');

        const generationRequest = page.waitForRequest(GENERATE_ENDPOINT);
        await dialog.getByTestId('quiz-ai-generate-button').click();
        const body = (await generationRequest).postDataJSON();
        expect(body.competencyIds).toEqual([competency.id]);
        expect(body).not.toHaveProperty('topic');
        await expect(dialog.locator('jhi-quiz-ai-generated-question-card')).toHaveCount(3);
    });

    test('Shows an error alert when the generation fails', async ({ page }) => {
        await page.route(GENERATE_ENDPOINT, (route) => route.fulfill({ status: 500, json: { message: 'Internal Server Error' } }));

        const dialog = await openDialog(page);
        await dialog.locator('#quiz-ai-topic').fill('Algorithms');
        await dialog.getByTestId('quiz-ai-generate-button').click();

        await expect(page.locator('[data-testid="alert"][data-alert-type="danger"]')).toBeVisible();
        await expect(dialog.locator('jhi-quiz-ai-generated-question-card')).toHaveCount(0);
    });
});
