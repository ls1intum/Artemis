import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockProvider } from 'ng-mocks';
import { By } from '@angular/platform-browser';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { UnreferencedFeedbackDetailComponent } from 'app/assessment/manage/unreferenced-feedback-detail/unreferenced-feedback-detail.component';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { FeedbackService } from 'app/exercise/feedback/services/feedback.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';

describe('Unreferenced Feedback Detail Component', () => {
    let comp: UnreferencedFeedbackDetailComponent;
    let fixture: ComponentFixture<UnreferencedFeedbackDetailComponent>;
    let feedbackService: FeedbackService;
    let sgiService: StructuredGradingCriterionService;

    beforeEach(() => {
        return TestBed.configureTestingModule({
            providers: [
                MockProvider(StructuredGradingCriterionService),
                MockProvider(FeedbackService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: TumAetUiDialogService, useClass: MockDialogService },
            ],
        })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(UnreferencedFeedbackDetailComponent);
                comp = fixture.componentInstance;
                fixture.componentRef.setInput('readOnly', false);
                feedbackService = TestBed.inject(FeedbackService);
                sgiService = TestBed.inject(StructuredGradingCriterionService);
            });
    });

    it('should render with its required inputs', () => {
        fixture.componentRef.setInput('feedback', { id: 1, detailText: 'some feedback' } as Feedback);
        fixture.componentRef.setInput('resultId', 1);
        fixture.componentRef.setInput('readOnly', false);

        expect(() => fixture.detectChanges()).not.toThrow();
    });

    it('should emit the feedback when the card removes its link to a grading instruction', () => {
        const feedback = { id: 1, text: 'Missing null check', detailText: '', credits: 2, gradingInstruction: { id: 3, credits: 2 } as GradingInstruction } as Feedback;
        fixture.componentRef.setInput('feedback', feedback);
        fixture.componentRef.setInput('resultId', 1);
        fixture.componentRef.setInput('readOnly', false);
        fixture.detectChanges();
        const emitSpy = vi.spyOn(comp.onFeedbackChange, 'emit');

        fixture.debugElement.query((element) => element.name === 'jhi-grading-instruction-link-icon').componentInstance.removeLink();

        expect(feedback.gradingInstruction).toBeUndefined();
        expect(emitSpy).toHaveBeenCalledExactlyOnceWith(feedback);
    });

    it('hands the score accuracy of the course to the points rounding of the feedback card', () => {
        fixture.componentRef.setInput('feedback', { id: 1, detailText: 'some feedback' } as Feedback);
        fixture.componentRef.setInput('resultId', 1);
        fixture.componentRef.setInput('course', { accuracyOfScores: 2 });
        fixture.detectChanges();

        const card = fixture.debugElement.query(By.directive(UnifiedFeedbackComponent)).componentInstance as UnifiedFeedbackComponent;
        expect(card.scoreAccuracy()).toBe(2);
    });

    it('should call getLongFeedbackText on init if feedback has long text', async () => {
        const feedbackId = 42;
        const exampleText = 'This is a long feedback text';

        fixture.componentRef.setInput('feedback', { id: feedbackId, hasLongFeedbackText: true } as Feedback);
        fixture.componentRef.setInput('resultId', 1);
        const getLongFeedbackTextSpy = vi.spyOn(feedbackService, 'getLongFeedbackText').mockResolvedValue(exampleText);

        comp.ngOnInit();
        expect(getLongFeedbackTextSpy).toHaveBeenCalledWith(feedbackId);
    });

    it('should clear hasLongFeedbackText on the hydrated clone so a remount does not refetch indefinitely', async () => {
        const feedbackId = 42;
        const exampleText = 'This is a long feedback text';

        fixture.componentRef.setInput('feedback', { id: feedbackId, hasLongFeedbackText: true } as Feedback);
        fixture.componentRef.setInput('resultId', 1);
        const getLongFeedbackTextSpy = vi.spyOn(feedbackService, 'getLongFeedbackText').mockResolvedValue(exampleText);

        await comp.loadLongFeedback();

        expect(comp.feedback().hasLongFeedbackText).toBeFalsy();
        expect(comp.feedback().detailText).toBe(exampleText);

        // Simulate the parent remounting the component with the hydrated feedback it just received.
        fixture.componentRef.setInput('feedback', comp.feedback());
        await comp.loadLongFeedback();

        expect(getLongFeedbackTextSpy).toHaveBeenCalledOnce();
    });

    it('does not apply an armed grading instruction to feature bonus feedback', () => {
        fixture.componentRef.setInput('feedback', { featureBonusPoints: 5, credits: 0 } as Feedback);
        const applyInstruction = vi.spyOn(sgiService, 'applyArmedInstructionToFeedback');

        comp.applyArmedInstruction();

        expect(applyInstruction).not.toHaveBeenCalled();
    });

    it('ignores a grading instruction dropped on feature bonus feedback', () => {
        fixture.componentRef.setInput('feedback', { featureBonusPoints: 5, credits: 0 } as Feedback);
        const update = vi.spyOn(sgiService, 'updateFeedbackWithStructuredGradingInstructionEvent');
        const change = vi.spyOn(comp.onFeedbackChange, 'emit');

        comp.updateFeedbackOnDrop(new Event('drop'));

        expect(update).not.toHaveBeenCalled();
        expect(change).not.toHaveBeenCalled();
    });

    it('stores points of a feature bonus as its amount and keeps its credits at 0', () => {
        fixture.componentRef.setInput('feedback', { featureBonusPoints: 5, credits: 0 } as Feedback);
        const change = vi.spyOn(comp.onFeedbackChange, 'emit');

        comp.updatePoints(3);
        expect(comp.feedback().featureBonusPoints).toBe(3);
        expect(comp.feedback().credits).toBe(0);

        comp.updatePoints(undefined);
        expect(comp.feedback().featureBonusPoints).toBe(0);
        expect(change).toHaveBeenCalledTimes(2);
    });

    it('stores points of regular feedback as its credits', () => {
        fixture.componentRef.setInput('feedback', { credits: 1 } as Feedback);
        const change = vi.spyOn(comp.onFeedbackChange, 'emit');

        comp.updatePoints(2.5);

        expect(comp.feedback().credits).toBe(2.5);
        expect(comp.feedback().featureBonusPoints).toBeUndefined();
        expect(change).toHaveBeenCalledOnce();
    });

    it('should update feedback with SGI and emit to parent', () => {
        const instruction: GradingInstruction = { id: 1, credits: 2, feedback: 'test', gradingScale: 'good', instructionDescription: 'description of instruction', usageCount: 0 };
        const feedback = {
            id: 1,
            detailText: 'feedback1',
            credits: 1.5,
        } as Feedback;
        fixture.componentRef.setInput('feedback', feedback);

        // Mock the service to update the feedback with the instruction
        const serviceSpy = vi.spyOn(sgiService, 'updateFeedbackWithStructuredGradingInstructionEvent').mockImplementation((currentFeedback) => {
            currentFeedback.gradingInstruction = instruction;
            currentFeedback.credits = instruction.credits;
            return true;
        });

        // Spy on the component's output to verify it emits the change
        const emitSpy = vi.spyOn(comp.onFeedbackChange, 'emit');

        comp.updateFeedbackOnDrop(new Event(''));

        // Verify the service was called
        expect(serviceSpy).toHaveBeenCalledOnce();

        // Verify the component emitted the feedback change
        expect(emitSpy).toHaveBeenCalledOnce();
    });

    it('should show the linked criterion at once when a grading instruction is dropped onto a card whose link was removed', () => {
        const instruction: GradingInstruction = { id: 1, credits: 2, feedback: 'test', gradingScale: 'good', instructionDescription: 'description of instruction', usageCount: 0 };
        fixture.componentRef.setInput('feedback', { id: 1, detailText: 'feedback1', credits: 2, gradingInstruction: instruction } as Feedback);
        fixture.componentRef.setInput('resultId', 1);
        fixture.componentRef.setInput('readOnly', false);
        fixture.detectChanges();
        const card = fixture.debugElement.query((element) => element.name === 'jhi-unified-feedback');
        card.query((element) => element.name === 'jhi-grading-instruction-link-icon').componentInstance.removeLink();
        fixture.detectChanges();
        expect(card.nativeElement.querySelector('[data-testid="linked-criterion"]')).toBeNull();

        // Same credits as before, so no input of the card changes: only the drop itself can refresh it.
        vi.spyOn(sgiService, 'updateFeedbackWithStructuredGradingInstructionEvent').mockImplementation((currentFeedback) => {
            currentFeedback.gradingInstruction = instruction;
            currentFeedback.credits = instruction.credits;
            return true;
        });
        card.nativeElement.dispatchEvent(new Event('drop', { bubbles: true }));
        fixture.detectChanges();

        expect(card.nativeElement.querySelector('[data-testid="linked-criterion"]')).not.toBeNull();
    });

    it('stops read-only drops without changing feedback or emitting events', () => {
        const feedback = { id: 1, detailText: 'Original', credits: 1.5 } as Feedback;
        fixture.componentRef.setInput('feedback', feedback);
        fixture.componentRef.setInput('readOnly', true);
        const update = vi.spyOn(sgiService, 'updateFeedbackWithStructuredGradingInstructionEvent');
        const change = vi.spyOn(comp.onFeedbackChange, 'emit');
        const deletion = vi.spyOn(comp.onFeedbackDelete, 'emit');
        const event = new Event('drop', { bubbles: true });
        const stop = vi.spyOn(event, 'stopPropagation');

        comp.updateFeedbackOnDrop(event);

        expect(stop).toHaveBeenCalledOnce();
        expect(update).not.toHaveBeenCalled();
        expect(comp.feedback()).toEqual({ id: 1, detailText: 'Original', credits: 1.5 });
        expect(change).not.toHaveBeenCalled();
        expect(deletion).not.toHaveBeenCalled();
    });

    it('should mark an accepted suggestion as adapted when a grading instruction is dropped onto it', () => {
        const instruction: GradingInstruction = { id: 1, credits: 2, feedback: 'test', gradingScale: 'good', instructionDescription: 'description of instruction', usageCount: 0 };
        const feedback = {
            id: 1,
            text: 'FeedbackSuggestion:accepted:Missing null check',
            detailText: 'feedback1',
            credits: 1.5,
        } as Feedback;
        fixture.componentRef.setInput('feedback', feedback);

        vi.spyOn(sgiService, 'updateFeedbackWithStructuredGradingInstructionEvent').mockImplementation((currentFeedback) => {
            currentFeedback.gradingInstruction = instruction;
            currentFeedback.credits = instruction.credits;
            return true;
        });
        const emitSpy = vi.spyOn(comp.onFeedbackChange, 'emit');

        comp.updateFeedbackOnDrop(new Event(''));

        expect(emitSpy).toHaveBeenCalledWith(expect.objectContaining({ text: 'FeedbackSuggestion:adapted:Missing null check' }));
        expect(comp.feedback().text).toBe('FeedbackSuggestion:adapted:Missing null check');
    });

    it('exposes delete() as the sole deletion entry point for the unified feedback card', () => {
        fixture.componentRef.setInput('feedback', { id: 1, detailText: 'feedback1', credits: 1.5 } as Feedback);
        const emitSpy = vi.spyOn(comp.onFeedbackDelete, 'emit');

        comp.delete();

        expect(emitSpy).toHaveBeenCalledOnce();
        expect(emitSpy).toHaveBeenCalledWith(comp.feedback());
    });

    it('should mark automatic feedback as AUTOMATIC_ADAPTED when modified, without touching the suggestion badge text', () => {
        fixture.componentRef.setInput('feedback', {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            text: 'FeedbackSuggestion:accepted:feedback1',
            detailText: 'feedback1',
            credits: 1.5,
        } as Feedback);
        const emitSpy = vi.spyOn(comp.onFeedbackChange, 'emit');
        comp.emitChanges();
        expect(emitSpy).toHaveBeenCalledWith({
            id: 1,
            type: FeedbackType.AUTOMATIC_ADAPTED,
            text: 'FeedbackSuggestion:accepted:feedback1',
            detailText: 'feedback1',
            credits: 1.5,
        } as Feedback);
    });
});
