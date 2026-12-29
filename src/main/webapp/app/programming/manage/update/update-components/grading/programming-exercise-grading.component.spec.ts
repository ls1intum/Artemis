import { SubmissionPolicyUpdateComponent } from 'app/exercise/submission-policy/submission-policy-update.component';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { signal } from '@angular/core';
import { ActivatedRoute, UrlSegment } from '@angular/router';
import { of } from 'rxjs';
import { NgModel } from '@angular/forms';
import { ProgrammingExerciseGradingComponent } from 'app/programming/manage/update/update-components/grading/programming-exercise-grading.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { SubmissionPolicyType } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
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

describe('ProgrammingExerciseGradingComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseGradingComponent>;
    const policyComponent = () => fixture.debugElement.query(By.directive(SubmissionPolicyUpdateComponent))?.componentInstance as SubmissionPolicyUpdateComponent | undefined;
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

    it('keeps the bonus limit when selecting the active mode again', () => {
        fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
        exercise.bonusPoints = 5;
        fixture.detectChanges();

        const countOut = fixture.debugElement.query(By.css('[data-testid="feature-bonus-count-out"]')).nativeElement as HTMLButtonElement;
        const countIn = fixture.debugElement.query(By.css('[data-testid="feature-bonus-count-in"]')).nativeElement as HTMLButtonElement;
        countOut.click();
        countOut.click();
        fixture.detectChanges();

        expect(countOut.getAttribute('aria-pressed')).toBe('true');
        expect(exercise.featureBonusPoints).toBe(5);
        expect(exercise.bonusPoints).toBe(0);

        countIn.click();
        fixture.detectChanges();

        expect(countIn.getAttribute('aria-pressed')).toBe('true');
        expect(exercise.featureBonusPoints).toBeUndefined();
        expect(exercise.bonusPoints).toBe(5);
    });

    it('edits the bonus limit in Count out mode and the bonus points in Count in mode', () => {
        exercise.bonusPoints = undefined;
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_AS_BONUS;

        comp.setCountOut(true);
        expect(exercise.featureBonusPoints).toBe(0);
        comp.setBonusPoints(4);
        expect(exercise.featureBonusPoints).toBe(4);
        expect(exercise.bonusPoints).toBe(0);
        comp.setBonusPoints(undefined);
        expect(exercise.featureBonusPoints).toBeNull();

        // a bonus exercise has no bonus points of its own, so the limit is not carried over
        comp.setCountOut(false);
        expect(exercise.featureBonusPoints).toBeUndefined();
        expect(exercise.bonusPoints).toBe(0);
        comp.setBonusPoints(2);
        expect(exercise.bonusPoints).toBe(2);
    });

    it('shows the mode picker only with manual assessment and keeps the limit without it', () => {
        exercise.featureBonusPoints = 5;
        exercise.bonusPoints = 0;
        const countOut = () => fixture.debugElement.query(By.css('[data-testid="feature-bonus-count-out"]'));
        fixture.detectChanges();
        expect(countOut()).toBeNull();
        expect(exercise.featureBonusPoints).toBe(5);

        fixture.componentRef.setInput('assessmentType', AssessmentType.SEMI_AUTOMATIC);
        fixture.detectChanges();
        expect(countOut().nativeElement.getAttribute('aria-pressed')).toBe('true');
    });

    describe('fields that appear after the first render', () => {
        const fieldsValid = () => {
            const field = (name: string) => fixture.debugElement.query(By.css('[name="' + name + '"]'))?.injector.get(NgModel);
            return !!field('points')?.valid && !!field('bonusPoints')?.valid && !field('maxPenalty')?.invalid && !policyComponent()?.invalid;
        };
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
            const formValidBeforeEditing = fieldsValid();

            await type(maxPenaltyInput()!, '150');
            expect(fieldsValid()).toBe(false);

            await type(maxPenaltyInput()!, '50');
            expect(fieldsValid()).toBe(formValidBeforeEditing);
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
            const formValidBeforeEditing = fieldsValid();
            await type(maxPenaltyInput()!, '150');
            expect(fieldsValid()).toBe(false);

            editedExercise.staticCodeAnalysisEnabled = false;
            fixture.componentRef.setInput('staticCodeAnalysisEnabled', false);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(maxPenaltyInput()).toBeNull();
            expect(fieldsValid()).toBe(formValidBeforeEditing);
        });

        const valueOf = (selector: string) => (fixture.debugElement.nativeElement.querySelector(selector) as HTMLInputElement | null)?.value;

        // A hidden field cannot be valid, so the form is invalid while the points are missing from the page and valid once they appear.
        it('should recalculate the form status when the max points appear and edit them afterwards', async () => {
            editFieldRecord.points = false;
            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord });
            fixture.detectChanges();
            await fixture.whenStable();
            expect(valueOf('#field_points')).toBeUndefined();
            expect(fieldsValid()).toBe(false);

            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord, points: true });
            fixture.detectChanges();
            await fixture.whenStable();
            // The points input hands a written value to its inner input one microtask late.
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            expect(valueOf('#field_points')).toBe('10');
            expect(fieldsValid()).toBe(true);
            const change = vi.spyOn(comp.programmingExerciseChange, 'emit');

            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '0');
            expect(change).toHaveBeenCalledOnce();
            expect(fieldsValid()).toBe(false);

            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '5');
            expect(change).toHaveBeenCalledTimes(2);
            expect(fieldsValid()).toBe(true);
        });

        it('should recalculate the form status when the bonus points appear and edit them afterwards', async () => {
            exercise.bonusPoints = 2;
            editFieldRecord.bonusPoints = false;
            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord });
            fixture.detectChanges();
            await fixture.whenStable();
            expect(valueOf('#field_bonusPoints')).toBeUndefined();
            expect(fieldsValid()).toBe(false);

            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { ...editFieldRecord, bonusPoints: true });
            fixture.detectChanges();
            await fixture.whenStable();
            // The points input hands a written value to its inner input one microtask late.
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            expect(valueOf('#field_bonusPoints')).toBe('2');
            expect(fieldsValid()).toBe(true);
            const change = vi.spyOn(comp.programmingExerciseChange, 'emit');

            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '-1');
            expect(change).toHaveBeenCalledOnce();
            expect(fieldsValid()).toBe(false);

            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '3');
            expect(change).toHaveBeenCalledTimes(2);
            expect(fieldsValid()).toBe(true);
        });

        it('should take decimal points and bonus points typed with a comma or a point at the course precision', async () => {
            fixture.componentRef.setInput('scoreAccuracy', 2);
            fixture.detectChanges();
            await fixture.whenStable();

            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '2,5');
            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '0.75');

            expect(comp.programmingExercise().maxPoints).toBe(2.5);
            expect(comp.programmingExercise().bonusPoints).toBe(0.75);
            expect(fieldsValid()).toBe(true);

            fixture.componentRef.setInput('scoreAccuracy', 1);
            fixture.detectChanges();
            await fixture.whenStable();
            expect(fixture.debugElement.query(By.css('jhi-points-input[name=bonusPoints]')).injector.get(NgModel).hasError('scorePrecision')).toBe(true);
            expect(fieldsValid()).toBe(false);
        });

        it('keeps the feature bonus limit empty when it is cleared', async () => {
            exercise.bonusPoints = 0;
            exercise.featureBonusPoints = 5;
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            await fixture.whenStable();

            const input = fixture.debugElement.nativeElement.querySelector('#field_bonusPoints');
            await type(input, '');
            fixture.detectChanges();
            await fixture.whenStable();
            expect(input.value).toBe('');
            expect(exercise.featureBonusPoints).toBeNull();
            expect(fieldsValid()).toBe(false);

            await type(input, '0');
            expect(exercise.featureBonusPoints).toBe(0);
            expect(fieldsValid()).toBe(true);
        });

        it('keeps a stored feature bonus limit valid after the course precision is reduced', async () => {
            exercise.bonusPoints = 0;
            exercise.featureBonusPoints = 5.5;
            fixture.componentRef.setInput('originalExercise', { ...exercise } as ProgrammingExercise);
            fixture.componentRef.setInput('scoreAccuracy', 0);
            fixture.detectChanges();
            await fixture.whenStable();
            const bonusPoints = () => fixture.debugElement.query(By.css('jhi-points-input[name=bonusPoints]')).injector.get(NgModel);
            expect(bonusPoints().hasError('scorePrecision')).toBe(false);

            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '4.5');
            expect(bonusPoints().hasError('scorePrecision')).toBe(true);
        });

        it('should recalculate the form status when the max points or the bonus points of the first render are edited', async () => {
            fixture.detectChanges();
            await fixture.whenStable();
            const change = vi.spyOn(comp.programmingExerciseChange, 'emit');

            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '10000');
            expect(change).toHaveBeenCalledOnce();
            expect(fieldsValid()).toBe(false);
            await type(fixture.debugElement.nativeElement.querySelector('#field_points'), '10');
            expect(fieldsValid()).toBe(true);

            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '10000');
            expect(fieldsValid()).toBe(false);
            await type(fixture.debugElement.nativeElement.querySelector('#field_bonusPoints'), '0');
            expect(fieldsValid()).toBe(true);
        });

        it('should become invalid when the real submission policy is a lock without a limit and valid again once the limit is entered', async () => {
            exercise.submissionPolicy = { type: SubmissionPolicyType.LOCK_REPOSITORY, submissionLimit: 5 };
            fixture.detectChanges();
            await fixture.whenStable();
            expect(fieldsValid()).toBe(true);
            const change = vi.spyOn(comp.programmingExerciseChange, 'emit');
            const submissionLimitControl = policyComponent()!.form.get('submissionLimit')!;

            submissionLimitControl.setValue(null);
            expect(change).toHaveBeenCalledWith(exercise);
            expect(exercise.submissionPolicy?.submissionLimit).toBeUndefined();
            expect(policyComponent()!.invalid).toBe(true);
            expect(fieldsValid()).toBe(false);

            submissionLimitControl.setValue(3);
            expect(exercise.submissionPolicy?.submissionLimit).toBe(3);
            expect(policyComponent()!.invalid).toBe(false);
            expect(fieldsValid()).toBe(true);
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

        expect(fixture.debugElement.query(By.css('jhi-points-input[name=points]')).injector.get(NgModel).invalid).toBe(true);
    });

    it('should keep invalid points invalid when exercise is not included in the course score', () => {
        exercise.includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;
        exercise.maxPoints = -1;
        exercise.staticCodeAnalysisEnabled = false;
        fixture.componentRef.setInput('programmingExercise', Object.assign(new ProgrammingExercise(undefined, undefined), exercise));
        fixture.detectChanges(false);

        expect(fixture.debugElement.query(By.css('jhi-points-input[name=points]')).injector.get(NgModel).invalid).toBe(true);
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

            policyComponent()!.onSubmissionPolicyTypeChanged(SubmissionPolicyType.LOCK_REPOSITORY);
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

            fixture.componentRef.setInput('submissionPolicyInvalid', true);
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
