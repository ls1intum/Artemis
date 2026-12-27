import { Page, expect } from '@playwright/test';
import { Dayjs } from 'dayjs';
import { RELOAD_RENDER_TIMEOUT } from '../../timeouts';
import { setMonacoEditorContent } from '../../utils';

/**
 * Navigates to a specific subpage of an exam via the exam management navigation sidebar.
 *
 * @param page The Playwright page instance
 * @param subpage The name of the subpage (e.g. 'exercise-groups', 'students', 'test-runs', 'grading', 'scores', 'edit')
 * @param examId Optional exam ID. If not provided, it is extracted from the current URL.
 */
export async function navigateToExamSubpage(page: Page, subpage: string, examId?: number) {
    const id = examId ?? page.url().match(/\/exams\/(\d+)/)?.[1];
    if (!id) {
        throw new Error(`Cannot navigate to exam subpage '${subpage}': exam ID was not provided and could not be determined from the current URL (${page.url()}).`);
    }
    const panel = page.locator(`#exam-${id}`);
    await panel.waitFor({ state: 'visible', timeout: 30_000 });
    const toggler = panel.locator('.tumaet-ui-panel-toggler[aria-expanded="false"]');
    if (await toggler.isVisible()) {
        await toggler.click();
    }
    await panel.locator(`#exam-${id}-${subpage}`).click();
}

/**
 * A class which encapsulates UI selectors and actions for the exam management page.
 */
export class ExamManagementPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    private async navigateToSubpage(subpage: string, examId?: number) {
        await navigateToExamSubpage(this.page, subpage, examId);
    }

    /**
     * Returns the title element of the exam row.
     * @param examTitle the title to search for
     * @returns the element
     */
    getExamSelector(examTitle: string) {
        return this.page.locator('#exams-table').getByText(examTitle);
    }

    /**
     * Opens the exam assessment dashboard.
     */
    async openAssessmentDashboard(courseID: number, examID: number) {
        await this.page.goto(`/course-management/${courseID}/exams/${examID}/assessment-dashboard`);
    }

    /**
     * Opens the test run page.
     */
    async openTestRun(examId?: number) {
        await this.navigateToSubpage('test-runs', examId);
    }

    /**
     * Opens the exam grading system page.
     */
    async openGradingKey(examId?: number) {
        await this.navigateToSubpage('grading', examId);
    }

    /**
     * Opens the exam scores page.
     */
    async openScoresPage(examId?: number) {
        await this.navigateToSubpage('scores', examId);
    }

    /**
     * Asserts that the student's exam counts as submitted on the exam's student list.
     * The hand-in has already been acknowledged by the server when this is called, so the row has to say "Submitted" on the first load:
     * only the first render after the navigation gets the longer budget, and a wrong state fails instead of being reloaded away.
     */
    async verifySubmitted(courseID: number, examID: number, username: string) {
        await this.page.goto(`/course-management/${courseID}/exams/${examID}/students`);
        const row = this.page.locator('tbody tr', { hasText: username }).first();
        await expect(row).toBeVisible({ timeout: RELOAD_RENDER_TIMEOUT });
        await expect(row).toContainText('Submitted');
    }

    async checkQuizSubmission(courseID: number, examID: number, username: string, score: string) {
        await this.page.goto(`/course-management/${courseID}/exams/${examID}/students`);
        const row = this.page.locator('tbody tr', { hasText: username }).first();
        await row.getByRole('link', { name: 'View exam' }).click();
        await this.page.getByTestId('student-exam-summary-link').click();
        await expect(this.page.getByTestId('exercise-result-score')).toHaveText(score, { useInnerText: true });
    }

    async openAnnouncementDialog() {
        await this.page.getByTestId('announcement-create-button').click();
    }

    async typeAnnouncementMessage(message: string) {
        await setMonacoEditorContent(this.page.getByRole('dialog'), message);
    }

    async verifyAnnouncementContent(announcementTime: Dayjs, message: string, authorUsername: string) {
        const announcementDialog = this.page.getByRole('dialog').first();
        const timeFormat = 'MMM D, YYYY HH:mm';
        const announcementTimeFormatted = announcementTime.format(timeFormat);
        const announcementTimeAfterMinute = announcementTime.add(1, 'minute').format(timeFormat);
        await expect(announcementDialog.getByTestId('live-event-date').getByText(new RegExp(`(${announcementTimeFormatted}|${announcementTimeAfterMinute})`))).toBeVisible();
        await expect(announcementDialog.getByTestId('live-event-content').getByText(message)).toBeVisible();
    }

    async sendAnnouncement() {
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes('/announcements') && resp.request().method() === 'POST' && resp.ok());
        await this.page.locator('button', { hasText: 'Send Announcement' }).click();
        await responsePromise;
    }

    async openEditWorkingTimeDialog() {
        await this.page.getByTestId('edit-working-time-button').click();
    }

    async changeExamWorkingTime(newWorkingTime: any) {
        if (newWorkingTime.hours) {
            await this.page.locator('#workingTimeHours').fill(newWorkingTime.hours.toString());
        }
        if (newWorkingTime.minutes) {
            await this.page.locator('#workingTimeMinutes').fill(newWorkingTime.minutes.toString());
        }
        if (newWorkingTime.seconds) {
            await this.page.locator('#workingTimeSeconds').fill(newWorkingTime.seconds.toString());
        }
    }

    async verifyExamWorkingTimeChange(previousWorkingTime: any, newWorkingTime: any) {
        await expect(this.page.getByTestId('old-time').getByText(previousWorkingTime)).toBeVisible();
        await expect(this.page.getByTestId('new-time').getByText(newWorkingTime)).toBeVisible();
    }

    async confirmWorkingTimeChange(examTitle: string) {
        await this.page.locator('#confirm-entity-name').fill(examTitle);
        await this.page.locator('#confirm').click();
    }

    async clickEdit(examId?: number) {
        await this.navigateToSubpage('edit', examId);
    }

    /*
     * Helper methods to get information about course
     */

    getExamTitle() {
        return this.page.locator('#detail-value-artemisApp\\.exam\\.title');
    }

    getExamVisibleDate() {
        return this.page.locator('#detail-value-artemisApp\\.examManagement\\.visibleDate');
    }

    getExamStartDate() {
        return this.page.locator('#detail-value-artemisApp\\.exam\\.startDate');
    }

    getExamEndDate() {
        return this.page.locator('#detail-value-artemisApp\\.exam\\.endDate');
    }

    getExamNumberOfExercises() {
        return this.page.locator('#detail-value-artemisApp\\.examManagement\\.numberOfExercisesInExam');
    }

    getExamMaxPoints() {
        return this.page.locator('#detail-value-artemisApp\\.examManagement\\.maxPoints\\.title');
    }

    getExamStartText() {
        return this.page.locator('#detail-value-artemisApp\\.examManagement\\.startText');
    }

    getExamEndText() {
        return this.page.locator('#detail-value-artemisApp\\.examManagement\\.endText');
    }

    getExamConfirmationStartText() {
        return this.page.locator('#detail-value-artemisApp\\.examManagement\\.confirmationStartText');
    }

    getExamConfirmationEndText() {
        return this.page.locator('#detail-value-artemisApp\\.examManagement\\.confirmationEndText');
    }

    getExamWorkingTime() {
        return this.page.locator('#detail-value-artemisApp\\.exam\\.workingTime');
    }
}
