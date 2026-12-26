import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ErrorHandler } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TextBlockAssessmentCardComponent } from 'app/text/manage/assess/textblock-assessment-card/text-block-assessment-card.component';
import { TextBlockFeedbackEditorComponent } from 'app/text/manage/assess/textblock-feedback-editor/text-block-feedback-editor.component';
import { TextBlockRef } from 'app/text/shared/entities/text-block-ref.model';
import { By } from '@angular/platform-browser';
import { MockProvider } from 'ng-mocks';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { TextBlock, TextBlockType } from 'app/text/shared/entities/text-block.model';
import { TextAssessmentEventType } from 'app/text/shared/entities/text-assesment-event.model';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { TextAssessmentAnalytics } from 'app/text/manage/assess/analytics/text-assessment-analytics.service';
import { TextAssessmentService } from 'app/text/manage/assess/service/text-assessment.service';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { TranslateService } from '@ngx-translate/core';
import { ActivatedRoute } from '@angular/router';

/**
 * Test suite for TextBlockAssessmentCardComponent.
 * Tests component creation, selection behavior, autofocus functionality,
 * text block display, feedback editor integration, and assessment event tracking.
 */
describe('TextblockAssessmentCardComponent', () => {
    let component: TextBlockAssessmentCardComponent;
    let fixture: ComponentFixture<TextBlockAssessmentCardComponent>;

    /**
     * Re-applies a (possibly mutated) TextBlockRef to the required signal input under a fresh object
     * identity and runs change detection. Mutating the object held by a signal input in place does not
     * notify the signal in Angular's zoneless reactivity model, so dependent template bindings would
     * otherwise not re-render. Cloning preserves the mutated state while changing the reference.
     */
    function reapplyTextBlockRef(textBlockRef: TextBlockRef): void {
        const clone: TextBlockRef = Object.assign(Object.create(Object.getPrototypeOf(textBlockRef)), textBlockRef);
        fixture.componentRef.setInput('textBlockRef', clone);
        fixture.changeDetectorRef.detectChanges();
    }

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [TextBlockAssessmentCardComponent],
            providers: [
                StructuredGradingCriterionService,
                MockProvider(TextAssessmentAnalytics),
                MockProvider(TextAssessmentService),
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({ id: 123 }) },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(TextBlockAssessmentCardComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('textBlockRef', TextBlockRef.new());
        fixture.detectChanges();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    describe('structured grading instruction drops', () => {
        function instructionDrop(): Event {
            const instruction = new GradingInstruction();
            instruction.id = 42;
            instruction.credits = 2;
            instruction.feedback = 'A correct explanation';
            const event = new Event('drop', { bubbles: true, cancelable: true });
            Object.defineProperty(event, 'dataTransfer', {
                value: { getData: (format: string) => (format === 'text/plain' ? JSON.stringify(instruction) : '') },
            });
            return event;
        }

        it('ignores an instruction dropped onto a non-selectable block', () => {
            const textBlockRef = TextBlockRef.new();
            textBlockRef.selectable = false;
            fixture.componentRef.setInput('textBlockRef', textBlockRef);
            fixture.detectChanges();
            const updateFeedback = vi.spyOn(TestBed.inject(StructuredGradingCriterionService), 'updateFeedbackWithStructuredGradingInstructionEvent');
            const selections: (TextBlockRef | undefined)[] = [];
            const changes: TextBlockRef[] = [];
            component.didSelect.subscribe((ref) => selections.push(ref));
            component.didChange.subscribe((ref) => changes.push(ref));
            const event = instructionDrop();

            fixture.nativeElement.querySelector('span').dispatchEvent(event);

            expect(updateFeedback).not.toHaveBeenCalled();
            expect(selections).toEqual([]);
            expect(changes).toEqual([]);
            expect(textBlockRef.feedback).toBeUndefined();
            expect(event.defaultPrevented).toBe(false);
        });

        it('applies a dropped instruction through the grading service and emits the updated block', () => {
            vi.useFakeTimers();
            try {
                const textBlockRef = TextBlockRef.new();
                textBlockRef.initFeedback();
                fixture.componentRef.setInput('textBlockRef', textBlockRef);
                fixture.detectChanges();
                const updateFeedback = vi.spyOn(TestBed.inject(StructuredGradingCriterionService), 'updateFeedbackWithStructuredGradingInstructionEvent');
                const selections: (TextBlockRef | undefined)[] = [];
                const changes: TextBlockRef[] = [];
                component.didSelect.subscribe((ref) => selections.push(ref));
                component.didChange.subscribe((ref) => changes.push(ref));
                const event = instructionDrop();

                fixture.nativeElement.querySelector('span').dispatchEvent(event);

                expect(updateFeedback).toHaveBeenCalledExactlyOnceWith(textBlockRef.feedback, event);
                expect(selections).toEqual([textBlockRef]);
                expect(changes).toEqual([textBlockRef]);
                expect(changes[0]).toBe(textBlockRef);
                expect(changes[0].feedback?.gradingInstruction).toMatchObject({ id: 42, credits: 2, feedback: 'A correct explanation' });
                expect(changes[0].feedback?.credits).toBe(2);
                expect(event.defaultPrevented).toBe(true);
            } finally {
                vi.clearAllTimers();
                vi.useRealTimers();
            }
        });

        it('still emits a change when a selectable read-only block has no feedback to update', () => {
            const textBlockRef = TextBlockRef.new();
            fixture.componentRef.setInput('textBlockRef', textBlockRef);
            fixture.componentRef.setInput('readOnly', true);
            fixture.detectChanges();
            const updateFeedback = vi.spyOn(TestBed.inject(StructuredGradingCriterionService), 'updateFeedbackWithStructuredGradingInstructionEvent');
            const changes: TextBlockRef[] = [];
            component.didChange.subscribe((ref) => changes.push(ref));

            fixture.nativeElement.querySelector('span').dispatchEvent(instructionDrop());

            expect(updateFeedback).not.toHaveBeenCalled();
            expect(textBlockRef.feedback).toBeUndefined();
            expect(changes).toEqual([textBlockRef]);
            expect(changes[0]).toBe(textBlockRef);
        });
    });

    it('cannot be selected in readOnly mode', () => {
        fixture.componentRef.setInput('readOnly', true);
        fixture.changeDetectorRef.detectChanges();
        const selectSpy = vi.spyOn(component.didSelect, 'emit');
        component.select();
        expect(selectSpy).not.toHaveBeenCalled();
    });

    it.each([
        { readOnly: true, selectable: true },
        { readOnly: false, selectable: false },
        { readOnly: true, selectable: false },
    ])('should not expose an inactive block as a button ($readOnly, $selectable)', ({ readOnly, selectable }) => {
        const textBlockRef = TextBlockRef.new();
        textBlockRef.selectable = selectable;
        fixture.componentRef.setInput('textBlockRef', textBlockRef);
        fixture.componentRef.setInput('readOnly', readOnly);
        fixture.detectChanges();
        const block = fixture.nativeElement.querySelector('span') as HTMLElement;
        const select = vi.spyOn(component, 'select');
        const didSelect = vi.spyOn(component.didSelect, 'emit');

        expect(block.hasAttribute('role')).toBe(false);
        expect(block.hasAttribute('aria-pressed')).toBe(false);
        expect(block.tabIndex).toBe(-1);
        for (const [type, key] of [
            ['keydown', 'Enter'],
            ['keydown', ' '],
            ['keyup', ' '],
        ]) {
            const event = new KeyboardEvent(type, { key, bubbles: true, cancelable: true });
            block.dispatchEvent(event);
            expect(event.defaultPrevented).toBe(false);
        }
        expect(select).not.toHaveBeenCalled();
        expect(didSelect).not.toHaveBeenCalled();
    });

    it('should expose a selectable block as a button and select once on Space release', () => {
        vi.useFakeTimers();
        try {
            const block = fixture.nativeElement.querySelector('span') as HTMLElement;
            const didSelect = vi.spyOn(component.didSelect, 'emit');
            expect(block.getAttribute('role')).toBe('button');
            expect(block.tabIndex).toBe(0);
            for (const repeat of [false, true, true]) {
                const event = new KeyboardEvent('keydown', { key: ' ', repeat, bubbles: true, cancelable: true });
                block.dispatchEvent(event);
                expect(event.defaultPrevented).toBe(true);
            }
            expect(didSelect).not.toHaveBeenCalled();
            block.dispatchEvent(new KeyboardEvent('keyup', { key: ' ', bubbles: true }));
            expect(didSelect).toHaveBeenCalledExactlyOnceWith(component.textBlockRef());
            block.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
            expect(didSelect).toHaveBeenCalledTimes(2);
        } finally {
            vi.clearAllTimers();
            vi.useRealTimers();
        }
    });

    it('should select and emit when autofocus is enabled', () => {
        fixture.componentRef.setInput('readOnly', false);
        const textBlockRef = TextBlockRef.new();
        textBlockRef.selectable = true;
        textBlockRef.feedback = {
            type: FeedbackType.MANUAL,
        };
        fixture.componentRef.setInput('textBlockRef', textBlockRef);
        fixture.componentRef.setInput('selected', false);
        fixture.changeDetectorRef.detectChanges();

        const didSelectSpy = vi.spyOn(component.didSelect, 'emit');
        component.select(true);
        fixture.changeDetectorRef.detectChanges();

        expect(didSelectSpy).toHaveBeenCalledWith(textBlockRef);
    });

    it('should focus the feedback editor once it is rendered when focusFeedback is set', async () => {
        const textBlockRef = TextBlockRef.new();
        textBlockRef.initFeedback();
        fixture.componentRef.setInput('textBlockRef', textBlockRef);
        fixture.detectChanges();
        const focusSpy = vi.spyOn(fixture.debugElement.query(By.directive(TextBlockFeedbackEditorComponent)).componentInstance, 'focus');
        const handledSpy = vi.spyOn(component.didHandleFocusFeedback, 'emit');
        expect(focusSpy).not.toHaveBeenCalled();

        fixture.componentRef.setInput('focusFeedback', true);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(focusSpy).toHaveBeenCalledOnce();
        expect(handledSpy).toHaveBeenCalledExactlyOnceWith(textBlockRef);
    });

    it('should not focus the feedback editor when focusFeedback is set on a read-only card', async () => {
        const textBlockRef = TextBlockRef.new();
        textBlockRef.initFeedback();
        fixture.componentRef.setInput('textBlockRef', textBlockRef);
        fixture.componentRef.setInput('readOnly', true);
        fixture.detectChanges();
        const focusSpy = vi.spyOn(fixture.debugElement.query(By.directive(TextBlockFeedbackEditorComponent)).componentInstance, 'focus');
        const handledSpy = vi.spyOn(component.didHandleFocusFeedback, 'emit');

        fixture.componentRef.setInput('focusFeedback', true);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(focusSpy).not.toHaveBeenCalled();
        // the request is used up, so it cannot move the focus once the card becomes editable again
        expect(handledSpy).toHaveBeenCalledExactlyOnceWith(textBlockRef);
    });

    it('should hand over the focus request without an error when the card has no feedback editor', async () => {
        const handleErrorSpy = vi.spyOn(TestBed.inject(ErrorHandler), 'handleError');
        const textBlockRef = TextBlockRef.new();
        fixture.componentRef.setInput('textBlockRef', textBlockRef);
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.directive(TextBlockFeedbackEditorComponent))).toBeNull();
        const handledSpy = vi.spyOn(component.didHandleFocusFeedback, 'emit');

        fixture.componentRef.setInput('focusFeedback', true);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(handleErrorSpy).not.toHaveBeenCalled();
        expect(handledSpy).toHaveBeenCalledExactlyOnceWith(textBlockRef);
    });

    it('should expose selected state only while the block is interactive', () => {
        const textBlockRef = TextBlockRef.new();
        textBlockRef.initFeedback();
        fixture.componentRef.setInput('textBlockRef', textBlockRef);
        fixture.detectChanges();
        const block = fixture.nativeElement.querySelector('span') as HTMLElement;
        expect(block.getAttribute('aria-pressed')).toBe('false');

        fixture.componentRef.setInput('selected', true);
        fixture.detectChanges();
        expect(block.getAttribute('aria-pressed')).toBe('true');

        fixture.componentRef.setInput('readOnly', true);
        fixture.detectChanges();
        expect(block.hasAttribute('aria-pressed')).toBe(false);

        fixture.componentRef.setInput('readOnly', false);
        textBlockRef.selectable = false;
        reapplyTextBlockRef(textBlockRef);
        expect(block.hasAttribute('aria-pressed')).toBe(false);

        textBlockRef.selectable = true;
        reapplyTextBlockRef(textBlockRef);
        expect(block.getAttribute('aria-pressed')).toBe('true');
    });

    it('should show text block', () => {
        const loremIpsum = 'Lorem Ipsum';
        const textBlockRef = component.textBlockRef();
        textBlockRef.block!.text = loremIpsum;
        // Re-apply the mutated ref under a fresh identity: mutating the object held by the signal
        // input in place no longer triggers change detection in Angular's zoneless reactivity model.
        reapplyTextBlockRef(textBlockRef);

        const compiled = fixture.debugElement.nativeElement;
        expect(compiled.querySelector('span').textContent).toEqual(loremIpsum);
    });

    it('should only show Feedback Editor if Feedback is set', () => {
        let element = fixture.debugElement.query(By.directive(TextBlockFeedbackEditorComponent));
        expect(element).toBeFalsy();

        const textBlockRef = component.textBlockRef();
        textBlockRef.initFeedback();
        textBlockRef.feedback!.gradingInstruction = new GradingInstruction();
        textBlockRef.feedback!.gradingInstruction!.usageCount = 0;
        reapplyTextBlockRef(textBlockRef);

        element = fixture.debugElement.query(By.directive(TextBlockFeedbackEditorComponent));
        expect(element).toBeTruthy();
    });

    it('should delete feedback', () => {
        const textBlockRef = component.textBlockRef();
        textBlockRef.initFeedback();
        reapplyTextBlockRef(textBlockRef);

        vi.spyOn(component.didDelete, 'emit');
        const feedbackEditor = fixture.debugElement.query(By.directive(TextBlockFeedbackEditorComponent));
        const feedbackEditorComponent = feedbackEditor.componentInstance as TextBlockFeedbackEditorComponent;
        feedbackEditorComponent.dismiss();

        expect(component.textBlockRef().feedback).toBeUndefined();
        expect(component.didDelete.emit).toHaveBeenCalledOnce();
        expect(component.didDelete.emit).toHaveBeenCalledWith(component.textBlockRef());
    });

    it('should delete feedback but not emit delete event when textblock is undeletable', () => {
        const textBlockRef = component.textBlockRef();
        textBlockRef.initFeedback();
        textBlockRef.deletable = false;
        reapplyTextBlockRef(textBlockRef);

        vi.spyOn(component.didDelete, 'emit');
        const feedbackEditor = fixture.debugElement.query(By.directive(TextBlockFeedbackEditorComponent));
        const feedbackEditorComponent = feedbackEditor.componentInstance as TextBlockFeedbackEditorComponent;
        feedbackEditorComponent.dismiss();

        expect(component.textBlockRef().feedback).toBeUndefined();
        expect(component.didDelete.emit).not.toHaveBeenCalled();
    });

    it('should confirm feedback deletion from a real DOM click without bubbling into select()', () => {
        const textBlockRef = component.textBlockRef();
        textBlockRef.initFeedback();
        reapplyTextBlockRef(textBlockRef);

        const deleteButton = fixture.debugElement.nativeElement.querySelector('[data-testid="delete-feedback"] button') as HTMLButtonElement;
        expect(deleteButton).toBeTruthy();
        deleteButton.click();
        expect(component.textBlockRef().feedback).toBeDefined();
        deleteButton.click();
        fixture.changeDetectorRef.detectChanges();

        expect(component.textBlockRef().feedback).toBeUndefined();
    });

    it('should ask again for the deletion once the pointer has left the delete control', () => {
        const textBlockRef = component.textBlockRef();
        textBlockRef.initFeedback();
        reapplyTextBlockRef(textBlockRef);
        const deleteButton = fixture.debugElement.nativeElement.querySelector('[data-testid="delete-feedback"] button') as HTMLButtonElement;

        deleteButton.click();
        deleteButton.dispatchEvent(new MouseEvent('mouseleave'));
        fixture.changeDetectorRef.detectChanges();
        deleteButton.click();
        fixture.changeDetectorRef.detectChanges();

        // Leaving reset the confirmation, so the second click only asked again
        expect(component.textBlockRef().feedback).toBeDefined();
        deleteButton.click();
        fixture.changeDetectorRef.detectChanges();
        expect(component.textBlockRef().feedback).toBeUndefined();
    });

    it('should send assessment event when selecting automatic text block', () => {
        fixture.componentRef.setInput('selected', false);
        component.textBlockRef().feedback = {
            type: FeedbackType.MANUAL,
        };
        //@ts-ignore
        const sendAssessmentEvent = vi.spyOn<any, any>(component.textAssessmentAnalytics, 'sendAssessmentEvent');
        component.select();
        fixture.changeDetectorRef.detectChanges();
        expect(sendAssessmentEvent).toHaveBeenCalledWith(TextAssessmentEventType.ADD_FEEDBACK_AUTOMATICALLY_SELECTED_BLOCK, FeedbackType.MANUAL, TextBlockType.AUTOMATIC);
    });

    /**
     * Deleting feedback from an automatic text block, i.e. a line of the submission, used to be impossible: the click on the
     * close control bubbled to the editor host, whose `(click)="select(false)"` calls `TextBlockRef.initFeedback()` and
     * re-created the feedback that `unselect()` had just removed. A manual block hid the problem, because it is additionally
     * removed from the list via `didDelete`.
     *
     * The click has to go through the DOM: calling `dismiss()` on the editor directly never bubbles, which is why the
     * existing tests above did not catch this.
     */
    it('should delete the feedback of an automatic text block after confirming the close control', () => {
        const block = new TextBlock();
        block.type = TextBlockType.AUTOMATIC;
        block.text = 'a line of the submission';
        const textBlockRef = new TextBlockRef(block, { type: FeedbackType.MANUAL, credits: 0, detailText: '' });
        fixture.componentRef.setInput('textBlockRef', textBlockRef);
        fixture.changeDetectorRef.detectChanges();

        const deleteButton = fixture.debugElement.query(By.css('[data-testid="delete-feedback"] button'));
        expect(deleteButton).toBeTruthy();

        // No change detection afterwards on purpose: confirming deletion emits didSelect(undefined) synchronously, and the real parent destroys this editor.
        deleteButton.nativeElement.click();
        expect(textBlockRef.feedback).toBeDefined();
        deleteButton.nativeElement.click();

        expect(textBlockRef.feedback).toBeUndefined();
    });

    it('should not send assessment event when selecting text block that is unselectable', () => {
        fixture.componentRef.setInput('selected', false);
        component.textBlockRef().feedback = {
            type: FeedbackType.MANUAL,
        };
        component.textBlockRef().selectable = false;
        //@ts-ignore
        const sendAssessmentEvent = vi.spyOn<any, any>(component.textAssessmentAnalytics, 'sendAssessmentEvent');
        component.select();
        fixture.changeDetectorRef.detectChanges();
        expect(sendAssessmentEvent).not.toHaveBeenCalled();
    });
});
