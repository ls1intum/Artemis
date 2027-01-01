import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMenuComponent, TumAetUiMenuItemDirective, TumAetUiMenuTriggerDirective } from '@tumaet/ui-angular/menu';

import { facArtemisIntelligence } from 'app/foundation/icons/icons';
import { ChangeDetectionStrategy, Component, OnDestroy, OnInit, ViewEncapsulation, computed, effect, inject, input, output, signal, viewChild, viewChildren } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';

import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faArrowUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faArrowUpRightFromSquare';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faEllipsisVertical } from '@fortawesome/free-solid-svg-icons/faEllipsisVertical';
import { faPen } from '@fortawesome/free-solid-svg-icons/faPen';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { ReviewThreadLocation } from 'app/exercise/shared/entities/review/review-thread-location.model';
import { Comment } from 'app/openapi/model/comment';
import { CommentContent } from 'app/openapi/model/comment-content';
import { CommentThread } from 'app/openapi/model/comment-thread';
import { CommentThreadLocationType } from 'app/openapi/model/comment-thread-location-type';
import { CommentType } from 'app/openapi/model/comment-type';
import { ConsistencyIssueCommentContentContentTypeEnum } from 'app/openapi/model/consistency-issue-comment-content';
import { InlineCodeChange } from 'app/openapi/model/inline-code-change';
import { UserCommentContentContentTypeEnum } from 'app/openapi/model/user-comment-content';

import { Subject } from 'rxjs';
import { TranslateService } from '@ngx-translate/core';
import { takeUntil } from 'rxjs/operators';
import { ExerciseReviewCommentService } from 'app/exercise/review/exercise-review-comment.service';
import { consistencyIssueContentOf, sortCommentsByCreatedDateThenId, threadLocationLabel } from 'app/exercise/review/review-comment-utils';
import { MonacoDiffEditorComponent } from 'app/editor/monaco-editor/diff-editor/monaco-diff-editor.component';
import { CUSTOM_MARKDOWN_LANGUAGE_ID } from 'app/editor/monaco-editor/model/languages/monaco-custom-markdown.language';

interface ReviewMenuItem {
    id: string;
    label: string;
}

interface RelatedThreadLocation {
    threadId: number;
    locationLabel: string;
}

@Component({
    selector: 'jhi-review-comment-thread-widget',
    templateUrl: './review-comment-thread-widget.component.html',
    styleUrls: ['./review-comment-thread-widget.component.css'],
    changeDetection: ChangeDetectionStrategy.OnPush,
    // Monaco view zones render outside Angular's host tree, so styles must stay global.
    encapsulation: ViewEncapsulation.None,
    standalone: true,
    imports: [
        TumAetUiConfirmDialogComponent,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuTriggerDirective,
        TumAetUiButtonDirective,
        TumAetUiInputDirective,
        FormsModule,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
        FaIconComponent,
        MonacoDiffEditorComponent,
    ],
    providers: [TumAetUiConfirmationService],
})
export class ReviewCommentThreadWidgetComponent implements OnInit, OnDestroy {
    private readonly translateService = inject(TranslateService);
    private readonly reviewCommentService = inject(ExerciseReviewCommentService);
    private readonly confirmationService = inject(TumAetUiConfirmationService);

    readonly thread = input.required<CommentThread>();
    readonly initialCollapsed = input<boolean>(false);
    readonly showLocationWarning = input<boolean>(false);

    readonly onToggleCollapse = output<boolean>();
    readonly onNavigateToLocation = output<ReviewThreadLocation>();
    readonly onApplyInlineFix = output<InlineCodeChange>();

    readonly replyText = signal('');
    protected readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly faEllipsisVertical = faEllipsisVertical;
    protected readonly faPen = faPen;
    protected readonly faTrash = faTrash;
    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;
    protected readonly faChevronDown = faChevronDown;
    protected readonly facArtemisIntelligence = facArtemisIntelligence;
    readonly showThreadBody = signal(true);
    readonly languageVersion = signal(0);
    readonly editingCommentId = signal<number | undefined>(undefined);
    readonly editingCommentType = signal<CommentType | undefined>(undefined);
    readonly editText = signal('');
    readonly userCommentMenuItems = signal<ReviewMenuItem[]>([]);
    readonly nonUserCommentMenuItems = signal<ReviewMenuItem[]>([]);
    readonly resolveGroupMenuItems = signal<ReviewMenuItem[]>([]);
    readonly commentMenus = viewChildren('commentMenu', { read: TumAetUiMenuTriggerDirective });
    readonly resolveGroupMenu = viewChild('resolveGroupMenu', { read: TumAetUiMenuTriggerDirective });
    readonly suggestedInlineFixDiffEditor = viewChild(MonacoDiffEditorComponent);

    private readonly destroyed$ = new Subject<void>();
    readonly deleteCommentDialogKey = computed(() => `review-comment-delete-${this.thread().id}`);
    readonly orderedComments = computed(() => sortCommentsByCreatedDateThenId(this.thread().comments));
    readonly renderedComments = computed(() => {
        return this.orderedComments().map((comment) => ({
            comment,
            authorName: comment.authorName,
            isEdited: this.isEdited(comment),
            displayText: this.formatReviewCommentText(comment),
        }));
    });
    readonly adaptBlockedReason = computed(() => this.reviewCommentService.adaptationBlockedReason());
    readonly isSelectedAsFeedback = computed(() => this.reviewCommentService.isThreadSelectedAsFeedback(this.thread().id));
    /**
     * Whether this thread can feed an AI adaptation: the editor offers adaptation (see {@link ExerciseReviewCommentService.connectAdaptation}) and the thread sits in
     * a repository the adaptation writes to. Auxiliary repositories are outside what it changes.
     */
    readonly showFeedbackAction = computed(() => this.reviewCommentService.feedbackSelectionOffered() && this.thread().targetType !== CommentThreadLocationType.AuxiliaryRepo);
    readonly firstComment = computed(() => this.orderedComments()[0]);
    readonly firstConsistencyIssueContent = computed(() => consistencyIssueContentOf(this.firstComment()));
    readonly isConsistencyIssueThread = computed(() => this.firstConsistencyIssueContent() !== undefined);
    readonly consistencySuggestedInlineFix = computed<InlineCodeChange | undefined>(() => this.getValidSuggestedInlineFix(this.firstConsistencyIssueContent()?.suggestedFix));
    readonly showInlineFixOutdatedWarning = signal(false);
    readonly canResolveGroup = computed(() => {
        const groupId = this.thread().groupId;
        if (groupId === undefined) {
            return false;
        }
        return this.reviewCommentService.threads().some((thread) => thread.groupId === groupId && !thread.resolved);
    });
    readonly canUnresolveGroup = computed(() => {
        const groupId = this.thread().groupId;
        if (groupId === undefined) {
            return false;
        }
        return this.reviewCommentService.threads().some((thread) => thread.groupId === groupId && thread.resolved);
    });
    readonly relatedGroupLocations = computed<RelatedThreadLocation[]>(() => {
        // Recompute related location labels when language changes because repository labels are translated.
        this.languageVersion();
        const currentThread = this.thread();
        const groupId = currentThread.groupId;

        if (!this.isConsistencyIssueThread() || groupId === undefined) {
            return [];
        }

        const distinctLocations = new Map<string, RelatedThreadLocation>();
        for (const groupedThread of this.reviewCommentService.threads()) {
            if (groupedThread.groupId !== groupId || groupedThread.id === currentThread.id) {
                continue;
            }

            const locationLabel = threadLocationLabel(groupedThread, this.translateService);
            if (!locationLabel) {
                continue;
            }

            distinctLocations.set(locationLabel, { threadId: groupedThread.id, locationLabel });
        }

        return Array.from(distinctLocations.values()).sort((a, b) => a.locationLabel.localeCompare(b.locationLabel));
    });

    constructor() {
        effect(() => {
            const inlineFix = this.consistencySuggestedInlineFix();
            const diffEditor = this.suggestedInlineFixDiffEditor();
            const thread = this.thread();
            if (!inlineFix || !diffEditor) {
                return;
            }

            diffEditor.setFileContents(
                inlineFix.expectedCode ?? '',
                inlineFix.replacementCode ?? '',
                this.getInlineFixDiffFileName(thread),
                this.getInlineFixDiffFileName(thread),
                this.getInlineFixDiffLanguageId(thread),
            );
        });

        effect(() => {
            this.canResolveGroup();
            this.canUnresolveGroup();
            this.languageVersion();
            this.updateMenuItems();
        });
    }

    /**
     * Deletes the given comment via the review comment service.
     *
     * @param commentId The id of the comment to delete.
     */
    deleteComment(commentId: number): void {
        this.confirmationService.confirm({
            key: this.deleteCommentDialogKey(),
            header: this.translateService.instant('artemisApp.review.deleteCommentConfirmTitle'),
            message: this.translateService.instant('artemisApp.review.deleteCommentConfirmText'),
            acceptSeverity: 'danger',
            acceptLabel: this.translateService.instant('entity.action.delete'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            accept: () => this.reviewCommentService.deleteCommentInContext(commentId),
        });
    }

    /**
     * Starts editing a comment and pre-fills the editor with formatted text.
     *
     * @param comment The comment to edit.
     */
    startEditing(comment: Comment): void {
        if (!this.isUserComment(comment)) {
            return;
        }
        this.editingCommentId.set(comment.id);
        this.editingCommentType.set(comment.type);
        this.editText.set(this.formatReviewCommentText(comment));
    }

    /**
     * Cancels the current edit and clears the editor state.
     */
    cancelEditing(): void {
        this.editingCommentId.set(undefined);
        this.editingCommentType.set(undefined);
        this.editText.set('');
    }

    /**
     * Saves the edited comment text when non-empty.
     */
    saveEditing(): void {
        const id = this.editingCommentId();
        const trimmed = this.editText().trim();
        if (id === undefined || !trimmed || this.editingCommentType() !== CommentType.User) {
            return;
        }
        this.reviewCommentService.updateCommentInContext(id, { contentType: UserCommentContentContentTypeEnum.User, text: trimmed }, () => this.cancelEditing());
    }

    /**
     * Creates a reply with trimmed text and clears the reply field.
     */
    submitReply(): void {
        const trimmed = this.replyText().trim();
        if (!trimmed) {
            return;
        }
        this.reviewCommentService.createReplyInContext(this.thread().id, { contentType: UserCommentContentContentTypeEnum.User, text: trimmed }, () => {
            this.replyText.set('');
        });
    }

    /**
     * Toggles the resolved state and collapses the thread when resolved.
     */
    toggleResolved(): void {
        const thread = this.thread();
        const nextResolved = !thread.resolved;
        this.reviewCommentService.toggleResolvedInContext(thread.id, nextResolved);
        if (nextResolved) {
            this.showThreadBody.set(false);
            this.onToggleCollapse.emit(true);
        }
    }

    /**
     * Toggles whether the current thread should be included as feedback in the next Hyperion generation request.
     */
    toggleFeedbackSelection(): void {
        if (!this.showFeedbackAction()) {
            return;
        }
        this.reviewCommentService.toggleThreadFeedbackSelection(this.thread().id);
    }

    /**
     * Resolves all threads in the current thread group.
     */
    resolveGroup(): void {
        const groupId = this.thread().groupId;
        if (groupId === undefined) {
            return;
        }
        this.reviewCommentService.toggleGroupResolvedInContext(groupId, true);
        this.showThreadBody.set(false);
        this.onToggleCollapse.emit(true);
    }

    /**
     * Reopens all threads in the current thread group.
     */
    unresolveGroup(): void {
        const groupId = this.thread().groupId;
        if (groupId === undefined) {
            return;
        }
        this.reviewCommentService.toggleGroupResolvedInContext(groupId, false);
    }

    /**
     * Toggles the thread body and emits the collapsed state.
     */
    toggleThreadBody(): void {
        const nextVisibleState = !this.showThreadBody();
        this.showThreadBody.set(nextVisibleState);
        this.onToggleCollapse.emit(!nextVisibleState);
    }

    /**
     * Emits a request to apply the suggested inline fix in the active editor context.
     *
     * @param inlineFix The inline fix payload to apply.
     */
    applySuggestedInlineFix(inlineFix: InlineCodeChange): void {
        this.showInlineFixOutdatedWarning.set(false);
        this.onApplyInlineFix.emit(inlineFix);
    }

    /**
     * Sets whether the inline fix cannot be applied because the current editor code is out of date.
     *
     * @param showWarning Whether to show the warning next to the apply button.
     */
    setInlineFixOutdatedWarning(showWarning: boolean): void {
        this.showInlineFixOutdatedWarning.set(showWarning);
    }

    ngOnInit(): void {
        this.showThreadBody.set(!this.initialCollapsed());
        this.updateMenuItems();
        document.addEventListener('scroll', this.hideOpenMenus, true);
        this.translateService.onLangChange.pipe(takeUntil(this.destroyed$)).subscribe(() => {
            this.updateMenuItems();
            this.languageVersion.update((version) => version + 1);
        });
    }

    ngOnDestroy(): void {
        document.removeEventListener('scroll', this.hideOpenMenus, true);
        this.destroyed$.next();
        this.destroyed$.complete();
    }

    /**
     * Checks whether a comment was edited by comparing timestamps.
     *
     * @param comment The comment to check.
     * @returns True if the comment has been edited.
     */
    isEdited(comment: Comment): boolean {
        if (!comment.lastModifiedDate || !comment.createdDate) {
            return false;
        }
        return comment.lastModifiedDate !== comment.createdDate;
    }

    /**
     * Formats a comment for display, handling user and consistency content types.
     *
     * @param comment The comment whose content should be formatted.
     * @returns The formatted comment text.
     */
    formatReviewCommentText(comment: Comment): string {
        const content = comment.content as CommentContent | undefined;
        if (!content) {
            return '';
        }
        if ('contentType' in content && content.contentType === ConsistencyIssueCommentContentContentTypeEnum.ConsistencyCheck) {
            return content.text ?? '';
        }
        return content.text ?? '';
    }

    /**
     * Checks if the given comment is currently in edit mode.
     *
     * @param comment The comment to check.
     * @returns True if the comment is currently being edited.
     */
    isEditing(comment: Comment): boolean {
        return this.editingCommentId() === comment.id;
    }

    /**
     * Handles a selected comment-menu action.
     *
     * @param actionId The selected menu action identifier.
     * @param comment The affected comment.
     */
    handleCommentMenuAction(actionId: string | undefined, comment: Comment): void {
        if (actionId === 'edit') {
            this.startEditing(comment);
            return;
        }
        if (actionId === 'delete') {
            if (comment.id !== undefined) {
                this.deleteComment(comment.id);
            }
        }
    }

    /**
     * Handles a selected resolve-group menu action.
     *
     * @param actionId The selected menu action identifier.
     */
    handleResolveGroupMenuAction(actionId: string | undefined): void {
        if (actionId === 'resolve-group') {
            this.resolveGroup();
            return;
        }
        if (actionId === 'unresolve-group') {
            this.unresolveGroup();
        }
    }

    /**
     * Checks whether a comment was authored by a user.
     *
     * @param comment The comment to check.
     * @returns True if it is a user comment.
     */
    isUserComment(comment: Comment): boolean {
        return comment.type === CommentType.User;
    }

    /**
     * Checks whether a comment is a consistency-check comment.
     *
     * @param comment The comment to check.
     * @returns True if it is a consistency-check comment.
     */
    isConsistencyCheckComment(comment: Comment): boolean {
        return comment.type === CommentType.ConsistencyCheck;
    }

    /**
     * Hides all currently open comment action menus in this thread widget.
     */
    hideAllCommentMenus(): void {
        for (const menu of this.commentMenus()) {
            menu.close();
        }
        this.resolveGroupMenu()?.close();
    }

    /**
     * Navigates to another thread location from the same consistency-check group.
     *
     * @param location The related location entry.
     */
    goToRelatedLocation(location: RelatedThreadLocation): void {
        const targetThread = this.reviewCommentService.threads().find((thread) => thread.id === location.threadId);
        if (!targetThread) {
            return;
        }

        this.onNavigateToLocation.emit({
            threadId: targetThread.id,
            targetType: targetThread.targetType,
            filePath: targetThread.filePath ?? targetThread.initialFilePath ?? undefined,
            lineNumber: targetThread.lineNumber ?? targetThread.initialLineNumber,
            auxiliaryRepositoryId: targetThread.auxiliaryRepositoryId,
        });
    }

    private updateMenuItems(): void {
        this.userCommentMenuItems.set([
            { id: 'edit', label: this.translateService.instant('artemisApp.review.editComment') },
            { id: 'delete', label: this.translateService.instant('artemisApp.review.deleteComment') },
        ]);
        this.nonUserCommentMenuItems.set([{ id: 'delete', label: this.translateService.instant('artemisApp.review.deleteComment') }]);
        const resolveGroupMenuItems: ReviewMenuItem[] = [];
        if (this.canResolveGroup()) {
            resolveGroupMenuItems.push({ id: 'resolve-group', label: this.translateService.instant('artemisApp.review.resolveThreadGroup') });
        }
        if (this.canUnresolveGroup()) {
            resolveGroupMenuItems.push({ id: 'unresolve-group', label: this.translateService.instant('artemisApp.review.unresolveThreadGroup') });
        }
        this.resolveGroupMenuItems.set(resolveGroupMenuItems);
    }

    private readonly hideOpenMenus = (event: Event): void => {
        // Focusing an Aria menu item can scroll its overlay. That does not move the editor anchor,
        // and closing here would dismiss the menu before the user can choose an action.
        if (event.target instanceof Element && event.target.closest('tumaet-ui-menu')) {
            return;
        }
        this.hideAllCommentMenus();
    };

    private getInlineFixDiffFileName(thread: CommentThread): string {
        if (thread.targetType === CommentThreadLocationType.ProblemStatement) {
            return 'problem_statement.md';
        }

        return thread.filePath ?? thread.initialFilePath ?? 'inline-fix.txt';
    }

    private getInlineFixDiffLanguageId(thread: CommentThread): string | undefined {
        if (thread.targetType === CommentThreadLocationType.ProblemStatement) {
            return CUSTOM_MARKDOWN_LANGUAGE_ID;
        }

        return undefined;
    }

    private getValidSuggestedInlineFix(inlineFix: InlineCodeChange | null | undefined): InlineCodeChange | undefined {
        // Only structural fields are required; expectedCode/replacementCode may legitimately be absent.
        if (!inlineFix || inlineFix.applied == null) {
            return undefined;
        }
        if (inlineFix.startLine == null || inlineFix.endLine == null || inlineFix.startLine < 1 || inlineFix.endLine < inlineFix.startLine) {
            return undefined;
        }
        // The server serializes the fix with @JsonInclude(NON_EMPTY), which omits an empty expectedCode/replacementCode
        // (e.g. a pure deletion has an empty replacement). An absent value therefore means an empty string, not a
        // malformed fix; normalize it so downstream consumers (diff editor, apply-to-editor) always get well-formed strings.
        return {
            startLine: inlineFix.startLine,
            endLine: inlineFix.endLine,
            expectedCode: inlineFix.expectedCode ?? '',
            replacementCode: inlineFix.replacementCode ?? '',
            applied: inlineFix.applied,
        };
    }
}
