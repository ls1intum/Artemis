import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
import { provideHttpClient } from '@angular/common/http';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

describe('Structured Grading Criteria Service', () => {
    let service: StructuredGradingCriterionService;
    let httpMock: HttpTestingController;
    let feedbacks: Feedback[];

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(StructuredGradingCriterionService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    describe('Service methods', () => {
        it('should link a dropped instruction to the feedback without the criterion title it carries for display', () => {
            const feedback = new Feedback();
            const dropEvent = {
                preventDefault: () => {},
                dataTransfer: { getData: () => JSON.stringify({ id: 1, credits: 2, criterionTitle: 'Associations' }) },
            } as unknown as DragEvent;

            service.updateFeedbackWithStructuredGradingInstructionEvent(feedback, dropEvent);

            expect(feedback.gradingInstruction).toEqual({ id: 1, credits: 2 });
            expect(feedback.credits).toBe(2);
        });

        it('should calculate the total score', () => {
            // define Grading Criteria and Feedback here
            const limitedSGI = new GradingInstruction();
            limitedSGI.id = 1;
            limitedSGI.credits = 1.0;
            limitedSGI.usageCount = 1;
            const unlimitedSGI = new GradingInstruction();
            unlimitedSGI.id = 2;
            unlimitedSGI.credits = 1.0;
            unlimitedSGI.usageCount = 0;
            const bigLimitSGI = new GradingInstruction();
            bigLimitSGI.id = 3;
            bigLimitSGI.credits = 1.0;
            bigLimitSGI.usageCount = 3;

            feedbacks = [];
            feedbacks.push(createFeedback(limitedSGI)); // +1P
            feedbacks.push(createFeedback(limitedSGI)); // +1P will not be counted because limit exceeded
            feedbacks.push(createFeedback(bigLimitSGI)); // +1P
            feedbacks.push(createFeedback(bigLimitSGI)); // +1P will be counted -> limit not exceeded yet
            feedbacks.push(createFeedback(unlimitedSGI)); // +1P
            feedbacks.push(createFeedback(unlimitedSGI)); // +1P

            const returnedFromService = Object.assign([], feedbacks);
            const totalScore = service.computeTotalScore(returnedFromService);
            expect(totalScore).toBe(5.0);
        });

        it('should calculate the total score too', () => {
            // define Grading Criteria and Feedback here
            const limitedSGI = new GradingInstruction();
            limitedSGI.id = 1;
            limitedSGI.credits = 1.5;
            limitedSGI.usageCount = 1;
            const unlimitedSGI = new GradingInstruction();
            unlimitedSGI.id = 2;
            unlimitedSGI.credits = -0.5;
            unlimitedSGI.usageCount = 0;
            const bigLimitSGI = new GradingInstruction();
            bigLimitSGI.id = 3;
            bigLimitSGI.credits = 1.0;
            bigLimitSGI.usageCount = 3;

            feedbacks = [];
            feedbacks.push(createFeedback(limitedSGI)); // +1.5P
            feedbacks.push(createFeedback(limitedSGI)); // +1.5P will not be counted because limit exceeded
            feedbacks.push(createFeedback(bigLimitSGI)); // +1P
            feedbacks.push(createFeedback(bigLimitSGI)); // +1P will be counted -> limit not exceeded yet
            feedbacks.push(createFeedback(unlimitedSGI)); // -0.5P
            feedbacks.push(createFeedback(unlimitedSGI)); // -0.5P can be applied as often as possible -> unlimited

            const returnedFromService = Object.assign([], feedbacks);
            const totalScore = service.computeTotalScore(returnedFromService);
            expect(totalScore).toBe(2.5);
        });

        it('should apply an armed instruction to feedback without a drop event', () => {
            const selectionService = TestBed.inject(GradingInstructionSelectionService);
            const instruction = new GradingInstruction();
            instruction.id = 9;
            instruction.credits = 2.5;
            selectionService.toggleArmedInstruction(instruction);

            const feedback = new Feedback();
            feedback.credits = 0;

            expect(service.applyArmedInstructionToFeedback(feedback)).toBe(true);
            expect(feedback.gradingInstruction).toBe(instruction);
            expect(feedback.credits).toBe(2.5);
            expect(selectionService.hasArmedInstruction()).toBe(false);
            expect(service.applyArmedInstructionToFeedback(feedback)).toBe(false);
        });

        it('should not apply or consume an armed instruction when the drop payload is missing', () => {
            const selectionService = TestBed.inject(GradingInstructionSelectionService);
            const instruction = new GradingInstruction();
            instruction.id = 9;
            instruction.credits = 2.5;
            selectionService.toggleArmedInstruction(instruction);

            const feedback = new Feedback();
            feedback.credits = 0;
            service.updateFeedbackWithStructuredGradingInstructionEvent(feedback, new Event('drop'));

            expect(feedback.gradingInstruction).toBeUndefined();
            expect(feedback.credits).toBe(0);
            expect(selectionService.hasArmedInstruction()).toBe(true);
        });

        it('should apply a dropped instruction from a non-empty text/plain payload', () => {
            const selectionService = TestBed.inject(GradingInstructionSelectionService);
            selectionService.toggleArmedInstruction({ id: 99, credits: 9 } as GradingInstruction);

            const feedback = new Feedback();
            const event = {
                preventDefault() {},
                dataTransfer: { getData: () => JSON.stringify({ id: 3, credits: 1 }) },
            } as unknown as DragEvent;

            service.updateFeedbackWithStructuredGradingInstructionEvent(feedback, event);

            expect(feedback.gradingInstruction).toEqual({ id: 3, credits: 1 });
            expect(feedback.credits).toBe(1);
            expect(selectionService.hasArmedInstruction()).toBe(true);
        });

        it.each(['42', '{}', 'null', '"text"'])('should ignore a dropped JSON payload that is no instruction (%s)', (payload) => {
            const feedback = { credits: 1 } as Feedback;
            const event = { preventDefault() {}, dataTransfer: { getData: () => payload } } as unknown as DragEvent;

            expect(service.updateFeedbackWithStructuredGradingInstructionEvent(feedback, event)).toBe(false);
            expect(feedback.gradingInstruction).toBeUndefined();
            expect(feedback.credits).toBe(1);
        });

        it('keeps the typed precision in the programming assessment total used for saving', () => {
            const feedback = new Feedback();
            feedback.credits = 0.124;

            const { awarded, total } = service.computeAssessmentScore([feedback], 10, true);

            expect(awarded).toBe(0.124);
            expect(total).toBe(awarded);
        });

        it('should contribute the credits of a feedback without the rounding error of the running score', () => {
            const whole = { id: 21, credits: 1, usageCount: 0 } as GradingInstruction;
            const fraction = { id: 22, credits: 0.15, usageCount: 0 } as GradingInstruction;
            const limited = { id: 23, credits: 2, usageCount: 1 } as GradingInstruction;
            const feedbacks = [createFeedback(whole), createFeedback(fraction), createFeedback(limited), createFeedback(limited)];

            const { contributions, awarded } = service.computeAssessmentScore(feedbacks, 10);

            // 1.15 - 1 is 0.1499999999999999
            expect(feedbacks.map((feedback) => contributions.get(feedback))).toEqual([1, 0.15, 2, 0]);
            expect(awarded).toBeCloseTo(3.15, 10);
        });

        it('should refuse a dropped instruction whose usage limit is reached, unless the feedback already links it', () => {
            const instruction = { id: 3, credits: 1, usageCount: 1 } as GradingInstruction;
            vi.spyOn(TestBed.inject(GradingInstructionSelectionService), 'canApplyInstruction').mockReturnValue(false);
            const event = {
                preventDefault() {},
                dataTransfer: { getData: () => JSON.stringify(instruction) },
            } as unknown as DragEvent;

            const feedback = new Feedback();
            feedback.credits = 0;
            expect(service.updateFeedbackWithStructuredGradingInstructionEvent(feedback, event)).toBe(false);
            expect(feedback.gradingInstruction).toBeUndefined();
            expect(feedback.credits).toBe(0);

            const linked = { gradingInstruction: { id: 3, credits: 1 } } as Feedback;
            expect(service.updateFeedbackWithStructuredGradingInstructionEvent(linked, event)).toBe(true);
        });
    });

    afterEach(() => {
        httpMock.verify();
    });
});

function createFeedback(instruction: GradingInstruction) {
    const feedback = new Feedback();
    feedback.gradingInstruction = instruction;
    feedback.credits = instruction.credits;
    return feedback;
}
