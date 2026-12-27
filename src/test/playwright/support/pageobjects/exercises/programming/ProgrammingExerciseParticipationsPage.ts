import { Page, expect, Locator } from '@playwright/test';
import { RepositoryPage } from './RepositoryPage';
import { UserCredentials } from '../../../users';

export class ProgrammingExerciseParticipationsPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    getParticipation(participantName: string) {
        return this.page.getByRole('table').getByRole('row').filter({ hasText: participantName });
    }

    getStudentParticipation(user: UserCredentials) {
        const namePattern = user.displayName ?? user.username;
        return this.page.getByRole('table').getByRole('row').filter({ hasText: namePattern });
    }

    public async openStudentParticipationSubmissions(user: UserCredentials) {
        let row = this.getStudentParticipation(user);
        await row.waitFor({ state: 'visible' });
        let id = await this.getParticipationCellByLocator(row, 'Submissions');
        await id!.locator('a').click();
        await this.page.waitForURL('**/participations/*/submissions');
    }

    public async getParticipationCellByLocator(participationRow: Locator, columnName: string): Promise<Locator | undefined> {
        const headerCells = this.page.getByRole('table').getByRole('columnheader');
        const numberOfColumns = await headerCells.count();
        for (let columnIndex = 0; columnIndex < numberOfColumns; columnIndex++) {
            const textContent = await headerCells.nth(columnIndex).textContent();
            if (textContent?.includes(columnName)) {
                return participationRow.getByRole('cell').nth(columnIndex);
            }
        }
        return undefined;
    }

    private async getParticipationCell(participantName: string, columnName: string) {
        let participationRow: Locator = this.getParticipation(participantName);
        return await this.getParticipationCellByLocator(participationRow, columnName);
    }

    async openRepositoryOnNewPage(participantName: string): Promise<RepositoryPage> {
        await this.getParticipation(participantName).getByTestId('code-button').click();
        const openRepositoryButton = this.page.getByTestId('open-repository-button');
        // The router sets the link a moment after the button is visible.
        await expect(openRepositoryButton).toHaveAttribute('href', /.+/);
        const newPage = await this.page.context().newPage();
        await newPage.goto((await openRepositoryButton.getAttribute('href'))!);
        return new RepositoryPage(newPage);
    }

    async checkParticipationTeam(participantName: string, teamName: string) {
        const teamCell = await this.getParticipationCell(participantName, 'Team');
        expect(teamCell).not.toBeUndefined();
        await expect(teamCell!.filter({ hasText: teamName })).toBeVisible();
    }

    async checkParticipationStudents(participantName: string, studentUsernames: string[]) {
        // The members are listed below the team name
        const studentsCell = await this.getParticipationCell(participantName, 'Team');
        expect(studentsCell).not.toBeUndefined();
        for (const studentName of studentUsernames) {
            await expect(studentsCell!.filter({ hasText: studentName })).toBeVisible();
        }
    }
}
