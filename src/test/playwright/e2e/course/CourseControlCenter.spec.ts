import { Locator, Page, expect } from '@playwright/test';
import { ArtemisCommands, test } from '../../support/fixtures';
import { admin } from '../../support/users';
import { SEED_COURSES } from '../../support/seedData';

const course = SEED_COURSES.general;

/**
 * Injects 'iris' and 'athena' into activeModuleFeatures, so the course overview renders both AI panels. The layout
 * under test is purely client-side: the Athena panel reads its switches from a core endpoint, and the Iris panel shows
 * itself as disabled when the Iris settings cannot be loaded.
 */
async function enableAiPanels(page: Page) {
    await page.route('**/management/info', async (route) => {
        const response = await route.fetch();
        const json = await response.json();
        json.activeModuleFeatures = [...(json.activeModuleFeatures ?? []), 'iris', 'athena'];
        await route.fulfill({ json });
    });
}

/** Asserts that nothing of an AI feature sticks out of its panel: the button to learn more, the toggle and the link to the settings. */
async function expectControlsFit(panel: Locator) {
    const box = (await panel.boundingBox())!;
    for (const control of [...(await panel.getByRole('button').all()), panel.getByRole('group'), panel.getByRole('link')]) {
        await expect(control).toBeVisible();
        const { x, width } = (await control.boundingBox())!;
        expect(x, 'the control starts inside the panel').toBeGreaterThanOrEqual(box.x - 1);
        expect(x + width, 'the control ends inside the panel').toBeLessThanOrEqual(box.x + box.width + 1);
    }
}

async function openAiPanels(page: Page, login: ArtemisCommands['login'], width: number, height: number) {
    await page.setViewportSize({ width, height });
    await enableAiPanels(page);
    await login(admin, `/course-management/${course.id}`);

    const irisPanel = page.getByTestId('iris-panel');
    const athenaPanel = page.getByTestId('athena-panel');
    await expect(irisPanel).toBeVisible();
    await expect(athenaPanel).toBeVisible();
    return { irisPanel, athenaPanel, irisBox: (await irisPanel.boundingBox())!, athenaBox: (await athenaPanel.boundingBox())! };
}

test.describe('Course control center', { tag: '@fast' }, () => {
    // The production WAR registers a service worker that answers fetches before page.route sees them.
    test.use({ serviceWorkers: 'block' });

    for (const width of [360, 400, 1920]) {
        test(`Shows the AI features below each other with all their controls at ${width}px`, async ({ page, login }) => {
            const { irisPanel, athenaPanel, irisBox, athenaBox } = await openAiPanels(page, login, width, 1000);

            expect(athenaBox.y, 'Athena is below Iris').toBeGreaterThanOrEqual(irisBox.y + irisBox.height);
            await expectControlsFit(irisPanel);
            await expectControlsFit(athenaPanel);
        });
    }

    test('Creates an exercise from the dialog that the exercises page uses as well', async ({ page, login }) => {
        await login(admin, `/course-management/${course.id}`);
        await page.getByTestId('add-exercise').click();
        await expect(page.getByTestId('create-exercise-group')).toBeVisible();
        await expect(page.getByTestId('export-tab')).toBeVisible();
        await page.getByTestId('create-text-exercise').click();
        await page.waitForURL(`**/course-management/${course.id}/text-exercises/new`);
    });

    test('Opens the import from another course from the title bar', async ({ page, login }) => {
        await login(admin, `/course-management/${course.id}`);
        await page.getByTestId('import-course-material').click();
        await expect(page.getByRole('dialog').getByRole('searchbox')).toBeVisible();
    });

    test('Opens the dialog for a new exercise group on the exercises page', async ({ page, login }) => {
        await login(admin, `/course-management/${course.id}`);
        await page.getByTestId('add-exercise').click();
        await page.getByTestId('create-exercise-group').click();
        await page.waitForURL(`**/course-management/${course.id}/exercises`);
        await expect(page.getByRole('dialog')).toBeVisible();
    });
});
