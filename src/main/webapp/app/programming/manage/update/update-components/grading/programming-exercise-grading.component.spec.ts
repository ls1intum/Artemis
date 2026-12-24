import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Signal, signal } from '@angular/core';
import { ActivatedRoute, UrlSegment } from '@angular/router';
import { Subject, of } from 'rxjs';
import { NgModel } from '@angular/forms';
import { ProgrammingExerciseGradingComponent } from 'app/programming/manage/update/update-components/grading/programming-exercise-grading.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { SubmissionPolicyType } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { SubmissionPolicyUpdateComponent } from 'app/exercise/submission-policy/submission-policy-update.component';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { BuildPhasesTemplateService } from 'app/programming/shared/services/build-phases-template.service';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { Course } from 'app/course/shared/entities/course.model';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { MAX_PENALTY_PATTERN } from 'app/foundation/constants/input.constants';

/**
 * Typed view onto the `viewChild` signals so the spec can stub them without a blanket
 * `(comp as any)` cast. The shapes mirror the component declaration.
 */
type GradingInternals = ProgrammingExerciseGradingComponent & {
    submissionPolicyUpdateComponent: Signal<SubmissionPolicyUpdateComponent | undefined>;
    maxScoreField: Signal<NgModel | undefined>;
};
const internals = (c: ProgrammingExerciseGradingComponent): GradingInternals => c as GradingInternals;

describe('ProgrammingExerciseGradingComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseGradingComponent>;
    let comp: ProgrammingExerciseGradingComponent;
    let exercise: ProgrammingExercise;
    let editFieldRecord: Record<ProgrammingExerciseInputField, boolean>;

    const route = {
        queryParams: of({}),
        url: of([{ path: 'programming-exercises' }] as UrlSegment[]),
    } as ActivatedRoute;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: route },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: BuildPhasesTemplateService, useValue: { getTemplate: vi.fn() } },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });

        fixture = TestBed.createComponent(ProgrammingExerciseGradingComponent);
        comp = fixture.componentInstance;

        fixture.componentRef.setInput('programmingExerciseCreationConfig', programmingExerciseCreationConfigMock);
        fixture.componentRef.setInput('importOptions', { recreateBuildPlans: false, setTestCaseVisibilityToAfterDueDate: false });
        editFieldRecord = {
            includeExerciseInCourseScoreCalculation: true,
            points: true,
            bonusPoints: true,
            maxStaticCodeAnalysisPenalty: true,
            submissionPolicy: true,
            timeline: true,
            assessmentInstructions: true,
            presentationScore: true,
            plagiarismControl: true,
        } as Record<ProgrammingExerciseInputField, boolean>;
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', editFieldRecord);

        exercise = new ProgrammingExercise(undefined, undefined);
        exercise.maxPoints = 10;
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
        exercise.assessmentType = AssessmentType.AUTOMATIC;
        exercise.submissionPolicy = { type: SubmissionPolicyType.NONE };
        exercise.staticCodeAnalysisEnabled = true;

        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput('staticCodeAnalysisEnabled', true);
        fixture.componentRef.setInput('assessmentType', AssessmentType.AUTOMATIC);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();
    });

    it('should update form section calculation', () => {
        const policyFormChanges = new Subject<boolean>();
        const submissionPolicyUpdateComponent = { policyForm: signal({ valueChanges: policyFormChanges }) } as unknown as SubmissionPolicyUpdateComponent;
        vi.spyOn(internals(comp), 'submissionPolicyUpdateComponent').mockReturnValue(submissionPolicyUpdateComponent);

        fixture.detectChanges();
        const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

        policyFormChanges.next(false);

        expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
    });

    it('should follow the form of the submission policy component that is only built after the component itself exists', () => {
        const policyForm = signal<{ valueChanges: Subject<boolean> } | undefined>(undefined);
        const submissionPolicyUpdateComponent = { policyForm } as unknown as SubmissionPolicyUpdateComponent;
        vi.spyOn(internals(comp), 'submissionPolicyUpdateComponent').mockReturnValue(submissionPolicyUpdateComponent);
        fixture.detectChanges();
        const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');
        const policyFormChanges = new Subject<boolean>();

        expect(calculateFormStatusSpy).not.toHaveBeenCalled();

        policyForm.set({ valueChanges: policyFormChanges });
        fixture.detectChanges();
        expect(policyFormChanges.observed).toBe(true);
        calculateFormStatusSpy.mockClear();

        policyFormChanges.next(false);

        expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
    });

    describe('subscriptions that follow the fields', () => {
        // the viewChild of the submission policy component is stubbed with a signal, so it can be replaced like the real one while the page changes
        const stubSubmissionPolicyComponent = (initialForm: { valueChanges: Subject<unknown> } | undefined) => {
            const policyForm = signal(initialForm);
            internals(comp).submissionPolicyUpdateComponent = signal({ policyForm } as unknown as SubmissionPolicyUpdateComponent);
            return policyForm;
        };

        it('should not recalculate the form status before the fields of the section exist', async () => {
            const original = comp.calculateFormStatus.bind(comp);
            const calculationsWithoutFields: string[] = [];
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus').mockImplementation(() => {
                if (!comp.maxScoreField() || !comp.bonusPointsField()) {
                    calculationsWithoutFields.push('max points or bonus points field missing');
                }
                original();
            });

            fixture.detectChanges();
            await fixture.whenStable();

            // a calculation before the fields exist would find them invalid and report a form that is fine as invalid
            expect(calculateFormStatusSpy).toHaveBeenCalled();
            expect(calculationsWithoutFields).toEqual([]);
            expect(comp.formValid).toBe(true);
        });

        it('should stop following the form of the submission policy when the section is destroyed', () => {
            const policyFormChanges = new Subject<unknown>();
            stubSubmissionPolicyComponent({ valueChanges: policyFormChanges });
            fixture.detectChanges();
            expect(policyFormChanges.observed).toBe(true);
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

            policyFormChanges.next(null);
            expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
            fixture.destroy();
            policyFormChanges.next(null);

            expect(policyFormChanges.observed).toBe(false);
            expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
        });

        it('should follow a replaced form of the submission policy and let go of the previous one', () => {
            const firstFormChanges = new Subject<unknown>();
            const secondFormChanges = new Subject<unknown>();
            const policyForm = stubSubmissionPolicyComponent({ valueChanges: firstFormChanges });
            fixture.detectChanges();
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

            policyForm.set({ valueChanges: secondFormChanges });
            fixture.detectChanges();
            calculateFormStatusSpy.mockClear();

            expect(firstFormChanges.observed).toBe(false);
            expect(secondFormChanges.observed).toBe(true);
            firstFormChanges.next(null);
            expect(calculateFormStatusSpy).not.toHaveBeenCalled();
            secondFormChanges.next(null);
            expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
        });

        it('should let go of the form of the submission policy when the form is gone', () => {
            const policyFormChanges = new Subject<unknown>();
            const policyForm = stubSubmissionPolicyComponent({ valueChanges: policyFormChanges });
            fixture.detectChanges();
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

            policyForm.set(undefined);
            fixture.detectChanges();
            calculateFormStatusSpy.mockClear();
            policyFormChanges.next(null);

            expect(policyFormChanges.observed).toBe(false);
            expect(calculateFormStatusSpy).not.toHaveBeenCalled();
        });

        it('should follow a submission policy component that appears after the first render and let go of it when it disappears', () => {
            const policyFormChanges = new Subject<unknown>();
            const policyComponent = signal<SubmissionPolicyUpdateComponent | undefined>(undefined);
            internals(comp).submissionPolicyUpdateComponent = policyComponent;
            fixture.detectChanges();
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

            policyComponent.set({ policyForm: signal({ valueChanges: policyFormChanges }) } as unknown as SubmissionPolicyUpdateComponent);
            fixture.detectChanges();
            expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
            policyFormChanges.next(null);
            expect(calculateFormStatusSpy).toHaveBeenCalledTimes(2);

            policyComponent.set(undefined);
            fixture.detectChanges();
            expect(calculateFormStatusSpy).toHaveBeenCalledTimes(3);
            expect(policyFormChanges.observed).toBe(false);
            policyFormChanges.next(null);
            expect(calculateFormStatusSpy).toHaveBeenCalledTimes(3);
        });
    });

    describe('fields that appear after the first render', () => {
        const maxPenaltyInput = () => fixture.debugElement.nativeElement.querySelector('#field_maxPenalty') as HTMLInputElement | null;

        const type = async (input: HTMLInputElement, value: string) => {
            input.value = value;
            input.dispatchEvent(new Event('input'));
            await fixture.whenStable();
        };

        // The max penalty only exists once static code analysis is on, which is switched on after the section has rendered.
        it('should recalculate the form status when the max penalty is edited after static code analysis was switched on', async () => {
            fixture.componentRef.setInput(
                'programmingExerciseCreationConfig',
                Object.assign({}, programmingExerciseCreationConfigMock, { maxPenaltyPattern: MAX_PENALTY_PATTERN }),
            );
            exercise.staticCodeAnalysisEnabled = false;
            fixture.componentRef.setInput('staticCodeAnalysisEnabled', false);
            fixture.detectChanges();
            expect(maxPenaltyInput()).toBeNull();

            // The Build section changes the exercise in place, and the form passes the new value on.
            exercise.staticCodeAnalysisEnabled = true;
            fixture.componentRef.setInput('staticCodeAnalysisEnabled', true);
            fixture.detectChanges();
            await fixture.whenStable();
            expect(maxPenaltyInput()).not.toBeNull();
            const formValidBeforeEditing = comp.formValid;

            await type(maxPenaltyInput()!, '150');
            expect(comp.formValid).toBe(false);

            await type(maxPenaltyInput()!, '50');
            expect(comp.formValid).toBe(formValidBeforeEditing);
        });

        // An invalid max penalty stops counting once static code analysis is switched off, because its field is gone with it.
        it('should recalculate the form status when the max penalty disappears together with static code analysis', async () => {
            fixture.componentRef.setInput(
                'programmingExerciseCreationConfig',
                Object.assign({}, programmingExerciseCreationConfigMock, { maxPenaltyPattern: MAX_PENALTY_PATTERN }),
            );
            // the form edits one exercise object and the other parts of the page change it in place, so the input itself does not change
            const editedExercise = Object.assign(new ProgrammingExercise(undefined, undefined), exercise, { staticCodeAnalysisEnabled: true });
            fixture.componentRef.setInput('programmingExercise', editedExercise);
            fixture.detectChanges();
            await fixture.whenStable();
            const formValidBeforeEditing = comp.formValid;
            await type(maxPenaltyInput()!, '150');
            expect(comp.formValid).toBe(false);

            editedExercise.staticCodeAnalysisEnabled = false;
            fixture.componentRef.setInput('staticCodeAnalysisEnabled', false);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(maxPenaltyInput()).toBeNull();
            expect(comp.formValid).toBe(formValidBeforeEditing);
        });

        const valueOf = (selector: string) => (fixture.debugElement.nativeElement.querySelector(selector) as HTMLInputElement | null)?.value;

        // A hidden field cannot be valid, so the form is invalid while the points are missing from the page and valid once they appear.
        it('should recalculate the form status when the max points appear and edit them afterwards', async () => {
            editFieldRecord.points = false;
            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord });
            fixture.detectChanges();
            await fixture.whenStable();
            expect(valueOf('#field_points')).toBeUndefined();
            expect(comp.formValid).toBe(false);

            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord, points: true });
            fixture.detectChanges();
            await fixture.whenStable();
            // The points input hands a written value to its inner input one microtask late.
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            expect(valueOf('#field_points')).toBe('10');
            expect(comp.formValid).toBe(true);
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '0');
            expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
            expect(comp.formValid).toBe(false);

            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '5');
            expect(calculateFormStatusSpy).toHaveBeenCalledTimes(2);
            expect(comp.formValid).toBe(true);
        });

        it('should recalculate the form status when the bonus points appear and edit them afterwards', async () => {
            exercise.bonusPoints = 2;
            editFieldRecord.bonusPoints = false;
            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord });
            fixture.detectChanges();
            await fixture.whenStable();
            expect(valueOf('#field_bonusPoints')).toBeUndefined();
            expect(comp.formValid).toBe(false);

            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord, bonusPoints: true });
            fixture.detectChanges();
            await fixture.whenStable();
            // The points input hands a written value to its inner input one microtask late.
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            expect(valueOf('#field_bonusPoints')).toBe('2');
            expect(comp.formValid).toBe(true);
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '-1');
            expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
            expect(comp.formValid).toBe(false);

            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '3');
            expect(calculateFormStatusSpy).toHaveBeenCalledTimes(2);
            expect(comp.formValid).toBe(true);
        });

        it('should take decimal points and bonus points typed with a comma or a point at the course precision', async () => {
            fixture.componentRef.setInput('scoreAccuracy', 2);
            fixture.detectChanges();
            await fixture.whenStable();

            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '2,5');
            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '0.75');

            expect(comp.programmingExercise().maxPoints).toBe(2.5);
            expect(comp.programmingExercise().bonusPoints).toBe(0.75);
            expect(comp.formValid).toBe(true);

            fixture.componentRef.setInput('scoreAccuracy', 1);
            fixture.detectChanges();
            await fixture.whenStable();
            expect(comp.bonusPointsField()?.hasError('scorePrecision')).toBe(true);
            expect(comp.formValid).toBe(false);
        });

        it('should recalculate the form status when the max points or the bonus points of the first render are edited', async () => {
            fixture.detectChanges();
            await fixture.whenStable();
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '10000');
            expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
            expect(comp.formValid).toBe(false);
            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '10');
            expect(comp.formValid).toBe(true);

            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '10000');
            expect(comp.formValid).toBe(false);
            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '0');
            expect(comp.formValid).toBe(true);
        });

        // The submission policy component builds its form in an effect of its own, so the form does not exist yet while the viewChild
        // of this component already does. This uses the real child, a stubbed one would already come with its form.
        it('should recalculate the form status when the form of the real submission policy component changes', async () => {
            fixture.detectChanges();
            await fixture.whenStable();
            const submissionPolicyForm = comp.submissionPolicyUpdateComponent()!.form;
            expect(submissionPolicyForm).toBeDefined();
            const calculateFormStatusSpy = vi.spyOn(comp, 'calculateFormStatus');

            submissionPolicyForm.get('submissionLimit')!.setValue(3);

            expect(calculateFormStatusSpy).toHaveBeenCalledOnce();
        });

        it('should become invalid when the real submission policy is a lock without a limit and valid again once the limit is entered', async () => {
            exercise.submissionPolicy = { type: SubmissionPolicyType.LOCK_REPOSITORY, submissionLimit: 5 };
            fixture.detectChanges();
            await fixture.whenStable();
            expect(comp.formValid).toBe(true);
            const submissionLimitControl = comp.submissionPolicyUpdateComponent()!.form.get('submissionLimit')!;

            submissionLimitControl.setValue(null);
            expect(comp.submissionPolicyUpdateComponent()!.invalid).toBe(true);
            expect(comp.formValid).toBe(false);

            submissionLimitControl.setValue(3);
            expect(comp.submissionPolicyUpdateComponent()!.invalid).toBe(false);
            expect(comp.formValid).toBe(true);
        });
    });

    it('should require points greater than zero when exercise is not included in the course score', () => {
        exercise.includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;
        exercise.maxPoints = undefined;
        exercise.staticCodeAnalysisEnabled = false;
        fixture.componentRef.setInput('programmingExercise', Object.assign(new ProgrammingExercise(undefined, undefined), exercise));
        fixture.detectChanges(false);

        const pointsInput = fixture.debugElement.nativeElement.querySelector('#field_points') as HTMLInputElement;
        const pointsField = fixture.debugElement.query(By.css('jhi-points-input[name=points]'));
        expect(pointsField.injector.get(NgModel).control.hasError('required')).toBe(true);
        expect(pointsField.componentInstance.min()).toBe(1);
        const pointsFormGroup = pointsInput.closest('[data-testid="points-field"]') as HTMLElement | null;
        expect(pointsFormGroup).not.toBeNull();
        expect(pointsFormGroup?.hidden).toBe(false);

        vi.spyOn(internals(comp), 'maxScoreField').mockReturnValue({ valid: false } as NgModel);
        vi.spyOn(internals(comp), 'submissionPolicyUpdateComponent').mockReturnValue({ invalid: false } as SubmissionPolicyUpdateComponent);

        comp.calculateFormStatus();

        expect(comp.formValid).toBe(false);
    });

    it('should keep invalid points invalid when exercise is not included in the course score', () => {
        exercise.includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;
        exercise.maxPoints = -1;
        exercise.staticCodeAnalysisEnabled = false;
        fixture.componentRef.setInput('programmingExercise', Object.assign(new ProgrammingExercise(undefined, undefined), exercise));
        fixture.detectChanges(false);

        vi.spyOn(internals(comp), 'maxScoreField').mockReturnValue({ valid: false } as NgModel);
        vi.spyOn(internals(comp), 'submissionPolicyUpdateComponent').mockReturnValue({ invalid: false } as SubmissionPolicyUpdateComponent);

        comp.calculateFormStatus();

        expect(comp.formValid).toBe(false);
    });

    it('should keep the points and reset the bonus points when exercise is not included in the course score', () => {
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
        exercise.maxPoints = 7;
        exercise.bonusPoints = 5;
        const programmingExercise = Object.assign(new ProgrammingExercise(undefined, undefined), exercise);
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges(false);

        comp.onIncludedInOverallScoreChange(IncludedInOverallScore.NOT_INCLUDED);

        expect(programmingExercise.includedInOverallScore).toBe(IncludedInOverallScore.NOT_INCLUDED);
        expect(programmingExercise.maxPoints).toBe(7);
        expect(programmingExercise.bonusPoints).toBe(0);
    });

    it('should replace legacy zero points with the minimum valid points when exercise is not included in the course score', () => {
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
        exercise.maxPoints = 0;
        const programmingExercise = Object.assign(new ProgrammingExercise(undefined, undefined), exercise);
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges(false);

        comp.onIncludedInOverallScoreChange(IncludedInOverallScore.NOT_INCLUDED);

        expect(programmingExercise.maxPoints).toBe(1);
    });

    it('should set bonus points to zero when exercise is included as bonus', () => {
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
        exercise.maxPoints = 1;
        exercise.bonusPoints = 5;
        const programmingExercise = Object.assign(new ProgrammingExercise(undefined, undefined), exercise);
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges(false);

        comp.onIncludedInOverallScoreChange(IncludedInOverallScore.INCLUDED_AS_BONUS);

        expect(programmingExercise.includedInOverallScore).toBe(IncludedInOverallScore.INCLUDED_AS_BONUS);
        expect(programmingExercise.bonusPoints).toBe(0);
    });

    it('should restore the minimum valid points when exercise is included again', () => {
        exercise.includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;
        exercise.maxPoints = 0;
        const programmingExercise = Object.assign(new ProgrammingExercise(undefined, undefined), exercise);
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
        fixture.detectChanges(false);

        comp.onIncludedInOverallScoreChange(IncludedInOverallScore.INCLUDED_COMPLETELY);

        expect(programmingExercise.includedInOverallScore).toBe(IncludedInOverallScore.INCLUDED_COMPLETELY);
        expect(programmingExercise.maxPoints).toBe(1);
    });

    describe('folds', () => {
        const fold = (name: string) => fixture.debugElement.query(By.css(`[data-testid="${name}-fold"]`));
        const foldComponent = (name: string) => fold(name).componentInstance as FormFoldComponent;
        const render = async () => {
            fixture.detectChanges();
            await fixture.whenStable();
        };

        it('sums up the rarely used settings', async () => {
            exercise.course = { presentationScore: 2 } as Course;
            fixture.componentRef.setInput('plagiarismEnabled', true);
            fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
            await render();
            const summaries = () => ['submission-policy', 'assessment-instructions', 'plagiarism', 'presentation'].map((name) => foldComponent(name).summary());
            const text = (key: string) => `artemisApp.exercise.form.folds.${key}`;
            expect(summaries()).toEqual(['artemisApp.programmingExercise.submissionPolicy.none.optionLabel', text('none'), text('off'), text('off')]);

            comp.submissionPolicyUpdateComponent()!.onSubmissionPolicyTypeChanged(SubmissionPolicyType.LOCK_REPOSITORY);
            exercise.gradingInstructions = 'Check the names';
            fixture.nativeElement.querySelector('#continuous_plagiarism_control_enabled').click();
            fixture.nativeElement.querySelector('#field_presentationScoreEnabled').click();
            await render();
            expect(summaries()).toEqual(['artemisApp.programmingExercise.submissionPolicy.lockRepository.optionLabel', text('text'), text('on'), text('on')]);
        });

        it('sums up the assessment instructions with the number of criteria', async () => {
            exercise.gradingInstructions = 'Check the names';
            exercise.gradingCriteria = [{ id: 1 }, { id: 2 }, { id: 3 }] as GradingCriterion[];
            fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
            const translate = vi.spyOn(TestBed.inject(TranslateService), 'instant');
            await render();
            expect(foldComponent('assessment-instructions').summary()).toBe('artemisApp.exercise.form.folds.criteria');
            expect(translate).toHaveBeenCalledWith('artemisApp.exercise.form.folds.criteria', { count: 3 });
        });

        it('opens only for a setting that has to be corrected', async () => {
            await render();
            expect(foldComponent('submission-policy').invalid()).toBe(false);
            expect(foldComponent('plagiarism').invalid()).toBe(false);

            comp.submissionPolicyUpdateComponent()!.onSubmissionPolicyTypeChanged(SubmissionPolicyType.LOCK_REPOSITORY);
            comp.plagiarismComponent()!.form.patchValue({ continuousPlagiarismControlEnabled: true, similarityThreshold: 110 });
            await render();
            expect(foldComponent('submission-policy').invalid()).toBe(true);
            expect(foldComponent('plagiarism').invalid()).toBe(true);
        });

        it('marks rejected assessment instructions until their text is accepted, also without another attempt to save', async () => {
            const accepted = signal(true);
            vi.spyOn(GradingInstructionsDetailsComponent.prototype, 'isTextAccepted').mockImplementation(accepted);
            vi.spyOn(GradingInstructionsDetailsComponent.prototype, 'prepareForSave').mockImplementation(accepted);
            fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
            await render();
            // A text that is rejected while the user types is not marked before an attempt to save.
            accepted.set(false);
            await render();
            expect(foldComponent('assessment-instructions').invalid()).toBe(false);

            const scrollIntoView = vi.fn();
            fixture.nativeElement.querySelector('#gradingInstructions').scrollIntoView = scrollIntoView;
            expect(comp.prepareForSave()).toBe(false);
            await render();
            await vi.waitFor(() => expect(scrollIntoView).toHaveBeenCalledOnce());
            expect(foldComponent('assessment-instructions').invalid()).toBe(true);
            expect(comp.gradingInstructionsInvalid()).toBe(true);

            accepted.set(true);
            await render();
            expect(foldComponent('assessment-instructions').invalid()).toBe(false);
            expect(comp.prepareForSave()).toBe(true);
        });

        it('has no presentation fold when the course has no presentations', async () => {
            await render();
            expect(fold('presentation').nativeElement.hidden).toBe(true);
            fixture.componentRef.setInput('programmingExercise', Object.assign(new ProgrammingExercise(undefined, undefined), exercise, { course: { presentationScore: 2 } }));
            await render();
            expect(fold('presentation').nativeElement.hidden).toBe(false);
        });

        it('switches continuous checks off in the grading fold for a team exercise', async () => {
            fixture.componentRef.setInput('teamMode', true);
            exercise.plagiarismDetectionConfig = { continuousPlagiarismControlEnabled: true };
            fixture.componentRef.setInput('plagiarismEnabled', true);

            await render();

            expect(fold('plagiarism').query(By.css('[data-testid="plagiarism-control-team-hint"]'))).toBeTruthy();
            expect(exercise.plagiarismDetectionConfig.continuousPlagiarismControlEnabled).toBe(false);
            expect(foldComponent('plagiarism').invalid()).toBe(false);
        });

        it('sums up the plagiarism control as off once the exercise is switched to team mode', async () => {
            exercise.plagiarismDetectionConfig = { continuousPlagiarismControlEnabled: true };
            fixture.componentRef.setInput('plagiarismEnabled', true);
            await render();
            expect(foldComponent('plagiarism').summary()).toBe('artemisApp.exercise.form.folds.on');

            fixture.componentRef.setInput('teamMode', true);
            await render();

            expect(foldComponent('plagiarism').summary()).toBe('artemisApp.exercise.form.folds.off');
        });

        it('has no plagiarism control in exams', async () => {
            fixture.componentRef.setInput('programmingExerciseCreationConfig', Object.assign({}, programmingExerciseCreationConfigMock, { isExamMode: true }));
            await render();
            expect(fold('plagiarism')).toBeNull();
        });
    });

    const generateFieldVisibilityTests = (
        testCases: {
            name: string;
            selector: string;
            field: ProgrammingExerciseInputField;
            extraCondition?: () => void;
        }[],
    ) => {
        const checkFieldVisibility = (selector: string, isVisible: boolean, afterModification = false) => {
            if (afterModification) {
                fixture.detectChanges(false);
            } else {
                fixture.detectChanges(false);
            }
            if (selector === 'jhi-grading-instructions-details' && isVisible) {
                fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
                fixture.detectChanges(false);
                const instructionsField = fixture.debugElement.nativeElement.querySelector(selector);
                expect(instructionsField).not.toBeNull();
                return;
            }
            const field = fixture.debugElement.nativeElement.querySelector(selector);
            if (isVisible) {
                expect(field).not.toBeNull();
            } else {
                expect(field).toBeNull();
            }
        };

        testCases.forEach(({ name, selector, field, extraCondition }) => {
            describe('should handle input field ' + name + ' properly', () => {
                it('should be displayed', () => {
                    extraCondition?.();
                    fixture.detectChanges(false);
                    checkFieldVisibility(selector, true);
                });

                it('should NOT be displayed', () => {
                    extraCondition?.();
                    fixture.detectChanges(false);
                    // setInput with a fresh record reference so the signal-driven @if re-evaluates under zoneless.
                    fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord, [field]: false });
                    checkFieldVisibility(selector, false, true);
                });
            });
        });
    };

    describe('should handle field visibility', () => {
        const testCases: {
            name: string;
            selector: string;
            field: ProgrammingExerciseInputField;
            extraCondition?: () => void;
        }[] = [
            {
                name: 'jhi-included-in-overall-score-picker',
                selector: 'jhi-included-in-overall-score-picker',
                field: ProgrammingExerciseInputField.INCLUDE_EXERCISE_IN_COURSE_SCORE_CALCULATION,
            },
            { name: 'points field', selector: '#field_points', field: ProgrammingExerciseInputField.POINTS },
            {
                name: 'bonusPoints field',
                selector: '#field_bonusPoints',
                field: ProgrammingExerciseInputField.BONUS_POINTS,
            },
            {
                name: 'submission policy field',
                selector: 'jhi-submission-policy-update',
                field: ProgrammingExerciseInputField.SUBMISSION_POLICY,
            },
            {
                name: 'plagiarism control',
                selector: 'jhi-exercise-update-plagiarism',
                field: ProgrammingExerciseInputField.PLAGIARISM_CONTROL,
            },
            {
                name: 'assessment instructions',
                selector: 'jhi-grading-instructions-details',
                field: ProgrammingExerciseInputField.ASSESSMENT_INSTRUCTIONS,
                extraCondition: () => {
                    fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
                    editFieldRecord[ProgrammingExerciseInputField.ASSESSMENT_INSTRUCTIONS] = true;
                    fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord });
                },
            },
            {
                name: 'presentation score',
                selector: 'jhi-presentation-score-checkbox',
                field: ProgrammingExerciseInputField.PRESENTATION_SCORE,
            },
        ];

        generateFieldVisibilityTests(testCases);
    });
});
