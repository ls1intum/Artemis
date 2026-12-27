import { BASE_API } from '../../constants';
import { AbstractExerciseAssessmentPage } from './AbstractExerciseAssessmentPage';

export class ExamAssessmentPage extends AbstractExerciseAssessmentPage {
    async submitModelingAssessment() {
        const responsePromise = this.page.waitForResponse(`${BASE_API}/modeling/modeling-submissions/*/results/*/assessment*`);
        return await super.submitAcceptingDialogs(responsePromise);
    }

    async submitTextAssessment() {
        return await this.submitAndRetryServerError(`${BASE_API}/text/participations/*/results/*/submit-text-assessment`, () => this.submitWithoutInterception());
    }
}
