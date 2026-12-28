import { BASE_API } from '../../constants';
import { Locator, Page, expect } from '@playwright/test';
import { Commands } from '../../commands';

/** Match the comment and its points on the same feedback card. */
export async function expectFeedbackCard(container: Locator, points: number, feedbackText: string) {
    const card = container.locator('jhi-unified-feedback').filter({ hasText: feedbackText });
    await expect(card.getByTestId('unified-feedback-text').filter({ hasText: feedbackText })).toBeVisible();
    const pointsLabel = points > 0 ? `+${points}` : String(points);
    const pointsPill = card.getByTestId('unified-feedback-points');
    await expect(pointsPill).toBeVisible();
    await expect(pointsPill).toHaveText(pointsLabel);
}

/**
 * Parent class for all exercise feedback pages (/course/./exercise/./participate/.)
 */
export abstract class AbstractExerciseFeedback {
    protected readonly page: Page;

    readonly RESULT_SELECTOR = '#result';
    // Text, file upload and modeling render `jhi-general-feedback`; programming still renders `#additional-feedback`.
    readonly ADDITIONAL_FEEDBACK_SELECTOR = '[data-testid="general-feedback"], #additional-feedback';

    constructor(page: Page) {
        this.page = page;
    }

    async shouldShowAdditionalFeedback(points: number, feedbackText: string) {
        await expectFeedbackCard(this.page.locator(this.ADDITIONAL_FEEDBACK_SELECTOR), points, feedbackText);
    }

    async shouldShowScore(percentage: number) {
        const resultPercentage = this.page.locator('#exercise-header').locator(this.RESULT_SELECTOR, { hasText: `${percentage}%` });
        await expect(resultPercentage).toBeVisible();
    }

    async complain(complaint: string) {
        // The exercise page routes to the participation and is built a second time then, which closes a form that is already open.
        await this.page.waitForURL(/-exercises\/\d+\/(participate|code-editor)\/\d+/);
        const complainButton = this.page.locator('#complain');
        await Commands.reloadUntilFound(this.page, complainButton);
        await complainButton.click();
        await this.page.locator('#complainTextArea').fill(complaint);
        const responsePromise = this.page.waitForResponse(`${BASE_API}/assessment/complaints`);
        await this.page.locator('#submit-complaint').click();
        const response = await responsePromise;
        expect(response.status()).toBe(201);
    }
}
