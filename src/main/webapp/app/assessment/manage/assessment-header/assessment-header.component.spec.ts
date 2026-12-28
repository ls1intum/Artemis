import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import dayjs from 'dayjs/esm';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AssessmentHeaderComponent } from 'app/assessment/manage/assessment-header/assessment-header.component';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { AssessmentTrainingDialogComponent } from 'app/assessment/manage/assessment-training-dialog/assessment-training-dialog.component';
import { AssessmentWarningComponent } from 'app/assessment/manage/assessment-warning/assessment-warning.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { MockQueryParamsDirective, MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { ActivatedRoute } from '@angular/router';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Result } from '../../../exercise/shared/entities/result/result.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

describe('AssessmentHeaderComponent', () => {
    let component: AssessmentHeaderComponent;
    let fixture: ComponentFixture<AssessmentHeaderComponent>;

    beforeEach(() => {
        return TestBed.configureTestingModule({
            imports: [
                MockDirective(TumAetUiTooltipDirective),
                AssessmentHeaderComponent,
                MockComponent(AssessmentWarningComponent),
                MockDirective(TranslateDirective),
                MockRouterLinkDirective,
                MockQueryParamsDirective,
                FaIconComponent,
            ],
            providers: [
                MockProvider(ArtemisTranslatePipe),
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(AssessmentHeaderComponent);
                component = fixture.componentInstance;
                // Set required inputs
                fixture.componentRef.setInput('isLoading', false);
                fixture.componentRef.setInput('saveBusy', false);
                fixture.componentRef.setInput('submitBusy', false);
                fixture.componentRef.setInput('cancelBusy', false);
                fixture.componentRef.setInput('nextSubmissionBusy', false);
                fixture.componentRef.setInput('isTeamMode', false);
                fixture.componentRef.setInput('isAssessor', true);
                fixture.componentRef.setInput('exerciseDashboardLink', []);
                fixture.componentRef.setInput('canOverride', false);
                fixture.componentRef.setInput('assessmentsAreValid', true);
                fixture.componentRef.setInput('hasAssessmentDueDatePassed', true);
                fixture.detectChanges();
            });
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should have correct overrideVisible when result has completionDate and canOverride is true', () => {
        const mockResult = new Result();
        mockResult.completionDate = dayjs();
        fixture.componentRef.setInput('result', mockResult);
        fixture.componentRef.setInput('canOverride', true);
        fixture.detectChanges();

        expect(component.overrideVisible).toBe(true);
    });

    it('should have overrideVisible false when result has no completionDate', () => {
        const mockResult = new Result();
        fixture.componentRef.setInput('result', mockResult);
        fixture.componentRef.setInput('canOverride', true);
        fixture.detectChanges();

        expect(component.overrideVisible).toBeFalsy();
    });

    it('should have assessNextVisible true under correct conditions', () => {
        const mockResult = new Result();
        mockResult.completionDate = dayjs();
        fixture.componentRef.setInput('result', mockResult);
        fixture.componentRef.setInput('isAssessor', true);
        fixture.componentRef.setInput('hasComplaint', false);
        fixture.componentRef.setInput('isTeamMode', false);
        fixture.componentRef.setInput('isTestRun', false);
        fixture.detectChanges();

        expect(component.assessNextVisible).toBe(true);
    });

    it('should emit save event on Ctrl+S', () => {
        const saveSpy = vi.spyOn(component.save, 'emit');
        fixture.componentRef.setInput('isAssessor', true);
        fixture.componentRef.setInput('assessmentsAreValid', true);
        fixture.detectChanges();

        const event = new KeyboardEvent('keydown', { ctrlKey: true, key: 's' });
        Object.defineProperty(event, 'preventDefault', { value: vi.fn() });
        component.saveOnControlAndS(event);

        expect(saveSpy).toHaveBeenCalled();
    });

    it.each([
        ['Ctrl+S', 'save', (c: AssessmentHeaderComponent, e: Event) => c.saveOnControlAndS(e)],
        ['Ctrl+Enter', 'onSubmit', (c: AssessmentHeaderComponent, e: Event) => c.submitOnControlAndEnter(e)],
    ] as const)('should leave a focused input before the %s shortcut emits, so that typed points are rounded first', (_name, output, press) => {
        const input = document.createElement('input');
        document.body.appendChild(input);
        input.focus();
        const order: string[] = [];
        input.addEventListener('focusout', () => order.push('focusout'));
        vi.spyOn(component[output], 'emit').mockImplementation(() => order.push('emit'));
        fixture.componentRef.setInput('isAssessor', true);
        fixture.componentRef.setInput('assessmentsAreValid', true);
        fixture.detectChanges();

        press(component, new KeyboardEvent('keydown', { ctrlKey: true }));

        expect(order).toEqual(['focusout', 'emit']);
        expect(document.activeElement).toBe(input);
        input.remove();
    });

    describe('when the assessment lock was lost', () => {
        beforeEach(() => {
            fixture.componentRef.setInput('isAssessor', true);
            fixture.componentRef.setInput('assessmentsAreValid', true);
            fixture.componentRef.setInput('result', new Result());
            fixture.componentRef.setInput('lockLost', true);
            fixture.detectChanges();
        });

        it('refuses to save, submit and cancel, although the user is still the assessor of the result they loaded', () => {
            expect(component.saveDisabled).toBe(true);
            expect(component.submitDisabled).toBe(true);
            expect(fixture.nativeElement.querySelector('button#submit').disabled).toBe(true);
            expect(fixture.nativeElement.querySelector('button#cancel').disabled).toBe(true);
        });

        it('shows the notice instead of claiming that the user has the lock', () => {
            expect(fixture.nativeElement.querySelector('[data-testid="assessmentLockLost"]')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('[data-testid="assessmentLockedCurrentUser"]')).toBeNull();
        });

        it('does not emit save or submit for the keyboard shortcuts', () => {
            const saveSpy = vi.spyOn(component.save, 'emit');
            const submitSpy = vi.spyOn(component.onSubmit, 'emit');
            const event = new KeyboardEvent('keydown', { ctrlKey: true });

            component.saveOnControlAndS(event);
            component.submitOnControlAndEnter(event);

            expect(saveSpy).not.toHaveBeenCalled();
            expect(submitSpy).not.toHaveBeenCalled();
        });

        it('refuses to override a submitted assessment', () => {
            const submitted = new Result();
            submitted.completionDate = dayjs();
            fixture.componentRef.setInput('result', submitted);
            fixture.componentRef.setInput('canOverride', true);
            fixture.detectChanges();

            expect(component.overrideVisible).toBeTruthy();
            expect(component.overrideDisabled).toBe(true);
        });
    });

    it('does not show the lost-lock notice while the user holds the lock', () => {
        fixture.componentRef.setInput('result', new Result());
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="assessmentLockLost"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="assessmentLockedCurrentUser"]')).not.toBeNull();
    });

    it('should toggle highlightDifferences', () => {
        expect(component.highlightDifferences()).toBe(false);
        component.toggleHighlightDifferences();
        expect(component.highlightDifferences()).toBe(true);
        component.toggleHighlightDifferences();
        expect(component.highlightDifferences()).toBe(false);
    });

    describe('saveDisabled', () => {
        it('should return true when result has completionDate', () => {
            const mockResult = new Result();
            mockResult.completionDate = dayjs();
            fixture.componentRef.setInput('result', mockResult);
            fixture.detectChanges();

            expect(component.saveDisabled).toBe(true);
        });

        it('should use saveDisabledWithAssessmentNotePresent when result has assessment note', () => {
            const mockResult = new Result();
            mockResult.assessmentNote = { note: 'test note' } as any;
            fixture.componentRef.setInput('result', mockResult);
            fixture.componentRef.setInput('isAssessor', true);
            fixture.detectChanges();

            expect(component.saveDisabled).toBe(false);
        });

        it('should use saveDisabledWithoutAssessmentNotePresent when no assessment note', () => {
            fixture.componentRef.setInput('assessmentsAreValid', false);
            fixture.detectChanges();

            expect(component.saveDisabled).toBe(true);
        });
    });

    it('explains incomplete feedback on the disabled Submit wrapper and restores the shortcut when valid', () => {
        vi.spyOn(TestBed.inject(ArtemisTranslatePipe), 'transform').mockImplementation((key) => key ?? '');
        fixture.componentRef.setInput('isAssessor', true);
        fixture.componentRef.setInput('assessmentsAreValid', false);
        fixture.detectChanges();
        const wrapper = fixture.debugElement.query(By.css('[data-testid="assessment-submit-control"]'));
        const tooltip = wrapper.injector.get(TumAetUiTooltipDirective);
        expect(tooltip.content()).toBe('artemisApp.assessment.messages.incompleteFeedback');
        expect(wrapper.nativeElement.tabIndex).toBe(0);
        expect(wrapper.nativeElement.getAttribute('role')).toBe('button');
        expect(wrapper.nativeElement.getAttribute('aria-disabled')).toBe('true');
        expect(wrapper.nativeElement.querySelector('#submit').disabled).toBe(true);
        fixture.componentRef.setInput('assessmentsAreValid', true);
        fixture.detectChanges();
        expect(tooltip.content()).toContain(' + Enter');
        expect(wrapper.nativeElement.getAttribute('tabindex')).toBeNull();
        expect(wrapper.nativeElement.getAttribute('role')).toBeNull();
        expect(wrapper.nativeElement.querySelector('#submit').disabled).toBe(false);
    });

    describe('submitDisabled', () => {
        it('should return true when assessments are not valid', () => {
            fixture.componentRef.setInput('assessmentsAreValid', false);
            fixture.detectChanges();

            expect(component.submitDisabled).toBe(true);
        });

        it('should return true when not assessor', () => {
            fixture.componentRef.setInput('isAssessor', false);
            fixture.detectChanges();

            expect(component.submitDisabled).toBe(true);
        });

        it('should return false when all conditions are met', () => {
            fixture.componentRef.setInput('assessmentsAreValid', true);
            fixture.componentRef.setInput('isAssessor', true);
            fixture.componentRef.setInput('saveBusy', false);
            fixture.componentRef.setInput('submitBusy', false);
            fixture.componentRef.setInput('cancelBusy', false);
            fixture.detectChanges();

            expect(component.submitDisabled).toBe(false);
        });
    });

    describe('overrideDisabled', () => {
        it('should return true when overrideVisible is false', () => {
            fixture.componentRef.setInput('canOverride', false);
            fixture.detectChanges();

            expect(component.overrideDisabled).toBe(true);
        });

        it('should return false when overrideVisible and assessments are valid', () => {
            const mockResult = new Result();
            mockResult.completionDate = dayjs();
            fixture.componentRef.setInput('result', mockResult);
            fixture.componentRef.setInput('canOverride', true);
            fixture.componentRef.setInput('assessmentsAreValid', true);
            fixture.componentRef.setInput('submitBusy', false);
            fixture.detectChanges();

            expect(component.overrideDisabled).toBe(false);
        });
    });

    describe('assessNextDisabled', () => {
        it('should return true when assessNextVisible is false', () => {
            fixture.componentRef.setInput('isTestRun', true);
            fixture.detectChanges();

            expect(component.assessNextDisabled).toBe(true);
        });

        it('should return false when assessNextVisible and not busy', () => {
            const mockResult = new Result();
            mockResult.completionDate = dayjs();
            fixture.componentRef.setInput('result', mockResult);
            fixture.componentRef.setInput('isAssessor', true);
            fixture.componentRef.setInput('hasComplaint', false);
            fixture.componentRef.setInput('isTeamMode', false);
            fixture.componentRef.setInput('isTestRun', false);
            fixture.componentRef.setInput('nextSubmissionBusy', false);
            fixture.componentRef.setInput('submitBusy', false);
            fixture.detectChanges();

            expect(component.assessNextDisabled).toBe(false);
        });
    });

    describe('submitOnControlAndEnter', () => {
        it('should emit onSubmit when override is not disabled', () => {
            const submitSpy = vi.spyOn(component.onSubmit, 'emit');
            const mockResult = new Result();
            mockResult.completionDate = dayjs();
            fixture.componentRef.setInput('result', mockResult);
            fixture.componentRef.setInput('canOverride', true);
            fixture.componentRef.setInput('assessmentsAreValid', true);
            fixture.componentRef.setInput('submitBusy', false);
            fixture.detectChanges();

            const event = new KeyboardEvent('keydown', { ctrlKey: true, key: 'Enter' });
            Object.defineProperty(event, 'preventDefault', { value: vi.fn() });
            component.submitOnControlAndEnter(event);

            expect(submitSpy).toHaveBeenCalled();
        });

        it('should emit onSubmit when submit is not disabled', () => {
            const submitSpy = vi.spyOn(component.onSubmit, 'emit');
            fixture.componentRef.setInput('assessmentsAreValid', true);
            fixture.componentRef.setInput('isAssessor', true);
            fixture.detectChanges();

            const event = new KeyboardEvent('keydown', { ctrlKey: true, key: 'Enter' });
            Object.defineProperty(event, 'preventDefault', { value: vi.fn() });
            component.submitOnControlAndEnter(event);

            expect(submitSpy).toHaveBeenCalled();
        });
    });

    describe('assessNextOnControlShiftAndArrowRight', () => {
        it('should emit nextSubmission when assessNextDisabled is false', () => {
            const nextSpy = vi.spyOn(component.nextSubmission, 'emit');
            const mockResult = new Result();
            mockResult.completionDate = dayjs();
            fixture.componentRef.setInput('result', mockResult);
            fixture.componentRef.setInput('isAssessor', true);
            fixture.componentRef.setInput('hasComplaint', false);
            fixture.componentRef.setInput('isTeamMode', false);
            fixture.componentRef.setInput('isTestRun', false);
            fixture.componentRef.setInput('nextSubmissionBusy', false);
            fixture.componentRef.setInput('submitBusy', false);
            fixture.detectChanges();

            const event = new KeyboardEvent('keydown', { ctrlKey: true, shiftKey: true, key: 'ArrowRight' });
            Object.defineProperty(event, 'preventDefault', { value: vi.fn() });
            component.assessNextOnControlShiftAndArrowRight(event);

            expect(nextSpy).toHaveBeenCalled();
        });

        it('should not emit when assessNextDisabled is true', () => {
            const nextSpy = vi.spyOn(component.nextSubmission, 'emit');
            fixture.componentRef.setInput('isTestRun', true);
            fixture.detectChanges();

            const event = new KeyboardEvent('keydown', { ctrlKey: true, shiftKey: true, key: 'ArrowRight' });
            Object.defineProperty(event, 'preventDefault', { value: vi.fn() });
            component.assessNextOnControlShiftAndArrowRight(event);

            expect(nextSpy).not.toHaveBeenCalled();
        });
    });

    describe('use for assessment training', () => {
        const button = () => fixture.debugElement.query(By.css('[data-testid="use-for-assessment-training"]'));

        function showAssessment(exercise: Partial<Exercise>, completed = true) {
            const result = new Result();
            result.completionDate = completed ? dayjs() : undefined;
            fixture.componentRef.setInput('result', result);
            fixture.componentRef.setInput('exercise', exercise as Exercise);
            fixture.detectChanges();
        }

        it.each([ExerciseType.TEXT, ExerciseType.MODELING])('should offer a completed %s assessment to editors', (type) => {
            showAssessment({ type, isAtLeastEditor: true });
            expect(button()).not.toBeNull();
        });

        it('should not offer it to tutors, before completion or for exercises without examples', () => {
            showAssessment({ type: ExerciseType.TEXT, isAtLeastEditor: false });
            expect(button()).toBeNull();
            showAssessment({ type: ExerciseType.TEXT, isAtLeastEditor: true }, false);
            expect(button()).toBeNull();
            showAssessment({ type: ExerciseType.FILE_UPLOAD, isAtLeastEditor: true });
            expect(button()).toBeNull();
        });

        it('should ask for the training mode before it emits', () => {
            const emitSpy = vi.spyOn(component.useAsExampleSubmission, 'emit');
            showAssessment({ type: ExerciseType.TEXT, isAtLeastEditor: true });

            button().nativeElement.click();
            fixture.detectChanges();
            const dialog: AssessmentTrainingDialogComponent = fixture.debugElement.query(By.directive(AssessmentTrainingDialogComponent)).componentInstance;
            expect(dialog.visible()).toBe(true);
            expect(emitSpy).not.toHaveBeenCalled();

            dialog.confirmed.emit({ title: 'Missing association', usedForTutorial: true });
            expect(emitSpy).toHaveBeenCalledWith({ title: 'Missing association', usedForTutorial: true });
        });

        it('should ignore the shortcuts of the assessment while the dialog is open', () => {
            const nextSpy = vi.spyOn(component.nextSubmission, 'emit');
            const submitSpy = vi.spyOn(component.onSubmit, 'emit');
            fixture.componentRef.setInput('isAssessor', true);
            showAssessment({ type: ExerciseType.TEXT, isAtLeastEditor: true });

            button().nativeElement.click();
            document.dispatchEvent(new KeyboardEvent('keydown', { ctrlKey: true, shiftKey: true, key: 'ArrowRight' }));
            document.dispatchEvent(new KeyboardEvent('keydown', { ctrlKey: true, key: 'Enter' }));

            expect(nextSpy).not.toHaveBeenCalled();
            expect(submitSpy).not.toHaveBeenCalled();
        });
    });
});
