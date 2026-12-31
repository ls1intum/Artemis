import { CommentThreadLocationType } from 'app/exercise/shared/entities/review/comment-thread.model';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ReviewCommentThreadWidgetComponent } from 'app/exercise/review/review-comment-thread-widget/review-comment-thread-widget.component';
import { CommentType } from 'app/exercise/shared/entities/review/comment.model';
import { CommentContentType, REVIEW_COMMENT_TEXT_MAX_LENGTH } from 'app/exercise/shared/entities/review/comment-content.model';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ExerciseReviewCommentService } from 'app/exercise/review/exercise-review-comment.service';
import { TumAetUiConfirmationRequest, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { signal } from '@angular/core';

describe('ReviewCommentThreadWidgetComponent', () => {
    let fixture: ComponentFixture<ReviewCommentThreadWidgetComponent>;
    let comp: ReviewCommentThreadWidgetComponent;
    let reviewCommentService: any;
    let confirmationService: TumAetUiConfirmationService;

    beforeEach(async () => {
        reviewCommentService = {
            deleteCommentInContext: vi.fn(),
            createReplyInContext: vi.fn(),
            updateCommentInContext: vi.fn(),
            toggleResolvedInContext: vi.fn(),
            toggleThreadFeedbackSelection: vi.fn(),
            isThreadSelectedAsFeedback: vi.fn().mockReturnValue(false),
            toggleGroupResolvedInContext: vi.fn(),
            adaptationOffered: signal(false),
            adaptationBlockedReason: signal<string | undefined>(undefined),
            threads: signal([]),
        };

        reviewCommentService.feedbackSelectionOffered = reviewCommentService.adaptationOffered;

        await TestBed.configureTestingModule({
            imports: [ReviewCommentThreadWidgetComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ExerciseReviewCommentService, useValue: reviewCommentService },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ReviewCommentThreadWidgetComponent);
        comp = fixture.componentInstance;
        confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        fixture.componentRef.setInput('thread', { id: 1, resolved: false, comments: [] } as any);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it.each(['menu', 'menuitem'])('keeps comment actions usable when focus scrolls the %s', async (role) => {
        fixture.componentRef.setInput('thread', {
            id: 1,
            resolved: false,
            comments: [{ id: 3, type: CommentType.USER, content: { contentType: CommentContentType.USER, text: 'Review this instruction.' } }],
        });
        fixture.detectChanges();
        const trigger = fixture.nativeElement.querySelector('.monaco-review-comment-menu-trigger') as HTMLButtonElement;
        trigger.click();
        await fixture.whenStable();

        const menu = document.querySelector('[role="menu"]') as HTMLElement;
        expect(menu).not.toBeNull();
        const scrollTarget = role === 'menu' ? menu : (menu.querySelector('[role="menuitem"]') as HTMLElement);
        scrollTarget.dispatchEvent(new Event('scroll'));
        await fixture.whenStable();

        expect(trigger.getAttribute('aria-expanded')).toBe('true');
        const editAction = document.querySelector('[role="menuitem"]') as HTMLButtonElement;
        editAction.click();
        await fixture.whenStable();
        expect(comp.editingCommentId()).toBe(3);
        expect(comp.editText()).toBe('Review this instruction.');
    });

    it('still closes comment actions when the surrounding page scrolls', async () => {
        fixture.componentRef.setInput('thread', {
            id: 1,
            resolved: false,
            comments: [{ id: 3, type: CommentType.USER, content: { contentType: CommentContentType.USER, text: 'Review this instruction.' } }],
        });
        fixture.detectChanges();
        const trigger = fixture.nativeElement.querySelector('.monaco-review-comment-menu-trigger') as HTMLButtonElement;
        trigger.click();
        await fixture.whenStable();
        expect(trigger.getAttribute('aria-expanded')).toBe('true');

        document.dispatchEvent(new Event('scroll'));
        await fixture.whenStable();

        expect(trigger.getAttribute('aria-expanded')).toBe('false');
        expect(document.querySelector('[role="menu"]')).toBeNull();
    });

    it('offers one outlined AI selection action instead of a second adaptation shortcut', () => {
        reviewCommentService.adaptationOffered.set(true);
        fixture.detectChanges();
        const button = fixture.nativeElement.querySelector('[data-testid="review-feedback-selection"]') as HTMLButtonElement;
        expect(button).not.toBeNull();
        expect(button.getAttribute('variant')).toBe('outlined');
        expect(button.getAttribute('aria-pressed')).toBe('false');
        expect(button.querySelector('fa-icon')).not.toBeNull();
        button.click();
        expect(reviewCommentService.toggleThreadFeedbackSelection).toHaveBeenCalledWith(1);
        expect(fixture.nativeElement.querySelector('.monaco-review-comment-adapt-button')).toBeNull();
    });

    it('does not offer AI selection for auxiliary repositories', () => {
        reviewCommentService.adaptationOffered.set(true);
        fixture.componentRef.setInput('thread', { id: 1, targetType: CommentThreadLocationType.AUXILIARY_REPO, resolved: false, comments: [] });
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="review-feedback-selection"]')).toBeNull();
    });

    it('should initialize collapsed state', () => {
        fixture.componentRef.setInput('initialCollapsed', true);
        fixture.componentRef.setInput('thread', { id: 2, resolved: false, comments: [] } as any);
        comp.ngOnInit();
        expect(comp.showThreadBody()).toBe(false);
    });

    it('should request confirmation dialog on deleteComment', () => {
        const confirmSpy = vi.spyOn(confirmationService, 'confirm');
        comp.deleteComment(5);
        expect(confirmSpy).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ message: expect.any(String), header: expect.any(String) }));
    });

    it('should delete comment when deletion is confirmed', () => {
        let acceptCallback: (() => void) | undefined;
        vi.spyOn(confirmationService, 'confirm').mockImplementation((confirmation: TumAetUiConfirmationRequest) => {
            acceptCallback = confirmation.accept as (() => void) | undefined;
            return confirmationService;
        });

        comp.deleteComment(5);
        expect(reviewCommentService.deleteCommentInContext).not.toHaveBeenCalled();

        acceptCallback?.();

        expect(reviewCommentService.deleteCommentInContext).toHaveBeenCalledWith(5);
    });

    it('should not delete comment when deletion is dismissed', () => {
        let rejectCallback: (() => void) | undefined;
        vi.spyOn(confirmationService, 'confirm').mockImplementation((confirmation: TumAetUiConfirmationRequest) => {
            rejectCallback = confirmation.reject as (() => void) | undefined;
            return confirmationService;
        });

        comp.deleteComment(5);
        expect(reviewCommentService.deleteCommentInContext).not.toHaveBeenCalled();

        rejectCallback?.();

        expect(reviewCommentService.deleteCommentInContext).not.toHaveBeenCalled();
    });

    it('should update comment on saveEditing and clear editing state', () => {
        reviewCommentService.updateCommentInContext.mockImplementation((_id: number, _content: any, onSuccess?: () => void) => onSuccess?.());
        comp.editingCommentId.set(7);
        comp.editingCommentType.set(CommentType.USER);
        comp.editText.set('  updated  ');
        comp.saveEditing();

        expect(reviewCommentService.updateCommentInContext).toHaveBeenCalledWith(7, { contentType: CommentContentType.USER, text: 'updated' }, expect.any(Function));
        expect(comp.editingCommentId()).toBeUndefined();
        expect(comp.editText()).toBe('');
    });

    it('should not emit update when edit text is empty', () => {
        comp.editingCommentId.set(4);
        comp.editingCommentType.set(CommentType.USER);
        comp.editText.set('   ');
        comp.saveEditing();

        expect(reviewCommentService.updateCommentInContext).not.toHaveBeenCalled();
    });

    it('should not emit update when editing comment type is not USER', () => {
        comp.editingCommentId.set(4);
        comp.editingCommentType.set(CommentType.CONSISTENCY_CHECK);
        comp.editText.set('updated');
        comp.saveEditing();

        expect(reviewCommentService.updateCommentInContext).not.toHaveBeenCalled();
    });

    it('should create reply and clear reply text', () => {
        reviewCommentService.createReplyInContext.mockImplementation((_threadId: number, _comment: any, onSuccess?: () => void) => onSuccess?.());
        comp.replyText.set('  reply  ');
        comp.submitReply();

        expect(reviewCommentService.createReplyInContext).toHaveBeenCalledWith(1, { contentType: CommentContentType.USER, text: 'reply' }, expect.any(Function));
        expect(comp.replyText()).toBe('');
    });

    it('should not emit reply when reply text is empty', () => {
        comp.replyText.set('   ');
        comp.submitReply();

        expect(reviewCommentService.createReplyInContext).not.toHaveBeenCalled();
    });

    it('should keep edit text when update is not confirmed', () => {
        comp.editingCommentId.set(7);
        comp.editingCommentType.set(CommentType.USER);
        comp.editText.set('updated');

        comp.saveEditing();

        expect(reviewCommentService.updateCommentInContext).toHaveBeenCalledWith(7, { contentType: CommentContentType.USER, text: 'updated' }, expect.any(Function));
        expect(comp.editingCommentId()).toBe(7);
        expect(comp.editText()).toBe('updated');
    });

    it('should keep reply text when reply creation is not confirmed', () => {
        comp.replyText.set('reply');

        comp.submitReply();

        expect(reviewCommentService.createReplyInContext).toHaveBeenCalledWith(1, { contentType: CommentContentType.USER, text: 'reply' }, expect.any(Function));
        expect(comp.replyText()).toBe('reply');
    });

    it('should toggle resolved and collapse when resolving', () => {
        const collapseSpy = vi.fn();
        comp.onToggleCollapse.subscribe(collapseSpy);
        fixture.componentRef.setInput('thread', { id: 1, resolved: false } as any);

        comp.toggleResolved();

        expect(reviewCommentService.toggleResolvedInContext).toHaveBeenCalledWith(1, true);
        expect(comp.showThreadBody()).toBe(false);
        expect(collapseSpy).toHaveBeenCalledWith(true);
    });

    it('should toggle thread body and emit collapse state', () => {
        const collapseSpy = vi.fn();
        comp.onToggleCollapse.subscribe(collapseSpy);
        comp.showThreadBody.set(true);

        comp.toggleThreadBody();

        expect(comp.showThreadBody()).toBe(false);
        expect(collapseSpy).toHaveBeenCalledWith(true);
    });

    it('should toggle feedback selection when adaptation is offered', () => {
        reviewCommentService.adaptationOffered.set(true);

        comp.toggleFeedbackSelection();

        expect(reviewCommentService.toggleThreadFeedbackSelection).toHaveBeenCalledWith(1);
    });

    it('should select legacy feedback without offering whole-exercise adaptation', () => {
        reviewCommentService.feedbackSelectionOffered = signal(true);
        fixture.detectChanges();
        (fixture.nativeElement.querySelector('[data-testid="review-feedback-selection"]') as HTMLButtonElement).click();
        expect(reviewCommentService.toggleThreadFeedbackSelection).toHaveBeenCalledWith(1);
    });

    it('should not toggle feedback selection when adaptation is not offered', () => {
        comp.toggleFeedbackSelection();

        expect(reviewCommentService.toggleThreadFeedbackSelection).not.toHaveBeenCalled();
    });

    it('should show feedback action before resolve and reply actions', () => {
        reviewCommentService.adaptationOffered.set(true);

        fixture.detectChanges();

        const actionText = fixture.nativeElement.querySelector('.monaco-review-comment-actions')?.textContent ?? '';
        expect(actionText.indexOf('artemisApp.review.selectThreadAsFeedback')).toBeLessThan(actionText.indexOf('artemisApp.review.resolveThread'));
        expect(actionText.indexOf('artemisApp.review.resolveThread')).toBeLessThan(actionText.indexOf('artemisApp.review.replySubmit'));
    });

    it('should show selected feedback badge and deselection action when selected for feedback', () => {
        reviewCommentService.isThreadSelectedAsFeedback.mockReturnValue(true);
        reviewCommentService.adaptationOffered.set(true);

        fixture.detectChanges();

        expect(fixture.nativeElement.textContent).toContain('artemisApp.review.threadSelectedForCodeGeneration');
        expect(fixture.nativeElement.textContent).toContain('artemisApp.review.removeThreadFromFeedback');
    });

    it('shows the blocked reason next to the disabled feedback action without requiring focus', () => {
        reviewCommentService.adaptationOffered.set(true);
        reviewCommentService.adaptationBlockedReason.set('artemisApp.review.adaptExercise.runInProgress');
        fixture.detectChanges();

        const adaptButton: HTMLButtonElement = fixture.nativeElement.querySelector('.monaco-review-comment-feedback-selection-button');
        expect(adaptButton.disabled).toBe(true);
        expect(fixture.nativeElement.textContent).toContain('artemisApp.review.adaptExercise.runInProgress');
        adaptButton.click();
        expect(fixture.componentInstance.isSelectedAsFeedback()).toBe(false);
    });

    it('should hide the feedback action for outdated threads', () => {
        reviewCommentService.adaptationOffered.set(true);
        fixture.componentRef.setInput('thread', { id: 1, resolved: false, outdated: true, comments: [] } as any);

        fixture.detectChanges();

        expect(fixture.nativeElement.textContent).not.toContain('artemisApp.review.selectThreadAsFeedback');
        expect(fixture.nativeElement.textContent).not.toContain('artemisApp.review.removeThreadFromFeedback');
    });

    it('should resolve all threads in the group and collapse current thread', () => {
        const collapseSpy = vi.fn();
        comp.onToggleCollapse.subscribe(collapseSpy);
        fixture.componentRef.setInput('thread', { id: 1, groupId: 10, resolved: false, comments: [] } as any);

        comp.resolveGroup();

        expect(reviewCommentService.toggleGroupResolvedInContext).toHaveBeenCalledWith(10, true);
        expect(comp.showThreadBody()).toBe(false);
        expect(collapseSpy).toHaveBeenCalledWith(true);
    });

    it('should not resolve group when the thread has no group', () => {
        fixture.componentRef.setInput('thread', { id: 1, resolved: false, comments: [] } as any);

        comp.resolveGroup();

        expect(reviewCommentService.toggleGroupResolvedInContext).not.toHaveBeenCalled();
    });

    it('should unresolve all threads in the group', () => {
        fixture.componentRef.setInput('thread', { id: 1, groupId: 10, resolved: true, comments: [] } as any);

        comp.unresolveGroup();

        expect(reviewCommentService.toggleGroupResolvedInContext).toHaveBeenCalledWith(10, false);
    });

    it('should handle unresolve-group menu action', () => {
        fixture.componentRef.setInput('thread', { id: 1, groupId: 10, resolved: true, comments: [] } as any);

        comp.handleResolveGroupMenuAction('unresolve-group');

        expect(reviewCommentService.toggleGroupResolvedInContext).toHaveBeenCalledWith(10, false);
    });

    it('should detect edited comments', () => {
        const comment = {
            createdDate: '2024-01-01T00:00:00Z',
            lastModifiedDate: '2024-01-02T00:00:00Z',
        } as any;

        expect(comp.isEdited(comment)).toBe(true);
    });

    it('should order comments by date then id', () => {
        const thread = {
            comments: [
                { id: 2, createdDate: '2024-01-02T00:00:00Z' },
                { id: 1, createdDate: '2024-01-01T00:00:00Z' },
                { id: 3, createdDate: '2024-01-02T00:00:00Z' },
            ],
        } as any;
        fixture.componentRef.setInput('thread', thread);

        const ordered = comp.orderedComments();
        expect(ordered.map((c) => c.id)).toEqual([1, 2, 3]);
    });

    it('should format user and non-user comment content', () => {
        const userComment = {
            content: { contentType: CommentContentType.USER, text: 'hello' },
        } as any;
        const nonUserComment = {
            content: {
                contentType: CommentContentType.CONSISTENCY_CHECK,
                severity: 'HIGH',
                category: 'METHOD_PARAMETER_MISMATCH',
                text: 'msg',
            },
        } as any;

        expect(comp.formatReviewCommentText(userComment)).toBe('hello');
        expect(comp.formatReviewCommentText(nonUserComment)).toBe('msg');
    });

    it('should detect consistency-issue thread based on first comment', () => {
        fixture.componentRef.setInput('thread', {
            id: 1,
            resolved: false,
            comments: [
                {
                    id: 3,
                    type: CommentType.CONSISTENCY_CHECK,
                    createdDate: '2024-01-01T00:00:00Z',
                    content: {
                        contentType: CommentContentType.CONSISTENCY_CHECK,
                        severity: 'HIGH',
                        category: 'METHOD_PARAMETER_MISMATCH',
                        text: 'issue',
                    },
                },
                {
                    id: 4,
                    type: CommentType.USER,
                    createdDate: '2024-01-02T00:00:00Z',
                    content: { contentType: CommentContentType.USER, text: 'reply' },
                },
            ],
        } as any);

        expect(comp.isConsistencyIssueThread()).toBe(true);
        expect(comp.firstConsistencyIssueContent()?.text).toBe('issue');
    });

    it('should set edit text when starting editing', () => {
        const comment = {
            id: 1,
            type: CommentType.USER,
            content: { contentType: CommentContentType.USER, text: 'note' },
        } as any;

        comp.startEditing(comment);
        expect(comp.editingCommentId()).toBe(1);
        expect(comp.editText()).toBe('note');
    });

    it('should ignore startEditing for non-user comments', () => {
        const comment = {
            id: 2,
            type: CommentType.CONSISTENCY_CHECK,
            content: {
                contentType: CommentContentType.CONSISTENCY_CHECK,
                severity: 'LOW',
                category: 'IDENTIFIER_NAMING_INCONSISTENCY',
                text: 'system note',
            },
        } as any;

        comp.startEditing(comment);
        expect(comp.editingCommentId()).toBeUndefined();
        expect(comp.editText()).toBe('');
    });

    it('should expose suggested inline fix for consistency issue threads', () => {
        const suggestedFix = {
            startLine: 5,
            endLine: 5,
            expectedCode: 'foo',
            replacementCode: 'bar',
            applied: false,
        };
        fixture.componentRef.setInput('thread', {
            id: 1,
            resolved: false,
            comments: [
                {
                    id: 3,
                    type: CommentType.CONSISTENCY_CHECK,
                    createdDate: '2024-01-01T00:00:00Z',
                    content: {
                        contentType: CommentContentType.CONSISTENCY_CHECK,
                        severity: 'HIGH',
                        category: 'METHOD_PARAMETER_MISMATCH',
                        text: 'issue',
                        suggestedFix,
                    },
                },
            ],
        } as any);

        expect(comp.consistencySuggestedInlineFix()).toEqual(suggestedFix);
    });

    it('should keep deletion suggested inline fix with absent replacement code', () => {
        // The server omits an empty replacementCode (@JsonInclude(NON_EMPTY)), so an absent value is a valid
        // deletion and must be normalized to an empty string rather than treated as a malformed fix.
        fixture.componentRef.setInput('thread', {
            id: 1,
            resolved: false,
            comments: [
                {
                    id: 3,
                    type: CommentType.CONSISTENCY_CHECK,
                    createdDate: '2024-01-01T00:00:00Z',
                    content: {
                        contentType: CommentContentType.CONSISTENCY_CHECK,
                        severity: 'HIGH',
                        category: 'METHOD_PARAMETER_MISMATCH',
                        text: 'issue',
                        suggestedFix: {
                            startLine: 5,
                            endLine: 5,
                            expectedCode: 'foo',
                            replacementCode: null,
                            applied: false,
                        },
                    },
                },
            ],
        } as any);

        expect(comp.consistencySuggestedInlineFix()).toEqual({
            startLine: 5,
            endLine: 5,
            expectedCode: 'foo',
            replacementCode: '',
            applied: false,
        });
    });

    it('should hide malformed suggested inline fix with missing applied flag', () => {
        // applied is never omitted by @JsonInclude(NON_EMPTY) (a boolean is not "empty"), so an absent value here
        // genuinely indicates a malformed fix that must be hidden.
        fixture.componentRef.setInput('thread', {
            id: 1,
            resolved: false,
            comments: [
                {
                    id: 3,
                    type: CommentType.CONSISTENCY_CHECK,
                    createdDate: '2024-01-01T00:00:00Z',
                    content: {
                        contentType: CommentContentType.CONSISTENCY_CHECK,
                        severity: 'HIGH',
                        category: 'METHOD_PARAMETER_MISMATCH',
                        text: 'issue',
                        suggestedFix: {
                            startLine: 5,
                            endLine: 5,
                            expectedCode: 'foo',
                            replacementCode: 'bar',
                            applied: null,
                        },
                    },
                },
            ],
        } as any);

        expect(comp.consistencySuggestedInlineFix()).toBeUndefined();
    });

    it('should keep deletion suggested inline fixes with empty replacement code', () => {
        const suggestedFix = {
            startLine: 5,
            endLine: 5,
            expectedCode: 'foo',
            replacementCode: '',
            applied: false,
        };
        fixture.componentRef.setInput('thread', {
            id: 1,
            resolved: false,
            comments: [
                {
                    id: 3,
                    type: CommentType.CONSISTENCY_CHECK,
                    createdDate: '2024-01-01T00:00:00Z',
                    content: {
                        contentType: CommentContentType.CONSISTENCY_CHECK,
                        severity: 'HIGH',
                        category: 'METHOD_PARAMETER_MISMATCH',
                        text: 'issue',
                        suggestedFix,
                    },
                },
            ],
        } as any);

        expect(comp.consistencySuggestedInlineFix()).toEqual(suggestedFix);
    });

    it('should emit apply-inline-fix event', () => {
        const inlineFix = {
            startLine: 2,
            endLine: 2,
            expectedCode: 'foo',
            replacementCode: 'bar',
            applied: false,
        };
        const applySpy = vi.fn();
        comp.onApplyInlineFix.subscribe(applySpy);

        comp.applySuggestedInlineFix(inlineFix);

        expect(applySpy).toHaveBeenCalledWith(inlineFix);
    });

    it('should clear outdated warning when trying to apply an inline fix', () => {
        const inlineFix = {
            startLine: 2,
            endLine: 2,
            expectedCode: 'foo',
            replacementCode: 'bar',
            applied: false,
        };
        comp.setInlineFixOutdatedWarning(true);

        comp.applySuggestedInlineFix(inlineFix);

        expect(comp.showInlineFixOutdatedWarning()).toBe(false);
    });

    it('should set outdated warning state for inline fixes', () => {
        comp.setInlineFixOutdatedWarning(true);
        expect(comp.showInlineFixOutdatedWarning()).toBe(true);
    });

    it('should stop the reply input at the length the server accepts and show the counter near it', () => {
        fixture.detectChanges();
        const reply: HTMLTextAreaElement = fixture.nativeElement.querySelector('.monaco-review-comment-reply textarea');
        expect(reply.getAttribute('maxlength')).toBe(String(REVIEW_COMMENT_TEXT_MAX_LENGTH));
        expect(fixture.nativeElement.querySelector('[data-testid="review-comment-length-counter"]')).toBeNull();

        comp.replyText.set('a'.repeat(REVIEW_COMMENT_TEXT_MAX_LENGTH));
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.monaco-review-comment-reply [data-testid="review-comment-length-counter"]')).not.toBeNull();
    });

    it('should stop the edit input at the length the server accepts', () => {
        const comment = { id: 3, type: CommentType.USER, content: { contentType: CommentContentType.USER, text: 'note' } };
        fixture.componentRef.setInput('thread', { id: 1, resolved: false, comments: [comment] } as any);
        comp.startEditing(comment as any);
        fixture.detectChanges();

        const textareas: HTMLTextAreaElement[] = Array.from(fixture.nativeElement.querySelectorAll('textarea'));
        const edit = textareas.find((textarea) => !textarea.closest('.monaco-review-comment-reply'))!;
        expect(edit.getAttribute('maxlength')).toBe(String(REVIEW_COMMENT_TEXT_MAX_LENGTH));
    });
});
