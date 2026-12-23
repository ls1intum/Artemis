import { Page, expect } from '@playwright/test';
import { Commands } from '../../commands';

export class ExerciseAssessmentDashboardPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    async clickHaveReadInstructionsButton() {
        const participateButton = this.page.locator('[data-testid="participate-in-assessment"]');
        await Commands.reloadUntilFound(this.page, participateButton);
        await participateButton.click();
    }

    async clickStartNewAssessment(assessmentRound: number = 1) {
        const startAssessingButton = this.page.locator('[data-testid="start-new-assessment"]').nth(assessmentRound - 1);
        await Commands.reloadUntilFound(this.page, startAssessingButton);
        await startAssessingButton.click();
    }

    async clickOpenAssessment() {
        await this.page.locator('[data-testid="open-assessment"]').click();
    }

    async clickEvaluateComplaint() {
        await this.page.locator('[data-testid="evaluate-complaint"]').click();
    }

    getComplaintText() {
        return this.page.getByTestId('complaint-text');
    }

    getLockedMessage() {
        return this.page.locator('[data-testid="assessmentLockedCurrentUser"]');
    }

    async checkComplaintText(complaintText: string) {
        await expect(this.getComplaintText()).toHaveText(complaintText);
    }

    async toggleSecondCorrectionRound() {
        await this.page.getByTestId('toggle-second-correction').getByRole('switch').click();
    }
}
