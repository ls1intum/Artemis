import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { REVIEW_COMMENT_TEXT_MAX_LENGTH } from 'app/exercise/shared/entities/review/comment-content.model';

/** The share of the limit from which on the counter is shown, so that it does not clutter every short comment. */
const COUNTER_THRESHOLD = 0.8;

/**
 * Shows how many characters a review comment input holds once its text comes close to {@link REVIEW_COMMENT_TEXT_MAX_LENGTH}, and highlights it when the limit is reached.
 * The input itself stops at the limit through its maxlength attribute; this tells the reviewer why.
 */
@Component({
    selector: 'jhi-review-comment-length-counter',
    template: `
        @if (visible()) {
            <small
                class="monaco-review-comment-length-counter"
                data-testid="review-comment-length-counter"
                [class.text-state-danger]="limitReached()"
                [class.text-muted-color]="!limitReached()"
                aria-live="polite"
            >
                {{ 'artemisApp.review.characterCount' | artemisTranslate: { count: length(), max: maxLength } }}
            </small>
        }
    `,
    styles: `
        .monaco-review-comment-length-counter {
            display: block;
            margin-top: 0.25rem;
            text-align: right;
        }
    `,
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [ArtemisTranslatePipe],
})
export class ReviewCommentLengthCounterComponent {
    /** The text of the input this counter belongs to. */
    readonly text = input.required<string>();

    protected readonly maxLength = REVIEW_COMMENT_TEXT_MAX_LENGTH;
    protected readonly length = computed(() => this.text().length);
    protected readonly visible = computed(() => this.length() >= this.maxLength * COUNTER_THRESHOLD);
    protected readonly limitReached = computed(() => this.length() >= this.maxLength);
}
