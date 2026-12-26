import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ReactiveFormsModule } from '@angular/forms';
import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import { TranslateService } from '@ngx-translate/core';

import { ExerciseUpdatePlagiarismComponent } from './exercise-update-plagiarism.component';
import { DEFAULT_PLAGIARISM_DETECTION_CONFIG, Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { getPlagiarismInvalidReasons } from 'app/exercise/util/exercise-validation.util';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AbstractControl } from '@angular/forms';

describe('Exercise Update Plagiarism Component', () => {
    let comp: ExerciseUpdatePlagiarismComponent;
    let fixture: ComponentFixture<ExerciseUpdatePlagiarismComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ExerciseUpdatePlagiarismComponent, ReactiveFormsModule, FontAwesomeTestingModule],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(ExerciseUpdatePlagiarismComponent);
        comp = fixture.componentInstance;

        fixture.componentRef.setInput('exercise', new ProgrammingExercise(undefined, undefined));
    });

    it('should use provided plagiarism checks config', () => {
        const cfg = {
            continuousPlagiarismControlEnabled: true,
            continuousPlagiarismControlPostDueDateChecksEnabled: false,
            similarityThreshold: 1,
            minimumScore: 2,
            minimumSize: 3,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 10,
        };
        fixture.componentRef.setInput('exercise', { ...comp.exercise(), plagiarismDetectionConfig: cfg });

        comp.ngOnInit();

        expect(comp.exercise()?.plagiarismDetectionConfig).toEqual(cfg);
    });

    it.each([
        { type: ExerciseType.PROGRAMMING, minimumSizeLabel: 'artemisApp.plagiarism.minimumTokenCount' },
        { type: ExerciseType.TEXT, minimumSizeLabel: 'artemisApp.plagiarism.minimumSize' },
    ])('names the label and the input of every invalid setting of a $type exercise', ({ type, minimumSizeLabel }) => {
        fixture.componentRef.setInput('exercise', { type } as Exercise);
        fixture.detectChanges();
        comp.form.patchValue({
            continuousPlagiarismControlEnabled: true,
            similarityThreshold: 110,
            minimumScore: 110,
            minimumSize: -1,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 1,
        });
        fixture.detectChanges();

        const fields = getPlagiarismInvalidReasons(comp).map((reason) => reason.field!);

        expect(fields.map((field) => field.labelKey)).toEqual([
            'artemisApp.plagiarism.similarityThreshold',
            'artemisApp.plagiarism.minimumScore',
            minimumSizeLabel,
            'artemisApp.plagiarism.plagiarismCaseResponsePeriod',
        ]);
        fields.forEach((field) => {
            expect(fixture.nativeElement.querySelector(`input#${field.elementId}`)).not.toBeNull();
            expect(fixture.nativeElement.querySelector(`label[for="${field.elementId}"]`).textContent).toBe(field.labelKey);
        });
    });

    it('leaves opening and closing to the fold around it', () => {
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[aria-expanded], [hidden]')).toBeNull();
        expect(fixture.nativeElement.querySelector('#continuous_plagiarism_control_enabled')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-help-icon')).not.toBeNull();
        // The explanation and the mark for beta belong to the option that turns the control on.
        const option = fixture.nativeElement.querySelector('label[for="continuous_plagiarism_control_enabled"]').parentElement;
        expect(option.querySelector('jhi-help-icon')).not.toBeNull();
        expect(option.querySelector('tumaet-ui-tag')).not.toBeNull();
    });

    it('should use default if exercise does not have plagiarism checks config', () => {
        fixture.componentRef.setInput('exercise', { ...comp.exercise(), plagiarismDetectionConfig: undefined });
        comp.ngOnInit();

        expect(comp.exercise()?.plagiarismDetectionConfig).toEqual(DEFAULT_PLAGIARISM_DETECTION_CONFIG);
    });

    it('should set minimumTokenCountTooltip on init for programming', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        comp.ngOnInit();
        expect(comp.getMinimumSizeTooltip()).toBe('artemisApp.plagiarism.minimumTokenCountTooltipProgrammingExercise');
    });

    it('should set minimumSizeTooltip on init for text', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);
        comp.ngOnInit();
        expect(comp.getMinimumSizeTooltip()).toBe('artemisApp.plagiarism.minimumSizeTooltipTextExercise');
    });
    it('should set default plagiarism detection config on init if not set', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        comp.ngOnInit();
        expect(comp.exercise()?.plagiarismDetectionConfig).toEqual(DEFAULT_PLAGIARISM_DETECTION_CONFIG);
    });

    it('should enable cpc', () => {
        comp.form.patchValue({ continuousPlagiarismControlEnabled: false });
        expect(comp.form.get('continuousPlagiarismControlEnabled')?.value).toBe(false);

        comp.form.patchValue({ continuousPlagiarismControlEnabled: true });
        expect(comp.form.get('continuousPlagiarismControlEnabled')?.value).toBe(true);
        expect(comp.form.get('continuousPlagiarismControlPostDueDateChecksEnabled')?.enabled).toBe(true);
    });

    it('should disable cpc', () => {
        comp.form.patchValue({ continuousPlagiarismControlEnabled: true });
        expect(comp.form.get('continuousPlagiarismControlEnabled')?.value).toBe(true);

        comp.form.patchValue({ continuousPlagiarismControlEnabled: false });
        expect(comp.form.get('continuousPlagiarismControlEnabled')?.value).toBe(false);
        expect(comp.form.get('continuousPlagiarismControlPostDueDateChecksEnabled')?.disabled).toBe(true);
    });

    it('should get correct minimumSizeTooltip for programming exercises', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        comp.ngOnInit();
        expect(comp.getMinimumSizeTooltip()).toBe('artemisApp.plagiarism.minimumTokenCountTooltipProgrammingExercise');
    });

    it('should get correct minimumSizeTooltip for text exercises', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);
        comp.ngOnInit();
        expect(comp.getMinimumSizeTooltip()).toBe('artemisApp.plagiarism.minimumSizeTooltipTextExercise');
    });

    it('should get correct minimumTokenCountLabel for programming exercises', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.PROGRAMMING } as Exercise);
        comp.ngOnInit();
        expect(comp.getMinimumSizeLabel()).toBe('artemisApp.plagiarism.minimumTokenCount');
    });

    it('should get correct minimumSizeLabel for text exercises', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT } as Exercise);
        comp.ngOnInit();
        expect(comp.getMinimumSizeLabel()).toBe('artemisApp.plagiarism.minimumSize');
    });

    it('should aggregate aggregate input changes', () => {
        fixture.componentRef.setInput('exercise', {
            plagiarismDetectionConfig: {
                continuousPlagiarismControlEnabled: false,
                continuousPlagiarismControlPostDueDateChecksEnabled: false,
            },
        } as Exercise);

        comp.ngOnInit();
        comp.form.patchValue({ continuousPlagiarismControlEnabled: true });
        comp.form.patchValue({
            continuousPlagiarismControlPostDueDateChecksEnabled: true,
            similarityThreshold: 10,
            minimumScore: 10,
            minimumSize: 10,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 10,
        });

        fixture.detectChanges();

        expect(comp.isFormValid()).toBe(true);
    });

    it('should mark form invalid for out-of-range similarityThreshold', () => {
        comp.ngOnInit();

        // below range
        comp.form.patchValue({
            continuousPlagiarismControlEnabled: true,
            similarityThreshold: -1,
            minimumScore: 0,
            minimumSize: 0,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 7,
        });

        expect(comp.form.valid).toBe(false);
        expect(comp.isFormValid()).toBe(false);

        // above range
        comp.form.patchValue({
            similarityThreshold: 101,
        });

        expect(comp.form.valid).toBe(false);
        expect(comp.isFormValid()).toBe(false);
    });

    it('should name the invalid controls, also when another one takes the place of the first', () => {
        comp.ngOnInit();
        expect(comp.invalidControlNames()).toEqual([]);

        comp.form.patchValue({ continuousPlagiarismControlEnabled: true, similarityThreshold: 101 });
        expect(comp.invalidControlNames()).toEqual(['similarityThreshold']);

        // The form stays invalid throughout, so only the names tell this step apart from the last one.
        comp.form.patchValue({ similarityThreshold: 50, minimumScore: -1 });
        expect(comp.invalidControlNames()).toEqual(['minimumScore']);

        comp.form.patchValue({ minimumScore: 0 });
        expect(comp.invalidControlNames()).toEqual([]);
    });

    it('should not name the controls it disables while continuous plagiarism control is off', () => {
        comp.ngOnInit();
        comp.form.patchValue({ continuousPlagiarismControlEnabled: true, similarityThreshold: 101 });
        expect(comp.invalidControlNames()).toEqual(['similarityThreshold']);

        comp.form.patchValue({ continuousPlagiarismControlEnabled: false });

        expect(comp.invalidControlNames()).toEqual([]);
    });

    it('should mark form invalid for out-of-range minimumScore', () => {
        comp.ngOnInit();

        comp.form.patchValue({
            continuousPlagiarismControlEnabled: true,
            similarityThreshold: 0,
            minimumScore: -1,
            minimumSize: 0,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 7,
        });

        expect(comp.form.valid).toBe(false);
        expect(comp.isFormValid()).toBe(false);

        comp.form.patchValue({
            minimumScore: 101,
        });

        expect(comp.form.valid).toBe(false);
        expect(comp.isFormValid()).toBe(false);
    });

    it('should allow minimumSize to be large and disallow negative values', () => {
        comp.ngOnInit();

        comp.form.patchValue({ continuousPlagiarismControlEnabled: true });
        fixture.detectChanges();

        // negative not allowed
        comp.form.patchValue({
            similarityThreshold: 0,
            minimumScore: 0,
            minimumSize: -1,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 7,
        });
        fixture.detectChanges();

        expect(comp.form.valid).toBe(false);
        expect(comp.isFormValid()).toBe(false);

        // large value (e.g. > 100) is allowed
        comp.form.patchValue({
            minimumSize: 101,
        });
        fixture.detectChanges();

        expect(comp.form.valid).toBe(true);
        expect(comp.isFormValid()).toBe(true);
    });

    it('should mark form invalid for out-of-range response period', () => {
        comp.ngOnInit();

        comp.form.patchValue({
            continuousPlagiarismControlEnabled: true,
            similarityThreshold: 0,
            minimumScore: 0,
            minimumSize: 0,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 6, // below min 7
        });

        expect(comp.form.valid).toBe(false);
        expect(comp.isFormValid()).toBe(false);

        comp.form.patchValue({
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 32, // above max 31
        });

        expect(comp.form.valid).toBe(false);
        expect(comp.isFormValid()).toBe(false);
    });

    it('should propagate form values into exercise.plagiarismDetectionConfig', () => {
        const initialExercise: Exercise = {
            ...comp.exercise(),
            plagiarismDetectionConfig: { ...DEFAULT_PLAGIARISM_DETECTION_CONFIG },
        } as Exercise;
        fixture.componentRef.setInput('exercise', initialExercise);

        comp.ngOnInit();

        comp.form.patchValue({
            continuousPlagiarismControlEnabled: true,
        });

        expect(comp.exercise()?.plagiarismDetectionConfig?.continuousPlagiarismControlEnabled).toBe(true);

        comp.form.patchValue({
            similarityThreshold: 42,
        });

        expect(comp.exercise()?.plagiarismDetectionConfig?.similarityThreshold).toBe(42);

        comp.form.patchValue({
            minimumScore: 13,
        });

        expect(comp.exercise()?.plagiarismDetectionConfig?.minimumScore).toBe(13);
    });

    it('should disable CPC-related controls when CPC is disabled', () => {
        comp.ngOnInit();

        comp.form.patchValue({ continuousPlagiarismControlEnabled: true });
        comp.form.patchValue({
            continuousPlagiarismControlPostDueDateChecksEnabled: true,
            similarityThreshold: 10,
            minimumScore: 10,
            minimumSize: 10,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 10,
        });

        comp.form.patchValue({ continuousPlagiarismControlEnabled: false });

        expect(comp.form.get('continuousPlagiarismControlPostDueDateChecksEnabled')?.disabled).toBe(true);
        expect(comp.form.get('similarityThreshold')?.disabled).toBe(true);
        expect(comp.form.get('minimumScore')?.disabled).toBe(true);
        expect(comp.form.get('minimumSize')?.disabled).toBe(true);
        expect(comp.form.get('continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod')?.disabled).toBe(true);
    });

    it('should accept boundary values for all fields', () => {
        comp.ngOnInit();

        comp.form.patchValue({ continuousPlagiarismControlEnabled: true });

        comp.form.patchValue({
            similarityThreshold: 0,
            minimumScore: 0,
            minimumSize: 0,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 7,
        });

        expect(comp.form.valid).toBe(true);

        fixture.detectChanges();
        expect(comp.isFormValid()).toBe(true);

        comp.form.patchValue({
            similarityThreshold: 100,
            minimumScore: 100,
            minimumSize: 1000, // large value allowed
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 31,
        });

        expect(comp.form.valid).toBe(true);
        fixture.detectChanges();
        expect(comp.isFormValid()).toBe(true);
    });

    it('should require all fields when CPC is enabled', () => {
        comp.ngOnInit();

        comp.form.patchValue({
            continuousPlagiarismControlEnabled: true,
            similarityThreshold: null,
            minimumScore: null,
            minimumSize: null,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: null,
        });

        expect(comp.form.valid).toBe(false);
        expect(comp.isFormValid()).toBe(false);
        expect(comp.form.get('similarityThreshold')?.hasError('required')).toBe(true);
        expect(comp.form.get('minimumScore')?.hasError('required')).toBe(true);
        expect(comp.form.get('minimumSize')?.hasError('required')).toBe(true);
        expect(comp.form.get('continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod')?.hasError('required')).toBe(true);
    });

    describe('integer validator', () => {
        it('should reject non-integer similarityThreshold', () => {
            comp.ngOnInit();
            comp.form.patchValue({ continuousPlagiarismControlEnabled: true });

            comp.form.patchValue({ similarityThreshold: 50.5 });

            expect(comp.form.get('similarityThreshold')?.hasError('notInteger')).toBe(true);
            expect(comp.form.valid).toBe(false);
        });

        it('should reject non-integer minimumScore', () => {
            comp.ngOnInit();
            comp.form.patchValue({ continuousPlagiarismControlEnabled: true });

            comp.form.patchValue({ minimumScore: 22.5 });

            expect(comp.form.get('minimumScore')?.hasError('notInteger')).toBe(true);
            expect(comp.form.valid).toBe(false);
        });

        it('should reject non-integer minimumSize', () => {
            comp.ngOnInit();
            comp.form.patchValue({ continuousPlagiarismControlEnabled: true });

            comp.form.patchValue({ minimumSize: 50.5 });

            expect(comp.form.get('minimumSize')?.hasError('notInteger')).toBe(true);
            expect(comp.form.valid).toBe(false);
        });

        it('should reject non-integer response period', () => {
            comp.ngOnInit();
            comp.form.patchValue({ continuousPlagiarismControlEnabled: true });

            comp.form.patchValue({ continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 7.5 });

            expect(comp.form.get('continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod')?.hasError('notInteger')).toBe(true);
            expect(comp.form.valid).toBe(false);
        });

        it('should accept integer values', () => {
            comp.ngOnInit();
            comp.form.patchValue({ continuousPlagiarismControlEnabled: true });

            comp.form.patchValue({
                similarityThreshold: 50,
                minimumScore: 22,
                minimumSize: 50,
                continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 7,
            });

            expect(comp.form.get('similarityThreshold')?.hasError('notInteger')).toBe(false);
            expect(comp.form.get('minimumScore')?.hasError('notInteger')).toBe(false);
            expect(comp.form.get('minimumSize')?.hasError('notInteger')).toBe(false);
            expect(comp.form.get('continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod')?.hasError('notInteger')).toBe(false);
            expect(comp.form.valid).toBe(true);
        });

        it('should return null for empty value (let required validator handle it)', () => {
            const result = ExerciseUpdatePlagiarismComponent.integerValidator({ value: null } as any);
            expect(result).toBeNull();

            const result2 = ExerciseUpdatePlagiarismComponent.integerValidator({ value: '' } as any);
            expect(result2).toBeNull();
        });
    });
    describe('template', () => {
        beforeEach(() => {
            comp.ngOnInit();
            fixture.detectChanges();
        });

        it('should label the checkboxes and number inputs through their labels', () => {
            const element = fixture.nativeElement as HTMLElement;

            for (const id of ['continuous_plagiarism_control_enabled', 'continuous_plagiarism_control_post_due_date_checks_enabled']) {
                expect((element.querySelector(`input#${id}`) as HTMLInputElement).type).toBe('checkbox');
                expect(element.querySelector(`label[for="${id}"]`)).not.toBeNull();
            }
            for (const id of ['plagiarism-similarity-threshold', 'plagiarism-minimum-score', 'plagiarism-minimum-size', 'plagiarism-case-response-period']) {
                expect((element.querySelector(`input#${id}`) as HTMLInputElement).type).toBe('number');
                expect(element.querySelector(`label[for="${id}"]`)).not.toBeNull();
            }
        });

        it('should keep the hooks and limits of the response period field', () => {
            const element = fixture.nativeElement as HTMLElement;
            const field = element.querySelector('[data-testid="plagiarism-response-period-field"]')!;
            const input = field.querySelector('input') as HTMLInputElement;

            expect(input.min).toBe('7');
            expect(input.max).toBe('31');
            expect(field.querySelector('[data-testid="plagiarism-response-period-label-row"] [data-testid="plagiarism-response-period-label"]')).not.toBeNull();
            expect(field.querySelector('[data-testid="plagiarism-response-period-label-row"] [data-testid="plagiarism-response-period-help"]')).not.toBeNull();
        });

        it('should mark an invalid number input only after the user touched it', () => {
            // the limits only apply while the continuous plagiarism control is enabled
            comp.form.patchValue({ continuousPlagiarismControlEnabled: true });
            const input = (fixture.nativeElement as HTMLElement).querySelector('input#plagiarism-similarity-threshold') as HTMLInputElement;

            input.value = '150';
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            expect(input.getAttribute('aria-invalid')).toBeNull();

            input.dispatchEvent(new Event('blur'));
            fixture.detectChanges();
            expect(input.getAttribute('aria-invalid')).toBe('true');
        });

        it('should show the integer hint for a fraction once the input was touched', () => {
            const element = fixture.nativeElement as HTMLElement;
            comp.form.patchValue({ continuousPlagiarismControlEnabled: true });
            const input = element.querySelector('input#plagiarism-minimum-score') as HTMLInputElement;

            input.value = '1.5';
            input.dispatchEvent(new Event('input'));
            input.dispatchEvent(new Event('blur'));
            fixture.detectChanges();

            expect(element.querySelector('small.text-state-danger')?.getAttribute('jhiTranslate')).toBe('artemisApp.plagiarism.validation.mustBeInteger');
        });
    });

    describe('initial state, change propagation and clean-up', () => {
        it('should report the default settings as valid before anything is edited', () => {
            fixture.detectChanges();

            expect(comp.isFormValid()).toBe(true);
            expect(comp.invalidControlNames()).toEqual([]);
        });

        it('should follow a change of which controls are invalid when their number stays the same', () => {
            comp.ngOnInit();
            comp.form.patchValue({ continuousPlagiarismControlEnabled: true, similarityThreshold: 101, minimumScore: -1 });
            expect(comp.invalidControlNames()).toEqual(['similarityThreshold', 'minimumScore']);

            comp.form.patchValue({ minimumScore: 0, minimumSize: -1 });

            expect(comp.invalidControlNames()).toEqual(['similarityThreshold', 'minimumSize']);
        });

        it('should let the required validator handle an undefined value', () => {
            expect(ExerciseUpdatePlagiarismComponent.integerValidator({ value: undefined } as AbstractControl)).toBeNull();
        });

        it('should fill missing settings of a partial config with the defaults', () => {
            fixture.componentRef.setInput('exercise', { type: ExerciseType.TEXT, plagiarismDetectionConfig: { continuousPlagiarismControlEnabled: true } } as Exercise);

            comp.ngOnInit();

            expect(comp.form.getRawValue()).toEqual({ ...DEFAULT_PLAGIARISM_DETECTION_CONFIG, continuousPlagiarismControlEnabled: true });
        });

        it('should emit the exercise with the edited settings', () => {
            const exercise = { type: ExerciseType.TEXT, plagiarismDetectionConfig: { ...DEFAULT_PLAGIARISM_DETECTION_CONFIG } } as Exercise;
            fixture.componentRef.setInput('exercise', exercise);
            comp.ngOnInit();
            const emitted: Exercise[] = [];
            comp.exerciseChange.subscribe((changed) => emitted.push(changed));

            comp.form.patchValue({ continuousPlagiarismControlEnabled: true, similarityThreshold: 70 });

            expect(emitted.at(-1)).toBe(exercise);
            expect(emitted.at(-1)!.plagiarismDetectionConfig).toEqual({
                ...DEFAULT_PLAGIARISM_DETECTION_CONFIG,
                continuousPlagiarismControlEnabled: true,
                similarityThreshold: 70,
            });
        });

        it('should stop updating the exercise after it has been destroyed', () => {
            const exercise = { type: ExerciseType.TEXT, plagiarismDetectionConfig: { ...DEFAULT_PLAGIARISM_DETECTION_CONFIG } } as Exercise;
            fixture.componentRef.setInput('exercise', exercise);
            comp.ngOnInit();
            const emitSpy = vi.spyOn(comp.exerciseChange, 'emit');

            comp.ngOnDestroy();
            comp.form.patchValue({ similarityThreshold: 70 });

            expect(emitSpy).not.toHaveBeenCalled();
            expect(exercise.plagiarismDetectionConfig!.similarityThreshold).toBe(DEFAULT_PLAGIARISM_DETECTION_CONFIG.similarityThreshold);
        });

        it('should return no minimum size label or tooltip for other exercise types', () => {
            fixture.componentRef.setInput('exercise', { type: ExerciseType.MODELING } as Exercise);

            expect(comp.getMinimumSizeLabel()).toBe('');
            expect(comp.getMinimumSizeTooltip()).toBe('');
        });
    });

    describe('team exercise', () => {
        const enabledConfig = {
            ...DEFAULT_PLAGIARISM_DETECTION_CONFIG,
            continuousPlagiarismControlEnabled: true,
            continuousPlagiarismControlPostDueDateChecksEnabled: true,
        };

        it('switches continuous plagiarism control off and shows the hint instead of the settings', () => {
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.plagiarismDetectionConfig = { ...enabledConfig };
            fixture.componentRef.setInput('exercise', exercise);
            fixture.componentRef.setInput('teamMode', true);
            let emitted: Exercise | undefined;
            comp.exerciseChange.subscribe((changed) => (emitted = changed));

            // the first change detection runs ngOnInit and then the effects, as in the application
            fixture.detectChanges();

            const element = fixture.nativeElement as HTMLElement;
            expect(comp.form.get('continuousPlagiarismControlEnabled')?.value).toBe(false);
            expect(comp.form.get('similarityThreshold')?.disabled).toBe(true);
            expect(comp.isFormValid()).toBe(true);
            expect(emitted?.plagiarismDetectionConfig?.continuousPlagiarismControlEnabled).toBe(false);
            expect(element.querySelector('[data-testid="plagiarism-control-team-hint"]')?.getAttribute('jhiTranslate')).toBe(
                'artemisApp.plagiarism.continuousPlagiarismControlTeamExercise',
            );
            expect(element.querySelector('input#continuous_plagiarism_control_enabled')).toBeNull();
        });

        it('switches continuous plagiarism control off when the exercise becomes a team exercise', () => {
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.plagiarismDetectionConfig = { ...enabledConfig };
            fixture.componentRef.setInput('exercise', exercise);
            // the first change detection runs ngOnInit and then the effects, as in the application
            fixture.detectChanges();
            expect(comp.form.get('continuousPlagiarismControlEnabled')?.value).toBe(true);
            expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="plagiarism-control-team-hint"]')).toBeNull();

            fixture.componentRef.setInput('teamMode', true);
            fixture.detectChanges();

            expect(comp.form.get('continuousPlagiarismControlEnabled')?.value).toBe(false);
            expect(exercise.plagiarismDetectionConfig?.continuousPlagiarismControlEnabled).toBe(false);
        });
    });
});
