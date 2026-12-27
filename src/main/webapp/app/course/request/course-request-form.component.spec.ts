import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { provideTranslateService } from '@ngx-translate/core';
import { By } from '@angular/platform-browser';
import { MockDirective, MockPipe } from 'ng-mocks';

import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import dayjs from 'dayjs/esm';

import { CourseRequestFormComponent } from 'app/course/request/course-request-form.component';
import { DatePickerControlDirective } from 'app/shared-ui/date-picker-control/date-picker-control.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SHORT_NAME_PATTERN } from 'app/foundation/constants/input.constants';
import { regexValidator } from 'app/shared-ui/form/shortname-validator.directive';

describe('CourseRequestFormComponent', () => {
    let component: CourseRequestFormComponent;
    let fixture: ComponentFixture<CourseRequestFormComponent>;
    let form: FormGroup;

    beforeEach(async () => {
        const fb = new FormBuilder();
        form = fb.group({
            title: ['', [Validators.required, Validators.maxLength(255)]],
            shortName: ['', [Validators.required, Validators.minLength(3), regexValidator(SHORT_NAME_PATTERN)]],
            semester: ['WS25/26', [Validators.required]],
            startDate: [undefined as dayjs.Dayjs | undefined, [Validators.required]],
            endDate: [undefined as dayjs.Dayjs | undefined, [Validators.required]],
            testCourse: [false],
            gradeRelevant: [true],
            additionalTestCourse: [false],
            previousCourseId: [null as number | null],
            reason: ['', [Validators.required]],
        });

        await TestBed.configureTestingModule({
            imports: [CourseRequestFormComponent, ReactiveFormsModule, FontAwesomeTestingModule],
            providers: [provideTranslateService()],
        })
            .overrideComponent(CourseRequestFormComponent, {
                set: {
                    imports: [
                        ReactiveFormsModule,
                        TumAetUiButtonDirective,
                        TumAetUiFormFieldComponent,
                        TumAetUiInputDirective,
                        TumAetUiSelectComponent,
                        TumAetUiCheckboxComponent,
                        TumAetUiDatePickerComponent,
                        DatePickerControlDirective,
                        MockDirective(TranslateDirective),
                        MockPipe(ArtemisTranslatePipe),
                    ],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(CourseRequestFormComponent);
        component = fixture.componentInstance;

        // Set required inputs using component input setters
        fixture.componentRef.setInput('form', form);
        fixture.componentRef.setInput('semesters', ['WS25/26', 'SS26', 'WS26/27']);
        fixture.componentRef.setInput('dateRangeInvalid', false);
        fixture.componentRef.setInput('idPrefix', '');
        fixture.componentRef.setInput('showReasonPlaceholder', true);

        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should generate short name from title and semester', () => {
        form.patchValue({
            title: 'Introduction To Programming',
            semester: 'WS25/26',
        });

        component.generateShortName();

        // "ITP" from title + "2526" from "WS25/26"
        expect(form.get('shortName')?.value).toBe('ITP2526');
    });

    it('should generate short name with minimum length padding', () => {
        form.patchValue({
            title: 'AI',
            semester: '',
        });

        component.generateShortName();

        // 'AI' as a single word contributes only 'A' (first letter of each word)
        // Then padding: 'A' + 'CRS'.substring(0, 3-1) = 'A' + 'CR' = 'ACR'
        expect(form.get('shortName')?.value).toBe('ACR');
    });

    it('should generate short name with all digits from semester', () => {
        form.patchValue({
            title: 'Test Course',
            semester: 'WS25/26',
        });

        component.generateShortName();

        // "TC" from title + "2526" from "WS25/26"
        expect(form.get('shortName')?.value).toBe('TC2526');
    });

    it('should generate short name with summer semester', () => {
        form.patchValue({
            title: 'Data Structures',
            semester: 'SS25',
        });

        component.generateShortName();

        // "DS" from title + "25" from "SS25"
        expect(form.get('shortName')?.value).toBe('DS25');
    });

    it('should generate short name ignoring non-alphanumeric first characters', () => {
        form.patchValue({
            title: '123 Test Course',
            semester: 'WS25/26',
        });

        component.generateShortName();

        // "1TC" from title (1 from "123", T from "Test", C from "Course") + "2526"
        expect(form.get('shortName')?.value).toBe('1TC2526');
    });

    it('should generate short name with empty title', () => {
        form.patchValue({
            title: '',
            semester: 'WS25/26',
        });

        component.generateShortName();

        // No title letters, just semester digits, but needs minimum 3 chars
        // "2526" from semester
        expect(form.get('shortName')?.value).toBe('2526');
    });

    it('should generate short name with empty semester', () => {
        form.patchValue({
            title: 'Programming',
            semester: '',
        });

        component.generateShortName();

        // Just "P" from title, needs padding to 3 chars
        expect(form.get('shortName')?.value).toBe('PCR');
    });

    it('should emit formChange event when generating short name', () => {
        const formChangeSpy = vi.spyOn(component.formChange, 'emit');

        form.patchValue({
            title: 'Test Course',
            semester: 'WS25/26',
        });

        component.generateShortName();

        expect(formChangeSpy).toHaveBeenCalled();
    });

    it('should use idPrefix for element IDs', () => {
        fixture.componentRef.setInput('idPrefix', 'edit');
        fixture.detectChanges();

        expect(component.idPrefix()).toBe('edit');
    });

    it('should handle dateRangeInvalid input', () => {
        fixture.componentRef.setInput('dateRangeInvalid', true);
        fixture.detectChanges();

        expect(component.dateRangeInvalid()).toBe(true);
    });

    it('should handle showReasonPlaceholder input', () => {
        fixture.componentRef.setInput('showReasonPlaceholder', false);
        fixture.detectChanges();

        expect(component.showReasonPlaceholder()).toBe(false);
    });

    describe('date pickers', () => {
        const pickerInput = (id: string) => fixture.nativeElement.querySelector(`input#${id}`) as HTMLInputElement;
        const type = (id: string, text: string) => {
            const input = pickerInput(id);
            input.value = text;
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        };

        it('should name each picker with the label of its field', () => {
            const labels = ['startDate-input', 'endDate-input'].map((id) => document.getElementById(pickerInput(id).getAttribute('aria-labelledby')!));

            expect(labels.map((label) => label?.getAttribute('for'))).toEqual(['startDate-input', 'endDate-input']);
        });

        it('should give each picker its host id and a prefixed input id', () => {
            fixture.componentRef.setInput('idPrefix', 'edit');
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('tumaet-ui-date-picker#editstartDate')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('tumaet-ui-date-picker#editendDate')).not.toBeNull();
            expect(pickerInput('editstartDate-input')).not.toBeNull();
            expect(pickerInput('editendDate-input')).not.toBeNull();
        });

        it('should show a date set on the control and write a typed date back to it', () => {
            form.get('startDate')!.setValue(dayjs('2026-04-01T08:30'));
            fixture.detectChanges();
            expect(pickerInput('startDate-input').value).toBe('01.04.2026 08:30');

            type('endDate-input', '30.09.2026 18:00');
            expect(form.get('endDate')!.value?.format('YYYY-MM-DD HH:mm')).toBe('2026-09-30 18:00');
        });

        it('should not report a missing date before the field was touched', () => {
            expect(fixture.nativeElement.querySelector('#startDate-missing')).toBeNull();
            expect(pickerInput('startDate-input').getAttribute('aria-invalid')).toBe('false');
        });

        it('should report a missing required date once the field was touched and describe the input with the message', () => {
            form.get('startDate')!.markAsTouched();
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('#startDate-missing')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('#endDate-missing')).toBeNull();
            expect(pickerInput('startDate-input').getAttribute('aria-invalid')).toBe('true');
            const description = document.getElementById(pickerInput('startDate-input').getAttribute('aria-describedby')!);
            expect(description).not.toBeNull();
            expect(description!.querySelector('#startDate-missing')).not.toBeNull();
            expect(pickerInput('startDate-input').getAttribute('aria-required')).toBe('true');
        });

        it('should report every missing date after the form was marked as touched by a submit attempt', () => {
            form.markAllAsTouched();
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('#startDate-missing')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('#endDate-missing')).not.toBeNull();
        });

        it('should leave text that is not a date to the picker and block the form', () => {
            type('startDate-input', '13.06.');
            form.markAllAsTouched();
            fixture.detectChanges();

            expect(form.get('startDate')!.hasError('invalidDate')).toBe(true);
            expect(form.invalid).toBe(true);
            expect(fixture.nativeElement.querySelector('#startDate-missing')).toBeNull();
            expect(fixture.nativeElement.querySelector('#startDate-input-error')).not.toBeNull();
        });

        it('should mark both pickers invalid when the date range is invalid', () => {
            form.patchValue({ startDate: dayjs('2026-09-30T08:00'), endDate: dayjs('2026-04-01T08:00') });
            fixture.componentRef.setInput('dateRangeInvalid', true);
            fixture.detectChanges();

            expect(pickerInput('startDate-input').getAttribute('aria-invalid')).toBe('true');
            expect(pickerInput('endDate-input').getAttribute('aria-invalid')).toBe('true');
            expect(fixture.nativeElement.querySelector('#startDate-missing')).toBeNull();
        });
    });

    describe('additional test course', () => {
        const checkbox = () => fixture.nativeElement.querySelector('input#additionalTestCourse') as HTMLInputElement;

        it('should offer an unchecked checkbox for a regular course', () => {
            expect(checkbox()).not.toBeNull();
            expect(checkbox().checked).toBe(false);
            expect(checkbox().getAttribute('aria-describedby')).toBe('additionalTestCourseHint');
            expect(fixture.nativeElement.querySelector('#additionalTestCourseHint')).not.toBeNull();
        });

        it('should write the choice to the form', () => {
            checkbox().click();
            fixture.detectChanges();

            expect(form.get('additionalTestCourse')!.value).toBe(true);
        });

        it('should not offer the checkbox for a request that is a test course itself', () => {
            form.get('testCourse')!.setValue(true);
            fixture.detectChanges();

            expect(checkbox()).toBeNull();
        });
    });

    describe('previous course', () => {
        const previousCourse = () => fixture.nativeElement.querySelector('[data-testid="previous-course"]') as HTMLElement | null;

        it('should not offer the choice when the user has no course to continue', () => {
            expect(previousCourse()).toBeNull();
        });

        it('should offer the courses of the user for a regular course', () => {
            fixture.componentRef.setInput('previousCourseOptions', [{ id: 7, label: 'Software Engineering (WS24/25)' }]);
            fixture.detectChanges();

            expect(previousCourse()).not.toBeNull();
        });

        it('should keep showing the course of an existing request that is not among the options', () => {
            form.get('previousCourseId')!.setValue(9);
            fixture.detectChanges();

            expect(previousCourse()).not.toBeNull();
        });

        it('should keep the choice visible while a search on the server finds no course', () => {
            fixture.componentRef.setInput('previousCourseSearchable', true);
            fixture.componentRef.setInput('previousCourseOptions', []);
            fixture.detectChanges();

            expect(previousCourse()).not.toBeNull();
        });

        it('should pass the text typed into the select on to the parent', () => {
            const searches: string[] = [];
            component.previousCourseSearch.subscribe((searchTerm) => searches.push(searchTerm));
            fixture.componentRef.setInput('previousCourseOptions', [{ id: 7, label: 'Software Engineering (WS24/25)' }]);
            fixture.detectChanges();

            fixture.debugElement.query(By.css('[data-testid="previous-course"] tumaet-ui-select')).componentInstance.filterTextChange.emit('soft');

            expect(searches).toEqual(['soft']);
        });

        it('should not offer the choice for a request that is a test course', () => {
            fixture.componentRef.setInput('previousCourseOptions', [{ id: 7, label: 'Software Engineering (WS24/25)' }]);
            form.get('testCourse')!.setValue(true);
            fixture.detectChanges();

            expect(previousCourse()).toBeNull();
        });
    });

    describe('grade-relevant', () => {
        const checkbox = () => fixture.nativeElement.querySelector('input#gradeRelevant') as HTMLInputElement;
        const hint = () => fixture.nativeElement.querySelector('#gradeRelevantHint') as HTMLElement;

        it('should show a checked, enabled checkbox for a regular course', () => {
            expect(checkbox().checked).toBe(true);
            expect(checkbox().disabled).toBe(false);
        });

        it('should show the checkbox unchecked and disabled for a test course', () => {
            form.get('testCourse')!.setValue(true);
            fixture.detectChanges();

            expect(checkbox().checked).toBe(false);
            expect(checkbox().disabled).toBe(true);
        });

        it('should describe the checkbox with the hint, also while it is disabled', () => {
            expect(checkbox().getAttribute('aria-describedby')).toBe('gradeRelevantHint');
            expect(hint()).not.toBeNull();

            form.get('testCourse')!.setValue(true);
            fixture.detectChanges();

            expect(checkbox().getAttribute('aria-describedby')).toBe('gradeRelevantHint');
            expect(checkbox().disabled).toBe(true);
        });

        it('should swap the hint for a test course', () => {
            const translatedKey = () => fixture.debugElement.query(By.css('#gradeRelevantHint')).injector.get(TranslateDirective).jhiTranslate();
            expect(translatedKey()).toBe('artemisApp.courseRequest.form.gradeRelevantHint');

            form.get('testCourse')!.setValue(true);
            fixture.detectChanges();

            expect(translatedKey()).toBe('artemisApp.courseRequest.form.gradeRelevantTestCourseHint');
        });

        it('should store the choice made on the checkbox in the form', () => {
            checkbox().click();
            fixture.detectChanges();

            expect(form.get('gradeRelevant')!.value).toBe(false);
            expect(form.get('gradeRelevant')!.dirty).toBe(true);
            expect(checkbox().checked).toBe(false);
        });

        it('should bring the previous choice back when the test course is unchecked', () => {
            form.get('gradeRelevant')!.setValue(false);
            form.get('testCourse')!.setValue(true);
            fixture.detectChanges();
            expect(checkbox().checked).toBe(false);

            form.get('testCourse')!.setValue(false);
            fixture.detectChanges();

            expect(checkbox().disabled).toBe(false);
            expect(checkbox().checked).toBe(false);
            form.get('gradeRelevant')!.setValue(true);
            fixture.detectChanges();
            expect(checkbox().checked).toBe(true);
        });

        it('should follow a form reset regardless of which control is written first', () => {
            form.reset({ gradeRelevant: true, testCourse: true });
            fixture.detectChanges();
            expect(checkbox().checked).toBe(false);
            expect(checkbox().disabled).toBe(true);

            form.reset({ gradeRelevant: false, testCourse: false });
            fixture.detectChanges();
            expect(checkbox().checked).toBe(false);
            expect(checkbox().disabled).toBe(false);
        });
    });
});
