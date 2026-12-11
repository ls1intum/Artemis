import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { QuizQuestionPoolItemComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-item/quiz-question-pool-item.component';
import { PoolQuestion, PoolQuestionView, PoolReviewRequest } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

/**
 * Lists the questions of one part of the pool in pool order: the questions in use and, dimmed in their place, those an instructor excluded. A
 * question in use can be excluded and an excluded one used again.
 */
@Component({
    selector: 'jhi-quiz-question-pool-item-list',
    templateUrl: './quiz-question-pool-item-list.component.html',
    imports: [QuizQuestionPoolItemComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizQuestionPoolItemListComponent {
    readonly questions = input.required<PoolQuestion[]>();
    /** Lets the user exclude and include the questions. */
    readonly canReview = input(false);
    readonly busyQuestionIds = input<ReadonlySet<number>>(new Set());
    /** Shows a delete button on each question. */
    readonly canDelete = input(false);
    /** Disables the delete buttons and explains why, while a build runs. */
    readonly deletionBlocked = input(false);
    /** The questions folded to a single line with their title; the page keeps this state for all of its lists. */
    readonly collapsedIds = input<ReadonlySet<number>>(new Set());
    readonly review = output<PoolReviewRequest>();
    readonly delete = output<number>();
    /** Asks to fold or unfold one question. */
    readonly toggleCollapsed = output<number>();

    readonly views = computed<PoolQuestionView[]>(() =>
        this.questions().map((question, index) => ({
            question,
            index,
            collapsed: this.collapsedIds().has(question.id),
            busy: this.busyQuestionIds().has(question.id),
        })),
    );
}
