import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { UnreferencedFeedbackComponent } from 'app/exercise/unreferenced-feedback/unreferenced-feedback.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockDirective, MockPipe } from 'ng-mocks';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { By } from '@angular/platform-browser';
import { UnreferencedFeedbackDetailStubComponent } from 'test/helpers/stubs/exercise/unreferenced-feedback-detail-stub.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';

import { TranslateService } from '@ngx-translate/core';
import { UnreferencedFeedbackDetailComponent } from 'app/assessment/manage/unreferenced-feedback-detail/unreferenced-feedback-detail.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { provideHttpClient } from '@angular/common/http';
import { Course } from 'app/course/shared/entities/course.model';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';

describe('UnreferencedFeedbackComponent', () => {
    let comp: UnreferencedFeedbackComponent;
    let fixture: ComponentFixture<UnreferencedFeedbackComponent>;
    let sgiService: StructuredGradingCriterionService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [UnreferencedFeedbackComponent, MockPipe(ArtemisTranslatePipe)],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, { provide: TumAetUiDialogService, useClass: MockDialogService }, provideHttpClient()],
        })
            .overrideComponent(UnreferencedFeedbackComponent, {
                remove: { imports: [TranslateDirective, UnreferencedFeedbackDetailComponent] },
                add: { imports: [MockDirective(TranslateDirective), UnreferencedFeedbackDetailStubComponent] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(UnreferencedFeedbackComponent);
        comp = fixture.componentInstance;
        sgiService = TestBed.inject(StructuredGradingCriterionService);
    });

    it('shows the overall score with only diagram feedback and after its removal', () => {
        const translate = vi.spyOn(TestBed.inject(TranslateService), 'instant');
        fixture.componentRef.setInput('maxPoints', 10);
        fixture.componentRef.setInput('allFeedbacks', [{ type: FeedbackType.MANUAL, reference: 'Class:1', credits: 3 }]);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('dl')).toBeTruthy();
        expect(translate).toHaveBeenCalledWith('artemisApp.assessment.detail.pointsOfShort', { points: 3, maxPoints: 10 });

        fixture.componentRef.setInput('allFeedbacks', []);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('dl')).toBeTruthy();
        expect(translate).toHaveBeenCalledWith('artemisApp.assessment.detail.pointsOfShort', { points: 0, maxPoints: 10 });
    });

    it('should validate feedback', () => {
        comp.validateFeedback();
        expect(comp.assessmentsAreValid).toBe(false);

        const feedback = new Feedback();
        feedback.credits = undefined;
        comp.unreferencedFeedback = [...comp.unreferencedFeedback, feedback];

        fixture.changeDetectorRef.detectChanges();
        comp.validateFeedback();
        expect(comp.assessmentsAreValid).toBe(false);

        feedback.credits = 1;
        fixture.changeDetectorRef.detectChanges();

        comp.validateFeedback();
        expect(comp.assessmentsAreValid).toBe(true);
    });

    it('should add unreferenced feedback', () => {
        fixture.componentRef.setInput('addReferenceIdForExampleSubmission', true);
        comp.addUnreferencedFeedback();

        expect(comp.unreferencedFeedback).toHaveLength(1);
        expect(comp.unreferencedFeedback[0].reference).toBeDefined();

        fixture.changeDetectorRef.detectChanges();
        comp.addUnreferencedFeedback();

        expect(comp.unreferencedFeedback).toHaveLength(2);
        expect(comp.unreferencedFeedback[1].reference).toBeDefined();
    });

    it('adds feature bonus feedback below scoring feedback and keeps its points separate', () => {
        fixture.componentRef.setInput('featureBonusLimit', 5);
        comp.unreferencedFeedback = [{ credits: 7, type: FeedbackType.MANUAL_UNREFERENCED } as Feedback];
        fixture.detectChanges();

        fixture.debugElement.query(By.css('[data-testid="add-feature-bonus"]')).nativeElement.click();
        const feature = comp.unreferencedFeedback[1];
        feature.featureBonusPoints = 7;
        comp.updateFeedback(feature);

        expect(comp.feedbackGroups()[0].feedbacks).toHaveLength(1);
        expect(comp.pointsSummary().total).toBe(7);
        expect(comp.featureBonusTotal()).toBe(5);
    });

    it('should update unreferenced feedback', () => {
        const feedback = { text: 'NewFeedback', credits: 3 } as Feedback;
        comp.unreferencedFeedback = [feedback];
        const newFeedbackText = 'updated text';
        feedback.text = newFeedbackText;
        comp.updateFeedback(feedback);

        expect(comp.unreferencedFeedback).toHaveLength(1);
        expect(comp.unreferencedFeedback[0].text).toBe(newFeedbackText);
    });

    it('should add unreferenced feedback if it does not exist when updating', () => {
        const feedback = { text: 'NewFeedback', credits: 3 } as Feedback;
        comp.unreferencedFeedback = [];
        comp.updateFeedback(feedback);

        expect(comp.unreferencedFeedback).toHaveLength(1);
        expect(comp.unreferencedFeedback[0].text).toBe(feedback.text);
    });

    it('should update unreferenced feedback by id even when the emitted object is a different reference (e.g. long feedback hydration)', () => {
        const feedback = { id: 42, text: 'NewFeedback', credits: 3 } as Feedback;
        comp.unreferencedFeedback = [feedback];

        const hydratedFeedback = { ...feedback, detailText: 'loaded long feedback text' } as Feedback;
        comp.updateFeedback(hydratedFeedback);

        expect(comp.unreferencedFeedback).toHaveLength(1);
        expect(comp.unreferencedFeedback[0].detailText).toBe('loaded long feedback text');
    });

    it('should delete unreferenced feedback', () => {
        const feedback = { text: 'NewFeedback', credits: 3 } as Feedback;
        comp.unreferencedFeedback = [feedback];
        comp.deleteFeedback(feedback);

        expect(comp.unreferencedFeedback).toHaveLength(0);
    });

    it('should add unreferenced feedback on dropping assessment instruction', () => {
        const instruction = { id: 1, credits: 2, feedback: 'test', gradingScale: 'good', instructionDescription: 'description of instruction', usageCount: 0 };
        comp.unreferencedFeedback = [];
        vi.spyOn(sgiService, 'updateFeedbackWithStructuredGradingInstructionEvent').mockImplementation((feedback) => {
            feedback.gradingInstruction = instruction;
            feedback.credits = instruction.credits;
            return true;
        });

        // Call spy function with empty event
        comp.createAssessmentOnDrop(new Event(''));
        expect(comp.unreferencedFeedback).toHaveLength(1);
        expect(comp.unreferencedFeedback[0].gradingInstruction).toBe(instruction);
        expect(comp.unreferencedFeedback[0].credits).toBe(instruction.credits);
    });

    it('should not add feedback when the dropped instruction cannot be linked', () => {
        comp.unreferencedFeedback = [];
        vi.spyOn(sgiService, 'updateFeedbackWithStructuredGradingInstructionEvent').mockReturnValue(false);
        comp.createAssessmentOnDrop(new Event(''));
        expect(comp.unreferencedFeedback).toHaveLength(0);
    });

    it('should only replace feedback on drop, not add another one', () => {
        vi.spyOn(sgiService, 'updateFeedbackWithStructuredGradingInstructionEvent').mockReturnValue(true);
        comp.createAssessmentOnDrop(new Event(''));
        fixture.changeDetectorRef.detectChanges();

        const unreferencedFeedbackDetailDebugElement = fixture.debugElement.query(By.css('jhi-unreferenced-feedback-detail'));
        const unreferencedFeedbackDetailComp: UnreferencedFeedbackDetailStubComponent = unreferencedFeedbackDetailDebugElement.componentInstance;

        const createAssessmentOnDropStub: ReturnType<typeof vi.spyOn> = vi.spyOn(comp, 'createAssessmentOnDrop');
        const updateFeedbackOnDropStub: ReturnType<typeof vi.spyOn> = vi.spyOn(unreferencedFeedbackDetailComp, 'updateFeedbackOnDrop');

        const dropEvent = new Event('drop', { bubbles: true, cancelable: true });
        unreferencedFeedbackDetailDebugElement.nativeElement.querySelector('div').dispatchEvent(dropEvent);
        fixture.changeDetectorRef.detectChanges();

        expect(updateFeedbackOnDropStub).toHaveBeenCalledOnce();
        // do not propagate the event to the parent component
        expect(createAssessmentOnDropStub).not.toHaveBeenCalled();
    });

    describe('grading instruction selection', () => {
        const documentationInstruction = { id: 1, credits: 4, feedback: 'documented' } as GradingInstruction;
        const cameraInstruction = { id: 2, credits: -2, feedback: 'camera' } as GradingInstruction;
        const criteria = [
            { id: 1, title: 'Documentation', structuredGradingInstructions: [documentationInstruction] } as GradingCriterion,
            { id: 2, title: 'Camera', structuredGradingInstructions: [cameraInstruction] } as GradingCriterion,
        ];

        beforeEach(() => {
            fixture.componentRef.setInput('gradingCriteria', criteria);
        });

        it('should register itself as the selection host while it is editable', () => {
            const service = TestBed.inject(GradingInstructionSelectionService);
            fixture.componentRef.setInput('readOnly', false);
            fixture.detectChanges();

            expect(service.isSelectable()).toBe(true);

            fixture.destroy();
            expect(service.isSelectable()).toBe(false);
        });

        it('should not register a read-only list', () => {
            fixture.componentRef.setInput('readOnly', true);
            fixture.detectChanges();

            expect(TestBed.inject(GradingInstructionSelectionService).isSelectable()).toBe(false);
        });

        it('should add a feedback linked to the instruction when it is applied', () => {
            comp.applyInstruction(documentationInstruction);

            expect(comp.unreferencedFeedback).toHaveLength(1);
            expect(comp.unreferencedFeedback[0].gradingInstruction).toBe(documentationInstruction);
            expect(comp.unreferencedFeedback[0].credits).toBe(4);
            expect(comp.unreferencedFeedback[0].type).toBe(FeedbackType.MANUAL_UNREFERENCED);
            expect(comp.appliedInstructionIds()).toEqual(new Set([1]));
        });

        it('removes one application and keeps Add feedback beside the Other feedback group', () => {
            comp.applyInstruction(documentationInstruction);
            comp.applyInstruction(documentationInstruction);
            const first = comp.unreferencedFeedback[0];
            comp.addUnreferencedFeedback();
            fixture.detectChanges();
            expect(comp.placeAddButtonWithOtherGroup()).toBe(true);
            expect(fixture.nativeElement.querySelector('.unreferenced-feedback__group-actions .add-unreferenced-feedback')).not.toBeNull();
            comp.unapplyOneInstruction(documentationInstruction);
            expect(comp.unreferencedFeedback.filter((feedback) => feedback.gradingInstruction?.id === documentationInstruction.id)).toEqual([first]);
        });

        it('should remove every feedback of the instruction when it is un-applied', () => {
            comp.applyInstruction(documentationInstruction);
            comp.applyInstruction(documentationInstruction);
            comp.applyInstruction(cameraInstruction);

            expect(comp.appliedInstructionCounts()).toEqual(
                new Map([
                    [1, 2],
                    [2, 1],
                ]),
            );

            comp.unapplyInstruction(documentationInstruction);

            expect(comp.unreferencedFeedback).toHaveLength(1);
            expect(comp.unreferencedFeedback[0].gradingInstruction).toBe(cameraInstruction);
            expect(comp.appliedInstructionIds()).toEqual(new Set([2]));
            expect(comp.appliedInstructionCounts()).toEqual(new Map([[2, 1]]));
        });

        it('should group feedback in the instructor criterion order, with uncategorized feedback last', () => {
            comp.applyInstruction(cameraInstruction);
            comp.applyInstruction(documentationInstruction);
            comp.addUnreferencedFeedback();

            const groups = comp.feedbackGroups();
            expect(groups.map((group) => group.title)).toEqual(['Documentation', 'Camera', 'artemisApp.assessment.detail.otherFeedback']);
            expect(groups.map((group) => group.points)).toEqual([4, -2, 0]);
            expect(groups[2].translateTitle).toBe(true);
            expect(comp.showGroupHeaders()).toBe(true);
        });

        it('keeps criterion group keys when criteria are reloaded', () => {
            comp.applyInstruction(documentationInstruction);
            comp.addUnreferencedFeedback();
            const keys = comp.feedbackGroups().map((group) => group.key);

            fixture.componentRef.setInput(
                'gradingCriteria',
                comp.gradingCriteria().map((criterion) => ({ ...criterion })),
            );

            expect(comp.feedbackGroups().map((group) => group.key)).toEqual(keys);
            expect(keys).toEqual([comp.gradingCriteria()[0].id, 'other']);
        });

        it('should not show a group header for a single uncategorized block', () => {
            fixture.componentRef.setInput('gradingCriteria', []);
            comp.addUnreferencedFeedback();

            expect(comp.feedbackGroups()).toHaveLength(1);
            expect(comp.showGroupHeaders()).toBe(false);
        });

        it('should summarize awarded, deducted and resulting points', () => {
            comp.applyInstruction(documentationInstruction);
            comp.applyInstruction(cameraInstruction);

            expect(comp.pointsSummary()).toEqual({ awarded: 4, deducted: -2, total: 2 });
        });

        it('should show sums of decimal credits without floating point noise', () => {
            const first = { id: 5, credits: 0.1, feedback: 'first', usageCount: 0 } as GradingInstruction;
            const second = { id: 6, credits: 0.2, feedback: 'second', usageCount: 0 } as GradingInstruction;
            fixture.componentRef.setInput('gradingCriteria', [{ id: 4, title: 'Decimals', structuredGradingInstructions: [first, second] } as GradingCriterion]);

            comp.applyInstruction(first);
            comp.applyInstruction(second);

            // 0.1 + 0.2 is 0.30000000000000004 in floating point arithmetic
            expect(comp.feedbackGroups()[0].points).toBe(0.3);
            expect(comp.pointsSummary().awarded).toBe(0.3);
        });

        it.each([
            [1, [0.26, 0.27], 0.5],
            [2, [0.26, 0.27], 0.53],
            [1, [-0.15, -0.1], -0.3],
            [1, [0.12346, 0], 0.1],
            [1, [0.149, 0], 0.1],
            [3, [0.124, 0], 0.124],
            [0, [0.4, 0.4], 1],
        ])('should round the sums to the score accuracy %s of the course: %j sum to %s', (accuracy, credits, expected) => {
            const instructions = credits.map((value, index) => ({ id: 10 + index, credits: value, feedback: `credit ${index}`, usageCount: 0 }) as GradingInstruction);
            fixture.componentRef.setInput('course', { accuracyOfScores: accuracy } as Course);
            fixture.componentRef.setInput('gradingCriteria', [{ id: 9, title: 'Rounded', structuredGradingInstructions: instructions } as GradingCriterion]);

            instructions.forEach((instruction) => comp.applyInstruction(instruction));

            expect(comp.feedbackGroups()[0].points).toBe(expected);
            expect(comp.pointsSummary().total).toBe(Math.max(0, expected));
        });

        it('should round the points of a criterion the same way with or without a preceding subtotal', () => {
            const whole = { id: 14, credits: 1, feedback: 'whole', usageCount: 0 } as GradingInstruction;
            const fraction = { id: 15, credits: 0.15, feedback: 'fraction', usageCount: 0 } as GradingInstruction;
            fixture.componentRef.setInput('course', { accuracyOfScores: 1 } as Course);
            fixture.componentRef.setInput('gradingCriteria', [
                { id: 12, title: 'First', structuredGradingInstructions: [whole] } as GradingCriterion,
                { id: 13, title: 'Second', structuredGradingInstructions: [fraction] } as GradingCriterion,
            ]);

            comp.applyInstruction(whole);
            comp.applyInstruction(fraction);

            // the running score after the first criterion is 1, and 1.15 - 1 is 0.1499999999999999, which would round to 0.1
            expect(comp.feedbackGroups().map((group) => group.points)).toEqual([1, 0.2]);
        });

        it('should round the summary to the score accuracy of the course', () => {
            const first = { id: 12, credits: 0.26, feedback: 'first', usageCount: 0 } as GradingInstruction;
            const second = { id: 13, credits: 0.27, feedback: 'second', usageCount: 0 } as GradingInstruction;
            fixture.componentRef.setInput('course', { accuracyOfScores: 1 } as Course);
            fixture.componentRef.setInput('gradingCriteria', [{ id: 11, title: 'Summary', structuredGradingInstructions: [first, second] } as GradingCriterion]);

            comp.applyInstruction(first);
            comp.applyInstruction(second);

            expect(comp.pointsSummary()).toEqual({ awarded: 0.5, deducted: 0, total: 0.5 });
        });

        it('should ignore structured-instruction credits beyond usageCount', () => {
            const limitedInstruction = { id: 3, credits: 3, feedback: 'limited', usageCount: 1 } as GradingInstruction;
            fixture.componentRef.setInput('gradingCriteria', [{ id: 3, title: 'Limited', structuredGradingInstructions: [limitedInstruction] } as GradingCriterion]);

            // Drag/drop can still create multiple cards for the same instruction; only the first counts.
            comp.applyInstruction(limitedInstruction);
            comp.applyInstruction(limitedInstruction);

            expect(comp.pointsSummary()).toEqual({ awarded: 3, deducted: 0, total: 3 });
            expect(comp.feedbackGroups()[0].points).toBe(3);
        });

        it('should cap the final score at maxPoints and floor negatives at zero', () => {
            fixture.componentRef.setInput('maxPoints', 5);
            comp.applyInstruction(documentationInstruction); // +4
            const bonus = { id: 4, credits: 4, feedback: 'bonus' } as GradingInstruction;
            comp.applyInstruction(bonus); // +4 → raw 8, capped to 5

            expect(comp.pointsSummary().total).toBe(5);

            fixture.componentRef.setInput('maxPoints', 10);
            comp.unreferencedFeedback = [];
            comp.applyInstruction(cameraInstruction); // -2
            expect(comp.pointsSummary().total).toBe(0);
        });

        it('should include referenced feedback from allFeedbacks in the final score', () => {
            const referenced = {
                credits: 5,
                type: FeedbackType.MANUAL,
                reference: 'file:Main.java',
                gradingInstruction: documentationInstruction,
            } as Feedback;
            comp.applyInstruction(cameraInstruction); // -2 unreferenced
            fixture.componentRef.setInput('allFeedbacks', [referenced, ...comp.unreferencedFeedback]);
            fixture.componentRef.setInput('maxPoints', 10);

            expect(comp.pointsSummary()).toEqual({ awarded: 5, deducted: -2, total: 3 });
            // Group points still only cover the cards in this list, but usage is global.
            expect(comp.feedbackGroups().find((group) => group.title === 'Camera')!.points).toBe(-2);
        });

        it('should not count an unreferenced instruction that was already used in referenced feedback', () => {
            const limitedInstruction = { id: 5, credits: 2, feedback: 'once', usageCount: 1 } as GradingInstruction;
            fixture.componentRef.setInput('gradingCriteria', [{ id: 5, title: 'Once', structuredGradingInstructions: [limitedInstruction] } as GradingCriterion]);

            const referenced = {
                credits: 2,
                type: FeedbackType.MANUAL,
                reference: 'file:Main.java',
                gradingInstruction: limitedInstruction,
            } as Feedback;
            comp.applyInstruction(limitedInstruction);
            fixture.componentRef.setInput('allFeedbacks', [referenced, ...comp.unreferencedFeedback]);

            expect(comp.pointsSummary()).toEqual({ awarded: 2, deducted: 0, total: 2 });
            expect(comp.feedbackGroups()[0].points).toBe(0);
        });

        it('should report an instruction applied to referenced feedback as applied but not removable', () => {
            const referenced = {
                credits: 4,
                type: FeedbackType.MANUAL,
                reference: 'file:Main.java',
                gradingInstruction: documentationInstruction,
            } as Feedback;
            comp.applyInstruction(cameraInstruction);
            fixture.componentRef.setInput('allFeedbacks', [referenced, ...comp.unreferencedFeedback]);

            // Both are applied, but only the unreferenced one belongs to this list.
            expect(comp.appliedInstructionIds()).toEqual(new Set([1, 2]));
            expect(comp.removableInstructionIds()).toEqual(new Set([2]));
        });

        it('should cap the automatic test points before the manual points for programming exercises', () => {
            const automatic = { credits: 12, type: FeedbackType.AUTOMATIC, text: 'testMethod', reference: undefined } as Feedback;
            fixture.componentRef.setInput('capAutomaticTestSubtotal', true);
            fixture.componentRef.setInput('maxPoints', 10);
            comp.applyInstruction(cameraInstruction); // -2
            fixture.componentRef.setInput('allFeedbacks', [automatic, ...comp.unreferencedFeedback]);

            // The save path caps the 12 automatic points at 10 first, so the deduction lands on the capped subtotal.
            expect(comp.pointsSummary()).toEqual({ awarded: 10, deducted: -2, total: 8 });
        });

        it('should not cap the automatic points separately for exercises that do not grade that way', () => {
            const automatic = { credits: 12, type: FeedbackType.AUTOMATIC, text: 'suggestion' } as Feedback;
            fixture.componentRef.setInput('maxPoints', 10);
            comp.applyInstruction(cameraInstruction); // -2
            fixture.componentRef.setInput('allFeedbacks', [automatic, ...comp.unreferencedFeedback]);

            expect(comp.pointsSummary()).toEqual({ awarded: 12, deducted: -2, total: 10 });
        });
    });
});

describe('Applying instructions with real feedback cards', () => {
    it.each([
        { count: 1, points: 0, linked: true, text: false },
        { count: 2, points: 0, linked: false, text: false },
        { count: 1, points: 1, linked: false, text: false },
        { count: 1, points: 0, linked: false, text: false },
        { count: 1, points: 0, linked: false, text: true },
    ])('applies immediately for $count manual cards, points=$points, linked=$linked, text=$text', async ({ count, points, linked, text }) => {
        await TestBed.configureTestingModule({
            imports: [UnreferencedFeedbackComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, provideHttpClient()],
        }).compileComponents();
        const fixture = TestBed.createComponent(UnreferencedFeedbackComponent);
        const instruction: GradingInstruction = { id: 1, credits: 0, gradingScale: 'Scale', instructionDescription: 'Instruction', feedback: 'Rubric feedback' };
        const feedbacks = Array.from({ length: count }, () => {
            const feedback = new Feedback();
            feedback.type = FeedbackType.MANUAL_UNREFERENCED;
            feedback.credits = points;
            if (text) {
                feedback.text = 'Manual title';
                feedback.detailText = 'Manual comment';
            }
            return feedback;
        });
        if (linked) {
            const feedback = new Feedback();
            feedback.type = FeedbackType.MANUAL_UNREFERENCED;
            feedback.gradingInstruction = instruction;
            feedbacks.push(feedback);
        }
        fixture.componentRef.setInput('gradingCriteria', [{ id: 1, title: 'Criterion', structuredGradingInstructions: [instruction] }]);
        fixture.componentRef.setInput('feedbacks', feedbacks);
        fixture.componentRef.setInput('readOnly', false);
        fixture.componentRef.setInput('resultId', 1);
        await fixture.whenStable();
        TestBed.inject(GradingInstructionSelectionService).toggleArmedInstruction(instruction);
        await fixture.whenStable();
        const target = fixture.debugElement.queryAll(By.directive(UnreferencedFeedbackDetailComponent)).find((card) => card.componentInstance.feedback() === feedbacks[0])!;
        (target.nativeElement.querySelector('.assessment-apply-instruction') as HTMLButtonElement).click();
        await fixture.whenStable();
        expect(fixture.nativeElement.querySelectorAll('.unified-feedback-assessment-criterion')).toHaveLength(linked ? 2 : 1);
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('.unified-feedback-assessment-criterion')?.textContent).toContain('Instruction');
        });
        expect(fixture.componentInstance.unreferencedFeedback).toHaveLength(feedbacks.length);
    });
});
