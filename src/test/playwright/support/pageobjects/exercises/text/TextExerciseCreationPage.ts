import { TEXT_EXERCISE_BASE } from '../../../constants';
import { AbstractExerciseCreationPage } from '../AbstractExerciseCreationPage';
import { Dayjs } from 'dayjs';
import { fillDateTimePicker, setMonacoEditorContent } from '../../../utils';

export class TextExerciseCreationPage extends AbstractExerciseCreationPage {
    private readonly TIMELINE_SELECTOR = 'jhi-exercise-timeline';

    async typeMaxPoints(maxPoints: number) {
        await this.page.locator('#field_points').fill(maxPoints.toString());
    }

    override async setReleaseDate(date: Dayjs) {
        await this.setTimelineDate(0, date);
    }

    async setStartDate(date: Dayjs) {
        await this.setTimelineDate(1, date);
    }

    override async setDueDate(date: Dayjs) {
        await this.setTimelineDate(2, date);
    }

    override async setAssessmentDueDate(date: Dayjs) {
        await this.setTimelineDate(3, date);
    }

    async typeProblemStatement(statement: string) {
        await setMonacoEditorContent(this.page.locator('#problemStatement'), statement);
    }

    async typeExampleSolution(statement: string) {
        await setMonacoEditorContent(this.page.locator('#exampleSolution'), statement);
    }

    async create() {
        const responsePromise = this.page.waitForResponse(TEXT_EXERCISE_BASE);
        await this.page.locator('#save-entity').click();
        return await responsePromise;
    }

    async import() {
        const responsePromise = this.page.waitForResponse((response) => response.url().includes(`${TEXT_EXERCISE_BASE}/import?sourceExerciseId=`));
        await this.page.locator('#save-entity').click();
        return await responsePromise;
    }

    private async setTimelineDate(index: number, date: Dayjs) {
        const dateInput = this.page.locator(this.TIMELINE_SELECTOR).locator(`#datepicker-${index}`);
        await dateInput.waitFor({ state: 'visible' });
        await fillDateTimePicker(dateInput, date);
    }
}
