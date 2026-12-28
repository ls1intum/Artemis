import { Component, computed, effect, input, output, signal } from '@angular/core';
import { FormGroup, ReactiveFormsModule } from '@angular/forms';
import { startWith } from 'rxjs';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DatePickerControlDirective } from 'app/shared-ui/date-picker-control/date-picker-control.directive';
import { SHORT_NAME_PATTERN } from 'app/foundation/constants/input.constants';
import { generateCourseShortName } from 'app/foundation/util/semester-utils';
import { PreviousCourseOption } from 'app/course/request/course-request.model';

@Component({
    selector: 'jhi-course-request-form',
    templateUrl: './course-request-form.component.html',
    imports: [
        ReactiveFormsModule,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiDatePickerComponent,
        DatePickerControlDirective,
        TumAetUiButtonDirective,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiSelectComponent,
        TumAetUiCheckboxComponent,
    ],
})
export class CourseRequestFormComponent {
    /** The form group containing the course request fields */
    form = input.required<FormGroup>();

    /** List of available semesters */
    semesters = input.required<string[]>();

    /** Whether the date range is invalid (start >= end) */
    dateRangeInvalid = input<boolean>(false);

    /** Prefix for element IDs to ensure uniqueness when used multiple times */
    idPrefix = input<string>('');

    /** Whether to show the reason placeholder text */
    showReasonPlaceholder = input<boolean>(true);

    /** The courses that can be named as the previous instance of the requested course. The choice is only offered when there are some. */
    previousCourseOptions = input<PreviousCourseOption[]>([]);

    /** Whether the options are the result of a search on the server: an empty result then is a search without a match, and the choice stays visible. */
    previousCourseSearchable = input<boolean>(false);

    /** The text typed into the search field of the previous course select, for a parent that searches the courses on the server. */
    previousCourseSearch = output<string>();

    /** Emitted when the form values change */
    formChange = output<void>();

    protected readonly SHORT_NAME_PATTERN = SHORT_NAME_PATTERN;
    protected readonly currentTimeZone = Intl.DateTimeFormat().resolvedOptions().timeZone;

    /** Whether the course is currently marked as a test course; drives the grade-relevant checkbox and its hint. */
    protected readonly isTestCourse = signal(false);

    /** The previous course the form holds, so that the choice stays visible for a request whose course is not among the options. */
    private readonly previousCourseId = signal<number | null>(null);

    /** The options of the previous course select: the offered courses, and the one the request names if it is not among them. */
    protected readonly previousCourseChoices = computed(() => {
        const options = this.previousCourseOptions();
        const current = this.previousCourseId();
        return current !== null && !options.some((option) => option.id === current) ? [...options, { id: current, label: String(current) }] : options;
    });

    /** The choice is not offered for a test course, which is not an instance of a recurring course, nor when there is nothing to choose. */
    protected readonly showPreviousCourse = computed(() => !this.isTestCourse() && (this.previousCourseChoices().length > 0 || this.previousCourseSearchable()));

    /** The value the grade-relevant control holds, i.e. the choice for a regular course. It is kept while the course is marked as a test course. */
    private readonly gradeRelevantChoice = signal(true);

    /**
     * What the grade-relevant checkbox shows. A test course is never grade-relevant, so it shows unchecked (and disabled). The control itself keeps the choice
     * for a regular course, so unchecking "test course" brings it back, whatever the order in which a form reset writes the two controls.
     */
    protected readonly gradeRelevantChecked = computed(() => !this.isTestCourse() && this.gradeRelevantChoice());

    constructor() {
        effect((onCleanup) => {
            const testCourse = this.form().get('testCourse');
            const gradeRelevant = this.form().get('gradeRelevant');
            const previousCourse = this.form().get('previousCourseId');
            const subscriptions = [
                previousCourse?.valueChanges.pipe(startWith(previousCourse.value)).subscribe((value) => this.previousCourseId.set(value ?? null)),
                testCourse?.valueChanges.pipe(startWith(testCourse.value)).subscribe((value) => this.isTestCourse.set(!!value)),
                gradeRelevant?.valueChanges.pipe(startWith(gradeRelevant.value)).subscribe((value) => this.gradeRelevantChoice.set(value ?? true)),
            ];
            onCleanup(() => subscriptions.forEach((subscription) => subscription?.unsubscribe()));
        });
    }

    /**
     * Stores the choice made on the grade-relevant checkbox in the form.
     *
     * @param checked whether the user checked the box
     */
    protected onGradeRelevantChange(checked: boolean): void {
        const gradeRelevant = this.form().get('gradeRelevant');
        gradeRelevant?.setValue(checked);
        gradeRelevant?.markAsDirty();
    }

    /**
     * Whether a required date is missing once the user touched the field or tried to submit. Text the picker cannot parse also
     * leaves the control without a date, but the picker explains that case itself, so it does not count as missing here.
     *
     * @param controlName the name of the date control in the form
     */
    protected isDateMissing(controlName: 'startDate' | 'endDate'): boolean {
        const control = this.form().get(controlName);
        return !!control?.touched && !!control.hasError('required') && !control.hasError('invalidDate');
    }

    generateShortName(): void {
        const formGroup = this.form();
        const title = formGroup.get('title')?.value ?? '';
        const semester = formGroup.get('semester')?.value ?? '';
        const shortName = generateCourseShortName(title, semester);
        formGroup.patchValue({ shortName });
        this.formChange.emit();
    }
}
