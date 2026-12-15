import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { CodeEditorTutorAssessmentInlineFeedbackComponent, INLINE_FEEDBACK_COMMIT_DEBOUNCE_MS } from './code-editor-tutor-assessment-inline-feedback.component';
import {
    FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_IDENTIFIER,
    Feedback,
    FeedbackType,
} from 'app/assessment/shared/entities/feedback.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { By } from '@angular/platform-browser';

describe('CodeEditorTutorAssessmentInlineFeedbackComponent', () => {
    let comp: CodeEditorTutorAssessmentInlineFeedbackComponent;
    let fixture: ComponentFixture<CodeEditorTutorAssessmentInlineFeedbackComponent>;
    let selection: GradingInstructionSelectionService;
    let originalResizeObserver: typeof ResizeObserver;

    beforeEach(() => {
        originalResizeObserver = global.ResizeObserver;
        TestBed.configureTestingModule({
            imports: [CodeEditorTutorAssessmentInlineFeedbackComponent],
            providers: [
                { provide: DeleteDialogService, useValue: { openDeleteDialog: vi.fn() } },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        fixture = TestBed.createComponent(CodeEditorTutorAssessmentInlineFeedbackComponent);
        comp = fixture.componentInstance;
        fixture.componentRef.setInput('readOnly', false);
        fixture.componentRef.setInput('selectedFile', 'testFile');
        fixture.componentRef.setInput('codeLine', 1);
        selection = TestBed.inject(GradingInstructionSelectionService);
    });
    afterEach(() => {
        vi.useRealTimers();
        global.ResizeObserver = originalResizeObserver;
        vi.restoreAllMocks();
    });

    async function settle() {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    }

    function savedFeedback(): Feedback {
        return { id: 1, text: 'File testFile at line 2', detailText: 'Original comment', credits: 1, type: FeedbackType.MANUAL, reference: 'file:testFile_line:1' };
    }

    function automaticFeedback(): Feedback {
        return { id: 2, text: 'Test case failed', detailText: 'Original comment', credits: 0, type: FeedbackType.AUTOMATIC, reference: 'file:testFile_line:1' };
    }

    async function openNewCard() {
        fixture.componentRef.setInput('newCard', true);
        await settle();
    }

    async function open(feedback: Feedback) {
        fixture.componentRef.setInput('feedback', feedback);
        await settle();
        comp.editFeedback();
        await settle();
    }

    /** Types into the comment field; synchronous, so it also works while timers are faked. */
    function typeComment(value: string) {
        const textarea = fixture.nativeElement.querySelector('[data-testid="feedback-detail"]') as HTMLTextAreaElement;
        textarea.value = value;
        textarea.dispatchEvent(new Event('input'));
        fixture.detectChanges();
    }

    function sharedCard(): UnifiedFeedbackComponent {
        return fixture.debugElement.query(By.directive(UnifiedFeedbackComponent)).componentInstance as UnifiedFeedbackComponent;
    }

    it('reports the first change of a new card at once and combines later ones until typing pauses', async () => {
        await openNewCard();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        vi.useFakeTimers();

        typeComment('New comment');
        expect(updated).toHaveBeenCalledExactlyOnceWith(
            expect.objectContaining({ detailText: 'New comment', type: FeedbackType.MANUAL, reference: 'file:testFile_line:1', text: undefined }),
        );
        const reported = updated.mock.calls[0][0] as Feedback;

        sharedCard().onCreditsChange(1.5);
        typeComment('New comment, longer');
        expect(updated).toHaveBeenCalledOnce();
        expect(reported).toMatchObject({ detailText: 'New comment, longer', credits: 1.5 });

        vi.advanceTimersByTime(INLINE_FEEDBACK_COMMIT_DEBOUNCE_MS);
        expect(updated).toHaveBeenCalledTimes(2);
        expect(updated.mock.calls[1][0]).toBe(reported);
        expect(reported.positive).toBe(true);
    });

    it('edits a saved manual feedback in place and reports a pending change when the card is left', async () => {
        const feedback = savedFeedback();
        await open(feedback);
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        vi.useFakeTimers();

        typeComment('First edit');
        typeComment('Second edit');
        expect(feedback.detailText).toBe('Second edit');
        expect(updated).toHaveBeenCalledOnce();

        fixture.nativeElement.dispatchEvent(new FocusEvent('focusout', { relatedTarget: null }));
        expect(updated).toHaveBeenCalledTimes(2);
        vi.advanceTimersByTime(INLINE_FEEDBACK_COMMIT_DEBOUNCE_MS);
        expect(updated).toHaveBeenCalledTimes(2);
    });

    it('keeps a pending change while the focus moves inside the card and reports it on flush', async () => {
        await open(savedFeedback());
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        vi.useFakeTimers();

        typeComment('First edit');
        typeComment('Second edit');
        const insideCard = fixture.nativeElement.querySelector('[data-testid="feedback-done"]') as HTMLElement;
        fixture.nativeElement.dispatchEvent(new FocusEvent('focusout', { relatedTarget: insideCard }));
        expect(updated).toHaveBeenCalledOnce();

        expect(comp.flushPendingCommit()).toBe(true);
        expect(updated).toHaveBeenCalledTimes(2);
        expect(comp.flushPendingCommit()).toBe(false);
        expect(updated).toHaveBeenCalledTimes(2);
    });

    it('keeps points off the half-point grid that the tutor did not touch on Done and Save', async () => {
        const manual = { ...savedFeedback(), credits: 0.1 };
        await open(manual);
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);

        fixture.nativeElement.querySelector('[data-testid="feedback-done"]').click();
        fixture.detectChanges();

        expect(manual.credits).toBe(0.1);
        expect(updated).not.toHaveBeenCalled();

        await open({ ...automaticFeedback(), credits: -0.25 });
        typeComment('Tutor comment');
        fixture.nativeElement.querySelector('[data-testid="feedback-save"]').click();
        await settle();

        expect(updated).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ detailText: 'Tutor comment', credits: -0.25 }));
    });

    it('keeps the reference of its first report when the editor shows another file before the last one', async () => {
        await openNewCard();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        vi.useFakeTimers();
        typeComment('First edit');
        typeComment('Second edit');

        fixture.componentRef.setInput('selectedFile', 'otherFile');
        fixture.detectChanges();
        fixture.destroy();

        expect(updated).toHaveBeenCalledTimes(2);
        expect(updated.mock.calls[1][0]).toMatchObject({ detailText: 'Second edit', reference: 'file:testFile_line:1' });
    });

    it('closes a saved card with Done and keeps its edits in the assessment', async () => {
        const feedback = savedFeedback();
        await open(feedback);
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        vi.useFakeTimers();
        typeComment('First edit');
        typeComment('Second edit');

        fixture.nativeElement.querySelector('[data-testid="feedback-done"]').click();
        fixture.detectChanges();

        expect(updated).toHaveBeenCalledTimes(2);
        expect(comp.viewOnly()).toBe(true);
        expect(feedback.detailText).toBe('Second edit');
        expect(fixture.nativeElement.querySelector('[data-testid="feedback-edit"]')).not.toBeNull();
    });

    it('closes a new card with Done, removing it when it never got content', async () => {
        await openNewCard();
        const canceled = vi.fn();
        const deleted = vi.fn();
        comp.onCancelFeedback.subscribe(canceled);
        comp.onDeleteFeedback.subscribe(deleted);

        comp.closeFeedback();
        expect(canceled).toHaveBeenCalledExactlyOnceWith(1);

        typeComment('Comment');
        comp.closeFeedback();
        expect(canceled).toHaveBeenCalledTimes(2);
        expect(deleted).not.toHaveBeenCalled();

        typeComment('');
        comp.closeFeedback();
        expect(deleted).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ detailText: '', reference: 'file:testFile_line:1' }));
    });

    it('deletes the feedback a new card reported in the same task, before its input follows', async () => {
        await openNewCard();
        const deleted = vi.fn();
        const canceled = vi.fn();
        comp.onDeleteFeedback.subscribe(deleted);
        comp.onCancelFeedback.subscribe(canceled);
        const textarea = fixture.nativeElement.querySelector('[data-testid="feedback-detail"]') as HTMLTextAreaElement;
        textarea.value = 'Comment';
        textarea.dispatchEvent(new Event('input'));

        comp.removeFeedback();

        expect(deleted).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ detailText: 'Comment' }));
        expect(canceled).not.toHaveBeenCalled();
    });

    it('edits automatic feedback on a working copy and saves it as manual feedback', async () => {
        const feedback = automaticFeedback();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        await open(feedback);

        typeComment('Tutor comment');
        expect(feedback.detailText).toBe('Original comment');
        expect(updated).not.toHaveBeenCalled();
        expect(fixture.nativeElement.querySelector('[data-testid="feedback-done"]')).toBeNull();

        fixture.nativeElement.querySelector('[data-testid="feedback-save"]').click();
        await settle();

        expect(updated).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ detailText: 'Tutor comment', type: FeedbackType.MANUAL, reference: 'file:testFile_line:1' }));
        expect(updated.mock.calls[0][0]).not.toBe(feedback);
        expect(feedback.type).toBe(FeedbackType.AUTOMATIC);
        expect(comp.viewOnly()).toBe(true);
    });

    it('drops the working copy of automatic feedback on Cancel', async () => {
        const feedback = automaticFeedback();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        await open(feedback);
        typeComment('Discarded comment');

        fixture.nativeElement.querySelector('[data-testid="feedback-cancel"]').click();
        await settle();

        expect(comp.currentFeedback()).toBe(feedback);
        expect(feedback.detailText).toBe('Original comment');
        expect(comp.viewOnly()).toBe(true);
        expect(updated).not.toHaveBeenCalled();
    });

    it('enables Save for automatic feedback only with content and points', async () => {
        await open(automaticFeedback());
        const save = () => fixture.nativeElement.querySelector('[data-testid="feedback-save"]') as HTMLButtonElement;
        expect(save().disabled).toBe(false);
        sharedCard().onCreditsChange(undefined);
        await settle();
        expect(save().disabled).toBe(true);
        sharedCard().onCreditsChange(2);
        typeComment('');
        await settle();
        expect(save().disabled).toBe(true);
    });

    it('disables Save of automatic feedback once another card used the last application of its linked instruction', async () => {
        const feedback = automaticFeedback();
        await open(feedback);
        selection.toggleArmedInstruction({ id: 7, credits: 2, usageCount: 1 } as GradingInstruction);
        comp.applyArmedInstruction();
        await settle();
        const save = () => fixture.nativeElement.querySelector('[data-testid="feedback-save"]') as HTMLButtonElement;
        expect(comp.currentFeedback().gradingInstruction?.id).toBe(7);
        expect(save().disabled).toBe(false);

        // Another card saves the same instruction first. The working copy's link is not counted until its own Save.
        selection.register({
            appliedInstructionIds: signal<ReadonlySet<number>>(new Set([7])),
            appliedInstructionCounts: signal<ReadonlyMap<number, number>>(new Map([[7, 1]])),
            removableInstructionIds: signal<ReadonlySet<number>>(new Set()),
            applyInstruction: vi.fn(),
            unapplyOneInstruction: vi.fn(),
            unapplyInstruction: vi.fn(),
        });
        await settle();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);

        expect(save().disabled).toBe(true);
        comp.updateFeedback();
        expect(updated).not.toHaveBeenCalled();
        expect(feedback.gradingInstruction).toBeUndefined();
    });

    it('offers to delete manual feedback only, as automatic feedback stays in the assessment', async () => {
        const deleteControl = () => fixture.nativeElement.querySelector('[data-testid="delete-feedback"]');
        fixture.componentRef.setInput('feedback', savedFeedback());
        await settle();
        expect(deleteControl()).not.toBeNull();

        const feedback = automaticFeedback();
        fixture.componentRef.setInput('feedback', feedback);
        await settle();
        expect(deleteControl()).toBeNull();
        comp.editFeedback();
        await settle();
        expect(deleteControl()).toBeNull();

        const deleted = vi.fn();
        const canceled = vi.fn();
        comp.onDeleteFeedback.subscribe(deleted);
        comp.onCancelFeedback.subscribe(canceled);
        comp.removeFeedback();
        expect(deleted).not.toHaveBeenCalled();
        expect(canceled).not.toHaveBeenCalled();
    });

    it('marks an accepted suggestion as adapted once it is edited', async () => {
        const feedback = savedFeedback();
        feedback.text = `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Suggestion title`;
        await open(feedback);
        expect(feedback.text).toBe(`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Suggestion title`);

        typeComment('Edited comment');

        expect(feedback.text).toBe(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Suggestion title`);
    });

    it('reports an unlinked instruction at once, so usage counts do not wait for the debounce', async () => {
        const feedback = savedFeedback();
        feedback.gradingInstruction = { id: 7, credits: 1, feedback: 'Rubric feedback' } as GradingInstruction;
        await open(feedback);
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        vi.useFakeTimers();
        typeComment('Edit');

        feedback.gradingInstruction = undefined;
        sharedCard().instructionUnlinked.emit();

        expect(updated).toHaveBeenCalledTimes(2);
        expect(updated.mock.calls[1][0].gradingInstruction).toBeUndefined();
    });

    it('opens a collapsed manual card and links a dropped instruction at once', async () => {
        const feedback = savedFeedback();
        fixture.componentRef.setInput('feedback', feedback);
        await settle();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        const instruction = { id: 7, credits: 2, feedback: 'Rubric feedback' };
        const event = { preventDefault: vi.fn(), dataTransfer: { getData: () => JSON.stringify(instruction) } } as unknown as Event;

        comp.updateFeedbackOnDrop(event);
        await settle();

        expect(comp.viewOnly()).toBe(false);
        expect(feedback.gradingInstruction?.id).toBe(7);
        expect(updated).toHaveBeenCalledExactlyOnceWith(feedback);
    });

    it('reports a dropped instruction at once even while an earlier edit waits for the debounce', async () => {
        const feedback = savedFeedback();
        await open(feedback);
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        vi.useFakeTimers();
        typeComment('First edit');
        typeComment('Second edit');
        expect(updated).toHaveBeenCalledOnce();
        const event = { preventDefault: vi.fn(), dataTransfer: { getData: () => JSON.stringify({ id: 7, credits: 2 }) } } as unknown as Event;

        comp.updateFeedbackOnDrop(event);

        expect(updated).toHaveBeenCalledTimes(2);
        expect(updated.mock.calls[1][0]).toMatchObject({ detailText: 'Second edit', credits: 2, gradingInstruction: { id: 7 } });
        vi.advanceTimersByTime(INLINE_FEEDBACK_COMMIT_DEBOUNCE_MS);
        expect(updated).toHaveBeenCalledTimes(2);
    });

    it('rechecks the live usage limit before dropping an instruction onto a card', async () => {
        const feedback = savedFeedback();
        fixture.componentRef.setInput('feedback', feedback);
        await settle();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        const instruction = { id: 7, credits: 2, usageCount: 1 } as GradingInstruction;
        vi.spyOn(selection, 'canApplyInstruction').mockReturnValue(false);
        const update = vi.spyOn(TestBed.inject(StructuredGradingCriterionService), 'updateFeedbackWithStructuredGradingInstructionEvent');
        const event = { preventDefault: vi.fn(), dataTransfer: { getData: () => JSON.stringify(instruction) } } as unknown as Event;

        comp.updateFeedbackOnDrop(event);

        expect(selection.canApplyInstruction).toHaveBeenCalledWith(instruction);
        expect(update).toHaveReturnedWith(false);
        expect(feedback).toEqual(savedFeedback());
        expect(comp.viewOnly()).toBe(true);
        expect(updated).not.toHaveBeenCalled();
    });

    it('applies an armed instruction to the working copy of automatic feedback only', async () => {
        const feedback = automaticFeedback();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        await open(feedback);
        selection.toggleArmedInstruction({ id: 7, credits: 2, feedback: 'Instruction feedback' } as GradingInstruction);

        comp.applyArmedInstruction();
        await settle();

        expect(feedback.gradingInstruction).toBeUndefined();
        expect(comp.currentFeedback().gradingInstruction?.id).toBe(7);
        expect(updated).not.toHaveBeenCalled();
        comp.cancelFeedback();
        expect(comp.currentFeedback()).toBe(feedback);
    });

    it('keeps the suggestion title editor visible after clearing its title', async () => {
        const feedback = savedFeedback();
        feedback.text = `${FEEDBACK_SUGGESTION_IDENTIFIER}Suggestion title`;
        await open(feedback);

        const title = fixture.nativeElement.querySelector('.unified-feedback-title-input') as HTMLTextAreaElement;
        title.value = '';
        title.dispatchEvent(new Event('input', { bubbles: true }));
        await settle();
        expect(fixture.nativeElement.querySelector('.unified-feedback-title-input')).not.toBeNull();

        title.value = 'Replacement title';
        title.dispatchEvent(new Event('input', { bubbles: true }));
        await settle();
        expect(comp.currentFeedback().text).toBe(`${FEEDBACK_SUGGESTION_IDENTIFIER}Replacement title`);
    });

    it('lets assessment shortcuts reach the assessment while stopping other card keys', async () => {
        await open(savedFeedback());
        const bubbled = vi.fn();
        fixture.nativeElement.addEventListener('keydown', bubbled);
        const textarea = fixture.nativeElement.querySelector('[data-testid="feedback-detail"]') as HTMLTextAreaElement;
        for (const init of [
            { key: 's', ctrlKey: true },
            { key: 'Enter', ctrlKey: true },
            { key: 'ArrowRight', ctrlKey: true, shiftKey: true },
        ]) {
            textarea.dispatchEvent(new KeyboardEvent('keydown', { ...init, bubbles: true }));
        }
        expect(bubbled).toHaveBeenCalledTimes(3);

        textarea.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
        expect(bubbled).toHaveBeenCalledTimes(3);

        const doneButton = fixture.nativeElement.querySelector('[data-testid="feedback-done"]') as HTMLButtonElement;
        doneButton.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true, bubbles: true }));
        expect(bubbled).toHaveBeenCalledTimes(4);
        doneButton.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        expect(bubbled).toHaveBeenCalledTimes(4);
    });

    it('observes the detail textarea when an existing card opens and its width shrinks', async () => {
        let callback: ResizeObserverCallback | undefined;
        const observed: Element[] = [];
        class ResizeObserverMock {
            constructor(observerCallback: ResizeObserverCallback) {
                callback = observerCallback;
            }
            observe(element: Element) {
                observed.push(element);
            }
            disconnect() {}
        }
        global.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;

        const feedback = savedFeedback();
        fixture.componentRef.setInput('feedback', feedback);
        await settle();
        expect(fixture.nativeElement.querySelector('[data-testid="feedback-detail"]')).toBeNull();
        comp.editFeedback();
        await settle();

        const textarea = fixture.nativeElement.querySelector('[data-testid="feedback-detail"]') as HTMLTextAreaElement;
        expect(observed).toContain(textarea);
        const autogrow = vi.spyOn(sharedCard() as unknown as { autogrowDetailTextarea: () => void }, 'autogrowDetailTextarea');
        callback?.([{ target: textarea, contentRect: { width: 80 } } as unknown as ResizeObserverEntry], {} as ResizeObserver);
        expect(autogrow).toHaveBeenCalledOnce();
    });

    it('renders linked criteria and student-facing feedback without the hidden old title', async () => {
        const feedback = savedFeedback();
        feedback.text = 'Hidden old title';
        feedback.gradingInstruction = { id: 7, credits: 1, feedback: 'Student-facing text' } as GradingInstruction;
        fixture.componentRef.setInput('gradingCriteria', [{ title: 'Criterion title', structuredGradingInstructions: [feedback.gradingInstruction] }]);
        fixture.componentRef.setInput('feedback', feedback);
        await settle();
        expect(fixture.nativeElement.textContent).toContain('Criterion title');
        expect(fixture.nativeElement.querySelector('[data-testid="unified-feedback-text"]').textContent).toContain('Student-facing text');
        expect(fixture.nativeElement.textContent).not.toContain('Hidden old title');
    });

    it('does not offer mutation controls in read-only mode', async () => {
        fixture.componentRef.setInput('readOnly', true);
        fixture.componentRef.setInput('feedback', savedFeedback());
        await settle();
        expect(fixture.nativeElement.querySelector('button')).toBeNull();
        const update = vi.fn();
        comp.onUpdateFeedback.subscribe(update);
        comp.updateFeedback();
        comp.editFeedback();
        expect(update).not.toHaveBeenCalled();
        expect(comp.viewOnly()).toBe(true);
    });

    it('reports a pending change when the card is destroyed, and nothing after that', async () => {
        await open(savedFeedback());
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);
        vi.useFakeTimers();
        typeComment('First edit');
        typeComment('Second edit');

        fixture.destroy();
        vi.advanceTimersByTime(INLINE_FEEDBACK_COMMIT_DEBOUNCE_MS);

        expect(updated).toHaveBeenCalledTimes(2);
        expect(updated.mock.calls[1][0]).toMatchObject({ detailText: 'Second edit' });
    });

    it('ignores a drop without instruction data', () => {
        const update = vi.spyOn(TestBed.inject(StructuredGradingCriterionService), 'updateFeedbackWithStructuredGradingInstructionEvent');
        const event = new Event('drop');
        comp.updateFeedbackOnDrop(event);
        expect(update).toHaveBeenCalledWith(comp.currentFeedback(), event);
    });

    it('references the whole range of a new card opened on several lines and names it', async () => {
        fixture.componentRef.setInput('codeLineEnd', 4);
        await openNewCard();
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);

        typeComment('Extract this block');

        expect(updated).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ reference: 'file:testFile_line:1-4' }));
        expect(fixture.nativeElement.querySelector('.unified-feedback-reference-text')?.textContent).toContain('artemisApp.programmingAssessment.lineRange');
    });

    it('keeps the range of an automatic feedback that is saved as manual feedback', async () => {
        const feedback = automaticFeedback();
        feedback.reference = 'file:testFile_line:1-5';
        await open(feedback);
        const updated = vi.fn();
        comp.onUpdateFeedback.subscribe(updated);

        comp.updateFeedback();

        expect(updated).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ type: FeedbackType.MANUAL, reference: 'file:testFile_line:1-5' }));
    });

    it('names the line of a feedback on a single line', async () => {
        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');
        fixture.componentRef.setInput('feedback', savedFeedback());
        await settle();

        expect(fixture.nativeElement.querySelector('.unified-feedback-reference-text')?.textContent?.trim()).toBe('artemisApp.programmingAssessment.line');
        expect(instant).toHaveBeenCalledWith('artemisApp.programmingAssessment.line', { line: 2 });
    });

    it('lets the tutor title a manual feedback and shows the title on the closed card', async () => {
        const feedback = savedFeedback();
        await open(feedback);
        const title = fixture.nativeElement.querySelector('.unified-feedback-title-input') as HTMLTextAreaElement;

        title.value = 'Loop never ends';
        title.dispatchEvent(new Event('input', { bubbles: true }));
        comp.closeFeedback();
        await settle();

        expect(feedback.text).toBe('Loop never ends');
        expect(fixture.nativeElement.querySelector('.unified-feedback-title')?.textContent).toContain('Loop never ends');
    });
});
