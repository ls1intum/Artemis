import { Locator, expect } from '@playwright/test';
import { PROGRAMMING_EXERCISE_BASE, ProgrammingLanguage } from '../../../constants';
import { Dayjs } from 'dayjs';
import { AbstractExerciseCreationPage } from '../AbstractExerciseCreationPage';

// Date format expected by ExerciseTimelineComponent#handleManualInput (strict parse against /^\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}$/).
export const TIMELINE_DATE_FORMAT = 'DD.MM.YYYY HH:mm';

export class ProgrammingExerciseCreationPage extends AbstractExerciseCreationPage {
    async setShortName(shortName: string) {
        const shortNameField = this.page.locator('#field_shortName');
        await shortNameField.clear();
        await shortNameField.fill(shortName);
    }

    /**
     * Picks the programming language in the TUM AET UI select, which opens a listbox rather than being a native select.
     * The option is addressed by its value, because its label is translated and differs from the value for some
     * languages (EMPTY is labelled "Other").
     * @param programmingLanguage the language to pick
     */
    async setProgrammingLanguage(programmingLanguage: ProgrammingLanguage) {
        await this.page.locator('#field_programmingLanguage').click();
        await this.page.locator(`[role="option"][data-value="${programmingLanguage}"]`).click();
    }

    async setPackageName(packageName: string) {
        const packageNameField = this.page.locator('#field_packageName');
        await packageNameField.clear();
        await packageNameField.fill(packageName);
    }

    async setPoints(points: number) {
        const pointsField = this.page.locator('#field_points');
        await pointsField.clear();
        await pointsField.fill(points.toString());
    }

    async checkAllowOnlineEditor() {
        await this.page.locator('#field_allowOnlineEditor').check();
    }

    async generate() {
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes(`${PROGRAMMING_EXERCISE_BASE}/setup`));
        await this.page.locator('#save-entity').click();
        return await responsePromise;
    }

    async import() {
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes(`${PROGRAMMING_EXERCISE_BASE}/import?sourceExerciseId=`));
        await this.page.locator('#save-entity').click();
        return await responsePromise;
    }

    override async setReleaseDate(date: Dayjs) {
        await this.setTimelineDate('Release Date', date);
    }

    async setStartDate(date: Dayjs) {
        await this.setTimelineDate('Start Date', date);
    }

    override async setDueDate(date: Dayjs) {
        await this.setTimelineDate('Due Date', date);
    }

    /** The start date, which only the advanced mode shows. */
    getStartDate(): Locator {
        return this.getTimelineDate('Start Date');
    }

    /** Saves an exercise that exists already. */
    async update() {
        const responsePromise = this.page.waitForResponse((resp) => resp.url().includes(PROGRAMMING_EXERCISE_BASE) && resp.request().method() === 'PUT');
        await this.page.locator('#save-entity').click();
        return await responsePromise;
    }

    /**
     * The timeline assigns the ids of its inputs by position (datepicker-0, datepicker-1, ...), so a date is found through its label.
     */
    private getTimelineDate(label: string): Locator {
        return this.page.getByLabel(label, { exact: true });
    }

    private async setTimelineDate(label: string, date: Dayjs) {
        const dateInput = this.getTimelineDate(label);
        await expect(dateInput).toBeEnabled();
        await dateInput.fill(date.format(TIMELINE_DATE_FORMAT));
        // Tab out so the picker commits the typed date to the timeline's date model before the form is submitted.
        await dateInput.press('Tab');
    }
}
