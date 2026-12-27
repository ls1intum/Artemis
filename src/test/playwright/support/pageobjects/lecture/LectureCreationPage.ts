import { Locator, Page } from '@playwright/test';
import dayjs from 'dayjs';
import { BASE_API } from '../../constants';
import { fillDateTimePicker, setMonacoEditorContentByLocator } from '../../utils';

/**
 * A class which encapsulates UI selectors and actions for the Lecture Creation Page.
 */
export class LectureCreationPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    /**
     * Fills in the lecture title input field with the provided title.
     * @param title - The title to set for the lecture.
     */
    async setTitle(title: string) {
        await this.page.fill('#field_title', title);
    }

    /**
     * Clicks the save button to submit the lecture creation form and waits for the API response.
     * @returns A promise that resolves with the response of the lecture creation API call.
     */
    async save() {
        const responsePromise = this.page.waitForResponse(`${BASE_API}/lecture/lectures`);
        await this.page.click('#save-entity');
        return await responsePromise;
    }

    /**
     * Types the provided description into the lecture's description field.
     * @param description - The description text for the lecture.
     */
    async typeDescription(description: string) {
        // Use the specific container for the description Monaco editor
        const descriptionField = this.page.locator('#field_description');
        await setMonacoEditorContentByLocator(this.page, descriptionField, description);
    }

    /**
     * Sets the start date of the lecture to the provided date.
     * @param date - The start date for the lecture.
     */
    async setStartDate(date: dayjs.Dayjs) {
        await fillDateTimePicker(this.page.getByTestId('lecture-timeline').getByLabel('Start Date', { exact: true }), date);
    }

    /**
     * Sets the end date of the lecture to the provided date.
     * @param date - The end date for the lecture.
     */
    async setEndDate(date: dayjs.Dayjs) {
        await fillDateTimePicker(this.page.getByTestId('lecture-timeline').getByLabel('End Date', { exact: true }), date);
    }

    /**
     * The footer status, which names unsaved sections or confirms the last save.
     */
    getSaveStatus(): Locator {
        return this.page.getByTestId('lecture-edit-footer-status');
    }

    /**
     * The footer button that leaves the editor: Close while nothing needs saving, Cancel otherwise.
     */
    getLeaveButton(): Locator {
        return this.page.getByTestId('lecture-edit-leave');
    }
}
