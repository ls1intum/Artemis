import { AbstractExerciseFeedback } from '../AbstractExerciseFeedbackPage';
import { OnlineEditorPage } from './OnlineEditorPage';
import { Commands } from '../../../commands';
import { expect } from '@playwright/test';

/**
 * A class which encapsulates UI selectors and actions for a programming exercise feedback page.
 */
export class ProgrammingExerciseFeedbackPage extends AbstractExerciseFeedback {
    override async shouldShowAdditionalFeedback(points: number, feedbackText: string) {
        await Commands.reloadUntilFound(this.page, this.page.locator(this.ADDITIONAL_FEEDBACK_SELECTOR));
        await super.shouldShowAdditionalFeedback(points, feedbackText);
    }

    async shouldShowCodeFeedback(exerciseID: number, filename: string, feedback: string, points: string, editorPage: OnlineEditorPage) {
        await editorPage.openFileWithName(exerciseID, filename);
        const feedbackElement = this.page.getByTestId('code-editor-inline-feedback');
        await expect(feedbackElement.getByTestId('unified-feedback-text').filter({ hasText: feedback })).toBeVisible();
        await expect(feedbackElement.getByTestId('unified-feedback-points').filter({ hasText: points })).toBeVisible();
    }
}
