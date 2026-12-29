import { Component, InputSignal, effect, inject, input, output } from '@angular/core';
import { AbstractControl, AsyncValidatorFn, FormBuilder, FormGroup, Validators } from '@angular/forms';
import { of } from 'rxjs';
import { catchError, delay, map, switchMap } from 'rxjs/operators';
import { CompetencyTaxonomy, DEFAULT_MASTERY_THRESHOLD } from 'app/atlas/shared/entities/competency.model';
import dayjs from 'dayjs/esm';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';

/**
 * Async validator to make sure that a competency title is unique within a course.
 */
export const titleUniqueValidator = (courseCompetencyApi: CourseCompetencyApi, courseId: number, excludeCompetencyId?: number): AsyncValidatorFn => {
    return (competencyTitleControl: AbstractControl<string | undefined>) => {
        return of(competencyTitleControl.value).pipe(
            delay(250),
            switchMap((title) => {
                return courseCompetencyApi.getCourseCompetencyTitles(courseId, excludeCompetencyId).pipe(
                    map((competencyTitles) => {
                        if (title && competencyTitles.includes(title)) {
                            return {
                                titleUnique: { valid: false },
                            };
                        } else {
                            return null;
                        }
                    }),
                    catchError(() => of(null)),
                );
            }),
        );
    };
};

export interface CourseCompetencyFormData {
    id?: number;
    title?: string;
    description?: string;
    softDueDate?: dayjs.Dayjs;
    taxonomy?: CompetencyTaxonomy;
    optional?: boolean;
    masteryThreshold: number;
}

@Component({
    template: '',
})
export abstract class CourseCompetencyFormComponent {
    private fb = inject(FormBuilder);
    private courseCompetencyApi = inject(CourseCompetencyApi);

    abstract formData: InputSignal<CourseCompetencyFormData>;

    isEditMode = input<boolean>(false);
    isSaving = input<boolean>(false);
    courseId = input<number>(0);
    averageStudentScore = input<number>();

    onCancel = output<void>();
    formSubmitted = output<CourseCompetencyFormData>();

    form!: FormGroup; // built in initializeForm(), called by subclasses before the form is rendered/read

    private lastPopulatedId: number | undefined;

    constructor() {
        effect(() => {
            if (!this.form) {
                this.initializeForm();
            }
            this.updateTitleUniqueValidator();
            // Populate the form only when a different entity loads. This effect also re-runs when courseId or the
            // title validity change; re-applying the loaded values then would discard the user's in-progress edits.
            const formData = this.formData();
            if (this.isEditMode() && formData && formData.id !== this.lastPopulatedId) {
                this.lastPopulatedId = formData.id;
                this.form.patchValue(formData);
            }
        });
    }

    get titleControl() {
        return this.form.get('title');
    }

    get descriptionControl() {
        return this.form.get('description');
    }

    get softDueDateControl() {
        return this.form.get('softDueDate');
    }

    get optionalControl() {
        return this.form.get('optional');
    }

    protected initializeForm() {
        if (this.form) {
            return;
        }
        this.form = this.fb.nonNullable.group({
            title: [undefined as string | undefined, [Validators.required, Validators.maxLength(255)], []],
            description: [undefined as string | undefined, [Validators.maxLength(10000)]],
            softDueDate: [undefined],
            taxonomy: [undefined as CompetencyTaxonomy | undefined],
            masteryThreshold: [DEFAULT_MASTERY_THRESHOLD, [Validators.min(0), Validators.max(100)]],
            optional: [false],
        });

        this.updateTitleUniqueValidator();
    }

    protected updateTitleUniqueValidator() {
        if (!this.form) {
            return;
        }
        const excludeCompetencyId = this.isEditMode() ? this.formData()?.id : undefined;
        this.titleControl?.setAsyncValidators(titleUniqueValidator(this.courseCompetencyApi, this.courseId(), excludeCompetencyId));
        this.titleControl?.updateValueAndValidity({ emitEvent: false });
    }
}
