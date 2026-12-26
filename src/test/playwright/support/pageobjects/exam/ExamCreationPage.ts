import { Page } from '@playwright/test';
import dayjs from 'dayjs';

import { fillDateTimePicker, setMonacoEditorContent } from '../../utils';

/**
 * A class which encapsulates UI selectors and actions for the exam creation page.
 */
export class ExamCreationPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    /**
     * Sets the title of the exam.
     * @param title the exam title
     */
    async setTitle(title: string) {
        await this.page.locator('#field_title').clear();
        await this.page.locator('#field_title').fill(title);
    }

    /**
     * Sets exam to test mode
     */
    async setTestMode() {
        await this.page.locator('[data-testid="exam-mode-picker"] [data-testid="test-mode"]').click();
    }

    /**
     * @param date the date from when the exam should be visible
     */
    async setVisibleDate(date: dayjs.Dayjs) {
        await this.setTimelineDate(0, date);
    }

    /**
     * @param date the date when the exam starts
     */
    async setStartDate(date: dayjs.Dayjs) {
        await this.setTimelineDate(1, date);
    }

    /**
     * @param date the date when the exam will end
     */
    async setEndDate(date: dayjs.Dayjs) {
        await this.setTimelineDate(2, date);
    }

    private async setTimelineDate(index: number, date: dayjs.Dayjs) {
        await fillDateTimePicker(this.page.getByTestId('exam-timeline').locator(`#datepicker-${index}`), date);
    }

    /**
     * @param date the date when the exam results will be published
     */
    async setPublishResultsDate(date: dayjs.Dayjs) {
        await fillDateTimePicker(this.page.locator('#publishResultsDate'), date);
    }

    /**
     * @param date the date when the exam student review starts
     */
    async setStudentReviewStartDate(date: dayjs.Dayjs) {
        await fillDateTimePicker(this.page.locator('#examStudentReviewStart'), date);
    }

    /**
     * @param date the date from which the submission overview (summary) becomes visible to students
     */
    async setExamSummaryPublicationDate(date: dayjs.Dayjs) {
        await fillDateTimePicker(this.page.locator('#examSummaryPublicationDate'), date);
    }

    /**
     * @param date the date when the exam student review ends
     */
    async setStudentReviewEndDate(date: dayjs.Dayjs) {
        await fillDateTimePicker(this.page.locator('#examStudentReviewEnd'), date);
    }

    /**
     * @param time the exam working time
     */
    async setWorkingTime(time: number) {
        await this.page.locator('#workingTimeInMinutes').clear();
        await this.page.locator('#workingTimeInMinutes').fill(time.toString());
    }

    /**
     * Sets the number of exercises in the exam.
     * @param amount the amount of exercises
     */
    async setNumberOfExercises(amount: number) {
        await this.page.locator('#numberOfExercisesInExam').clear();
        await this.page.locator('#numberOfExercisesInExam').fill(amount.toString());
    }

    /**
     * Sets the maximum achievable points in the exam.
     * @param examMaxPoints the max points
     */
    async setExamMaxPoints(examMaxPoints: number) {
        await this.page.locator('#examMaxPoints').clear();
        await this.page.locator('#examMaxPoints').fill(examMaxPoints.toString());
    }

    /**
     * Sets the start text of the exam.
     * @param text the start text
     */
    async setStartText(text: string) {
        await this.enterText('#startText', text);
    }

    /**
     * Sets the end text of the exam.
     * @param text the end text
     */
    async setEndText(text: string) {
        await this.openFoldOf('#endText');
        await this.enterText('#endText', text);
    }

    /**
     * Sets the confirmation start text of the exam.
     * @param text the confirmation start text
     */
    async setConfirmationStartText(text: string) {
        await this.openFoldOf('#confirmationStartText');
        await this.enterText('#confirmationStartText', text);
    }

    /**
     * Sets the confirmation end text of the exam.
     * @param text the confirmation end text
     */
    async setConfirmationEndText(text: string) {
        await this.openFoldOf('#confirmationEndText');
        await this.enterText('#confirmationEndText', text);
    }

    /**
     * Submits the created exam.
     * @returns Response object.
     */
    async submit() {
        const responsePromise = this.page.waitForResponse(`api/exam/courses/*/exams`);
        await this.page.locator('#save-entity').click();
        return await responsePromise;
    }

    /**
     * Updates the created exam.
     * @returns Response object.
     */
    async update() {
        const responsePromise = this.page.waitForResponse(`api/exam/courses/*/exams`);
        await this.page.locator('#save-entity').click();
        return await responsePromise;
    }

    /** Opens the fold that contains the field. All texts except the start text are in one. */
    private async openFoldOf(selector: string) {
        const toggle = this.page
            .locator('jhi-form-fold')
            .filter({ has: this.page.locator(selector) })
            .getByRole('heading', { level: 4 })
            .getByRole('button');
        if ((await toggle.getAttribute('aria-expanded')) !== 'true') {
            await toggle.click();
        }
    }

    private async enterText(selector: string, text: string) {
        await setMonacoEditorContent(this.page, selector, text);
    }
}
