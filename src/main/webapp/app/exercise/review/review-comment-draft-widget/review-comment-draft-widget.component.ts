import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';

import { ChangeDetectionStrategy, Component, ViewEncapsulation, inject, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExerciseReviewCommentService } from 'app/exercise/review/exercise-review-comment.service';
import { CommentThreadLocationType } from 'app/openapi/model/comment-thread-location-type';
import { CreateCommentThread } from 'app/openapi/model/create-comment-thread';
import { UserCommentContentContentTypeEnum } from 'app/openapi/model/user-comment-content';

@Component({
    selector: 'jhi-review-comment-draft-widget',
    templateUrl: './review-comment-draft-widget.component.html',
    styleUrls: ['./review-comment-draft-widget.component.css'],
    changeDetection: ChangeDetectionStrategy.OnPush,
    // Monaco view zones render outside Angular's host tree, so styles must stay global.
    encapsulation: ViewEncapsulation.None,
    standalone: true,
    imports: [TumAetUiButtonDirective, TumAetUiInputDirective, FormsModule, ArtemisTranslatePipe],
})
export class ReviewCommentDraftWidgetComponent {
    private readonly reviewCommentService = inject(ExerciseReviewCommentService);

    readonly canSubmit = input<boolean>(true);
    readonly targetType = input<CommentThreadLocationType | undefined>(undefined);
    readonly lineNumber = input<number | undefined>(undefined);
    readonly filePath = input<string | undefined>(undefined);
    readonly auxiliaryRepositoryId = input<number | undefined>(undefined);

    readonly onSubmitted = output<void>();
    readonly onCancel = output<void>();

    text = '';

    /**
     * Creates a review thread in the current exercise context when submission is allowed and non-empty.
     */
    submit(): void {
        if (!this.canSubmit()) {
            return;
        }
        const trimmed = this.text.trim();
        const targetType = this.targetType();
        const lineNumber = this.lineNumber();
        if (!trimmed || !targetType || !lineNumber) {
            return;
        }
        const payload: CreateCommentThread = {
            targetType,
            initialLineNumber: lineNumber,
            initialComment: { contentType: UserCommentContentContentTypeEnum.User, text: trimmed },
        };
        if (targetType !== CommentThreadLocationType.ProblemStatement && this.filePath()) {
            payload.initialFilePath = this.filePath();
        }
        if (this.auxiliaryRepositoryId() !== undefined) {
            payload.auxiliaryRepositoryId = this.auxiliaryRepositoryId();
        }
        this.reviewCommentService.createThreadInContext(payload, () => this.onSubmitted.emit());
    }

    /**
     * Cancels the draft and notifies the parent component.
     */
    cancel(): void {
        this.onCancel.emit();
    }
}
