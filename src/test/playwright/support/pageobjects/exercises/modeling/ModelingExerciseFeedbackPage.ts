import { AbstractExerciseFeedback, expectFeedbackCard } from '../AbstractExerciseFeedbackPage';

export class ModelingExerciseFeedbackPage extends AbstractExerciseFeedback {
    async shouldShowComponentFeedback(component: number, points: number, feedback: string) {
        const row = this.page.getByTestId('modeling-feedback-row').nth(component);
        await expectFeedbackCard(row, points, feedback);
    }
}
