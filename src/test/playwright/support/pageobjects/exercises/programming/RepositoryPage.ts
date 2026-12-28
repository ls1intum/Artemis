import { Page, expect } from '@playwright/test';
import { ExerciseCommit } from '../../../constants';
import { Commands } from '../../../commands';
import { BUILD_RESULT_TIMEOUT, POLLING_INTERVAL } from '../../../timeouts';

export class RepositoryPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    async openCommitHistory() {
        await this.page.getByRole('link', { name: 'Open Commit History' }).click();
    }

    async checkCommitHistory(commits: ExerciseCommit[]) {
        const commitRows = this.page.locator('#course-body-container', { hasText: 'Commit History' }).locator('tbody tr');
        for (const [index, commit] of commits.entries()) {
            // The newest commit is on top, the initial commit at the bottom.
            const commitRow = commitRows.nth(commits.length - 1 - index);
            await expect(commitRow.locator('td').getByText(commit.message)).toBeVisible();
            if (commit.result) {
                await Commands.reloadUntilTextFound(this.page, commitRow.locator('#result-score'), commit.result, POLLING_INTERVAL, BUILD_RESULT_TIMEOUT);
            } else {
                await expect(commitRow.locator('td', { hasText: 'No result' })).toBeVisible();
            }
        }
    }
}
