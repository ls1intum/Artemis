import { Page, expect } from '@playwright/test';

export class CompetencyManagementPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    async setRelevance(title: string, relevance: 'notLinked' | 'low' | 'medium' | 'high') {
        const search = this.page.getByTestId('competency-search');
        const row = this.page.getByRole('row').filter({ has: this.page.getByText(title, { exact: true }) });
        await expect(search.or(row).first()).toBeVisible();
        if (await search.isVisible()) {
            await search.fill(title);
        }
        await row
            .getByTestId('competency-relevance-' + relevance)
            .getByRole('radio')
            .check();
    }

    async goto(courseId: number) {
        const competenciesLoaded = this.page.waitForResponse((response) => response.url().includes(`/api/atlas/courses/${courseId}/course-competencies`));
        await this.page.goto(`/course-management/${courseId}/competency-management`);
        expect((await competenciesLoaded).ok(), 'the competencies are loaded').toBe(true);
        // The explanation dialog that opens on the first visit.
        const closeButton = this.page.getByTestId('close-button');
        if (await closeButton.isVisible()) {
            await closeButton.click();
        }
    }

    /**
     * Opens the detail page of the competency with the given title from the management list.
     *
     * @param courseId - The ID of the course the competency belongs to.
     * @param title - The exact title of the competency to open.
     */
    async openCompetencyDetail(courseId: number, title: string) {
        await this.goto(courseId);
        await this.page.getByRole('link', { name: title }).click();
    }
}
