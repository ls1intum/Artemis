import { Locator, Page, expect } from '@playwright/test';
import { admin, studentOne } from '../../support/users';
import { test } from '../../support/fixtures';
import { SEED_COURSES } from '../../support/seedData';
import { expectInset } from '../../support/layout';
import { readUntil } from '../../support/polling';

const course = SEED_COURSES.exerciseParticipation;

/**
 * End-to-end coverage for the reusable exercise split panels. The student exercise details
 * view renders `jhi-resizable-panels` splitting the exercise content from the
 * problem-statement / discussion tabs. Dragging the gutter must repartition the two panels.
 */
test.describe('Resizable exercise split panel', { tag: '@fast' }, () => {
    test.beforeEach('Authenticate as admin', async ({ login }) => {
        await login(admin);
    });

    /** Drags the splitter gutter horizontally by the given delta. `hover()` ensures the gutter is interactable. */
    async function dragGutter(page: Page, gutter: Locator, deltaX: number): Promise<void> {
        await gutter.hover();
        const box = (await gutter.boundingBox())!;
        expect(box).not.toBeNull();
        const startX = box.x + box.width / 2;
        const startY = box.y + box.height / 2;
        await page.mouse.down();
        await page.mouse.move(startX + deltaX, startY, { steps: 12 });
        await page.mouse.up();
    }

    /** The width of the panel once two consecutive reads agree, so that the splitter has finished its initial layout. */
    async function waitForSettledWidth(panel: Locator): Promise<number> {
        let previous: number | undefined;
        return await readUntil(
            'the panel keeps its width',
            async () => {
                const before = previous;
                previous = undefined;
                const { width } = (await panel.boundingBox())!;
                previous = width;
                return { width, isSettled: width > 0 && before !== undefined && Math.abs(width - before) < 1 };
            },
            ({ isSettled }) => isSettled,
            { interval: 100, timeout: 10_000 },
        ).then(({ width }) => width);
    }

    test('repartitions the panels by dragging the splitter gutter', async ({ login, page, courseOverview, exerciseAPIRequests }) => {
        const textExercise = await exerciseAPIRequests.createTextExercise({ course });
        await login(studentOne, `/courses/${course.id}/exercises/${textExercise.id}`);
        await courseOverview.startExercise(textExercise.id!);

        const splitter = page.locator('jhi-resizable-panels').first();
        const gutter = splitter.getByTestId('splitter-gutter').first();
        const leftPanel = splitter.getByTestId('splitter-panel').first();

        await expect(gutter).toBeVisible({ timeout: 30_000 });
        await expect(leftPanel).toBeVisible();

        // The splitter re-lays-out once the projected right-panel content populates; wait for that to settle.
        const leftBefore = await waitForSettledWidth(leftPanel);
        expect(leftBefore).toBeGreaterThan(0);

        // Drag the gutter to the right -> the left panel grows. Poll, because the very first pointerdown after
        // load can land before the splitter's drag handler is wired; a second nudge then takes effect.
        await expect(async () => {
            await dragGutter(page, gutter, 180);
            const width = (await leftPanel.boundingBox())!.width;
            expect(width).toBeGreaterThan(leftBefore + 60);
        }).toPass({ timeout: 10_000 });
        const leftAfterGrow = (await leftPanel.boundingBox())!.width;

        // Drag the gutter back to the left -> the left panel shrinks again. Polled for the same reason as the grow
        // drag above: a pointerdown can land while the splitter is re-laying out, and the gesture is then lost. The
        // observed failure was exactly that - the panel moved about 20px instead of 240.
        await expect(async () => {
            await dragGutter(page, gutter, -240);
            const width = (await leftPanel.boundingBox())!.width;
            expect(width).toBeLessThan(leftAfterGrow - 60);
        }).toPass({ timeout: 10_000 });
    });

    test('keeps the first narrow modeling panel flush while secondary tabs retain their gutter', async ({ login, page, courseOverview, exerciseAPIRequests }) => {
        const modelingExercise = await exerciseAPIRequests.createModelingExercise({ course });
        await login(studentOne, `/courses/${course.id}/exercises/${modelingExercise.id}`);
        await courseOverview.startExercise(modelingExercise.id!);
        await page.setViewportSize({ width: 600, height: 800 });

        const panels = page.locator('jhi-resizable-panels').first();
        const tabs = panels.getByTestId('resizable-panel-tab');
        const container = panels.getByTestId('resizable-panel-container');
        const primary = container.getByTestId('resizable-panel-content').first();
        await tabs.first().click();
        await expect(container).toHaveCSS('padding', '0px');
        await expectInset(primary, container, 'left', 0, { name: 'Flush modeling panel' });
        await expectInset(primary, container, 'right', 0, { name: 'Flush modeling panel', scrollers: [container] });

        await tabs.nth(1).click();
        await expect(container).toHaveCSS('padding', '8px');
        await tabs.first().click();
        await expect(container).toHaveCSS('padding', '0px');
        await expectInset(primary, container, 'left', 0, { name: 'Reopened modeling panel' });
        await expectInset(primary, container, 'right', 0, { name: 'Reopened modeling panel', scrollers: [container] });
    });
});
