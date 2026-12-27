import { Page } from '@playwright/test';
import { Dayjs } from 'dayjs';
import { enterDate } from '../../utils';
import { ExerciseFormPage } from './ExerciseFormPage';

export class AbstractExerciseCreationPage {
    protected readonly page: Page;
    protected readonly form: ExerciseFormPage;

    constructor(page: Page) {
        this.page = page;
        this.form = new ExerciseFormPage(page);
    }

    async setTitle(title: string) {
        const titleField = this.page.locator('#field_title');
        await titleField.fill(title);
    }

    async setReleaseDate(date: Dayjs) {
        await enterDate(this.page, '#pick-releaseDate', date);
    }

    async setDueDate(date: Dayjs) {
        await enterDate(this.page, '#pick-dueDate', date);
    }

    async setAssessmentDueDate(date: Dayjs) {
        await enterDate(this.page, '#pick-assessmentDueDate', date);
    }

    async waitForFormToLoad() {
        await this.page.locator('[name*="editForm"]').waitFor({ state: 'visible', timeout: 10000 });
    }
}
