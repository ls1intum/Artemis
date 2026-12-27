import { Service } from '@angular/core';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';
import { BaseApiHttpService } from 'app/foundation/service/base-api-http.service';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

@Service()
export class FeedbackService extends BaseApiHttpService {
    /**
     * Filters the feedback based on the filter input
     * Used e.g. when we want to show certain test cases viewed from the exercise description
     * @param feedbacks The full list of feedback
     * @param filter an array of test case ids that the feedback needs to contain in its testcase.id attribute.
     */
    public filterFeedback = (feedbacks: Feedback[], filter: number[] | undefined): Feedback[] => {
        if (!filter) {
            return [...feedbacks];
        }
        return feedbacks.filter((feedback) => feedback.testCase?.id && filter.includes(feedback.testCase.id));
    };

    public async getLongFeedbackText(feedbackId: number): Promise<string> {
        const url = `assessment/feedbacks/${feedbackId}/long-feedback`;
        return await this.get<string>(url, { responseType: 'text' });
    }

    /**
     * The server sends a long feedback only as a preview that ends in " [...]" and keeps its full text separately.
     * Returns the feedback with the full text of each long feedback in its detail text, and the others unchanged.
     *
     * @param feedbacks the feedback as the server sent it
     * @returns the feedback in the same order, or the given array itself if none of it is long
     */
    public async loadLongFeedbackTexts(feedbacks: Feedback[]): Promise<Feedback[]> {
        if (!feedbacks.some((feedback) => feedback.id && feedback.hasLongFeedbackText)) {
            return feedbacks;
        }
        return Promise.all(
            feedbacks.map(async (feedback) =>
                feedback.id && feedback.hasLongFeedbackText
                    ? cloneWith(feedback, { detailText: await this.getLongFeedbackText(feedback.id), hasLongFeedbackText: false })
                    : feedback,
            ),
        );
    }
}
