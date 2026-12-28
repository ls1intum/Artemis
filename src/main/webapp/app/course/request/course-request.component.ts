import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { Router } from '@angular/router';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { EMPTY, Observable, Subject, catchError, debounceTime, distinctUntilChanged, map, switchMap } from 'rxjs';

import { CourseRequestService } from 'app/course/request/course-request.service';
import { CourseRequestFormComponent } from 'app/course/request/course-request-form.component';
import { BaseCourseRequest, COURSE_REQUEST_ALERTED_ERROR_KEYS, PreviousCourseOption, toPreviousCourseOptions } from 'app/course/request/course-request.model';
import { CourseForImportDTOPagingService } from 'app/course/shared/services/course-for-import-dto-paging-service';
import { SearchTermPageableSearch, SortingOrder } from 'app/foundation/pagination/pageable-table';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { applySemesterToDates, getCurrentAndFutureSemesters, getDefaultSemester, getSemesterDateRange } from 'app/foundation/util/semester-utils';
import { regexValidator } from 'app/shared-ui/form/shortname-validator.directive';
import { onError } from 'app/foundation/util/global.utils';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { ValidationField, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { SHORT_NAME_PATTERN } from 'app/foundation/constants/input.constants';

/** How many courses the search offers as the previous course at once. Typing in the select searches the courses of the user on the server. */
const PREVIOUS_COURSE_OPTION_LIMIT = 100;

/** How long the select waits after a keystroke before it searches. */
const PREVIOUS_COURSE_SEARCH_DEBOUNCE_MS = 300;

/** The controls that can keep the request from being submitted, in the order of the form. */
const VALIDATED_FIELDS: readonly (ValidationField & { control: string })[] = [
    { control: 'title', labelKey: 'artemisApp.courseRequest.form.title', elementId: 'title' },
    { control: 'shortName', labelKey: 'artemisApp.courseRequest.form.shortName', elementId: 'shortName' },
    { control: 'semester', labelKey: 'artemisApp.courseRequest.form.semester', elementId: 'semester' },
    { control: 'startDate', labelKey: 'artemisApp.courseRequest.form.startDate', elementId: 'startDate-input' },
    { control: 'endDate', labelKey: 'artemisApp.courseRequest.form.endDate', elementId: 'endDate-input' },
    { control: 'reason', labelKey: 'artemisApp.courseRequest.form.reason', elementId: 'reason' },
];

@Component({
    selector: 'jhi-course-request',
    templateUrl: './course-request.component.html',
    imports: [ReactiveFormsModule, TranslateDirective, CdkScrollable, CourseRequestFormComponent, FormFooterComponent, FormSectionComponent],
})
export class CourseRequestComponent {
    private fb = inject(FormBuilder);
    private courseRequestService = inject(CourseRequestService);
    private alertService = inject(AlertService);
    private courseSearchService = inject(CourseForImportDTOPagingService);
    private router = inject(Router);

    protected readonly semesters = getCurrentAndFutureSemesters();

    readonly isSubmitting = signal(false);

    private readonly defaultSemester = getDefaultSemester();
    private readonly defaultRange = getSemesterDateRange(this.defaultSemester);
    private previousSemester: string | undefined = this.defaultSemester;

    form = this.fb.group({
        title: ['', [Validators.required, Validators.maxLength(255)]],
        shortName: ['', [Validators.required, Validators.minLength(3), regexValidator(SHORT_NAME_PATTERN)]],
        semester: [this.defaultSemester, [Validators.required]],
        startDate: [this.defaultRange?.startDate, [Validators.required]],
        endDate: [this.defaultRange?.endDate, [Validators.required]],
        testCourse: [false],
        gradeRelevant: [true],
        additionalTestCourse: [false],
        previousCourseId: [null as number | null],
        reason: ['', [Validators.required]],
    });

    private readonly formEvent = toSignal(this.form.events);

    /** Whether both dates are set and the course would not end after it starts. */
    readonly dateRangeInvalid = computed(() => {
        this.formEvent();
        const { startDate, endDate } = this.form.getRawValue();
        return !!startDate && !!endDate && !startDate.isBefore(endDate);
    });

    /** The fields that keep the request from being submitted, for the footer. */
    protected readonly invalidReasons = computed<ValidationReason[]>(() => {
        this.formEvent();
        return VALIDATED_FIELDS.filter(({ control }) => this.form.get(control)?.invalid || (control === 'endDate' && this.dateRangeInvalid())).map((field) => ({
            translateKey: field.labelKey,
            translateValues: {},
            field,
        }));
    });

    /** The courses the user can continue with the requested course: those the user is at least an editor of. */
    readonly previousCourseOptions = signal<PreviousCourseOption[]>([]);

    /** Whether the user has courses to continue, so the choice stays visible while a search finds none. */
    readonly previousCourseSearchable = signal(false);

    private readonly previousCourseSearchTerms = new Subject<string>();

    /** Every option seen so far, so the chosen course keeps its label when a search no longer lists it. */
    private readonly knownPreviousCourseOptions = new Map<number, PreviousCourseOption>();

    constructor() {
        this.loadPreviousCourseOptions();
        this.previousCourseSearchTerms
            .pipe(
                debounceTime(PREVIOUS_COURSE_SEARCH_DEBOUNCE_MS),
                distinctUntilChanged(),
                // A failed search keeps the options that are shown
                switchMap((searchTerm) => this.searchPreviousCourses(searchTerm).pipe(catchError(() => EMPTY))),
                takeUntilDestroyed(),
            )
            .subscribe(({ options }) => this.setPreviousCourseOptions(options));
        this.form.controls.semester.valueChanges.pipe(takeUntilDestroyed()).subscribe((semester) => {
            this.applySemesterDateRange(semester ?? undefined);
        });
    }

    private loadPreviousCourseOptions(): void {
        this.searchPreviousCourses('')
            .pipe(takeUntilDestroyed())
            .subscribe({
                next: ({ options, courseCount }) => {
                    // The server pages before the test courses are left out, so a first page of test courses only must not hide the choice
                    this.previousCourseSearchable.set(courseCount > 0);
                    this.setPreviousCourseOptions(options);
                },
                // The previous course is optional: without the list the form simply does not offer the choice
                error: () => this.previousCourseOptions.set([]),
            });
    }

    /**
     * Searches the courses the user can continue, the most recent semesters first.
     *
     * @param searchTerm the text to find in the course titles, empty for the first courses
     * @return the courses the requested course can continue, and how many courses the server listed before the test courses were left out
     */
    private searchPreviousCourses(searchTerm: string): Observable<{ options: PreviousCourseOption[]; courseCount: number }> {
        const page: SearchTermPageableSearch = {
            searchTerm,
            page: 1,
            pageSize: PREVIOUS_COURSE_OPTION_LIMIT,
            sortedColumn: 'SEMESTER',
            sortingOrder: SortingOrder.DESCENDING,
        };
        return this.courseSearchService.search(page).pipe(
            map((result) => {
                // The server omits the list when the search finds nothing
                const courses = result.resultsOnPage ?? [];
                return { options: toPreviousCourseOptions(courses), courseCount: courses.length };
            }),
        );
    }

    /**
     * Offers the options, and the chosen course too if the options do not list it.
     *
     * @param options the options found
     */
    private setPreviousCourseOptions(options: PreviousCourseOption[]): void {
        options.forEach((option) => this.knownPreviousCourseOptions.set(option.id, option));
        const chosen = this.form.controls.previousCourseId.value;
        const chosenOption = chosen !== null ? this.knownPreviousCourseOptions.get(chosen) : undefined;
        this.previousCourseOptions.set(chosenOption && !options.some((option) => option.id === chosenOption.id) ? [...options, chosenOption] : options);
    }

    /**
     * Searches the courses of the user for the text typed into the select.
     *
     * @param searchTerm the text typed into the search field
     */
    protected onPreviousCourseSearch(searchTerm: string): void {
        this.previousCourseSearchTerms.next(searchTerm);
    }

    /**
     * Applies the range of the newly selected semester to the two date controls, unless the user picked a date by
     * hand.
     *
     * @param semester the newly selected semester
     */
    private applySemesterDateRange(semester: string | undefined): void {
        const { startDate, endDate } = applySemesterToDates(
            semester,
            this.previousSemester,
            this.form.controls.startDate.value ?? undefined,
            this.form.controls.endDate.value ?? undefined,
        );
        this.previousSemester = semester;
        this.form.controls.startDate.setValue(startDate);
        this.form.controls.endDate.setValue(endDate);
    }

    /** Leaves the form without a request, back to the courses of the user. */
    protected cancel(): void {
        void this.router.navigate(['/courses']);
    }

    submit() {
        if (this.form.invalid) {
            this.form.markAllAsTouched();
            return;
        }
        if (this.dateRangeInvalid()) {
            return;
        }
        const startDate = this.form.get('startDate')!.value!;
        const endDate = this.form.get('endDate')!.value!;

        const testCourse = this.form.get('testCourse')!.value ?? false;
        const payload: BaseCourseRequest = {
            title: this.form.get('title')!.value!,
            shortName: this.form.get('shortName')!.value!,
            semester: this.form.get('semester')!.value!,
            startDate,
            endDate,
            testCourse,
            // A test course is never grade relevant, whatever the (disabled) control still holds
            gradeRelevant: !testCourse && (this.form.get('gradeRelevant')!.value ?? true),
            // A test course cannot ask for another one, whatever the (hidden) control still holds
            additionalTestCourse: !testCourse && (this.form.get('additionalTestCourse')!.value ?? false),
            // A test course is not an instance of a recurring course, whatever the (hidden) control still holds
            previousCourseId: testCourse ? undefined : (this.form.get('previousCourseId')!.value ?? undefined),
            reason: this.form.get('reason')!.value!,
        };

        this.isSubmitting.set(true);
        this.courseRequestService.create(payload).subscribe({
            next: () => {
                this.alertService.success('artemisApp.courseRequest.success');
                this.form.reset({
                    title: '',
                    shortName: '',
                    semester: this.defaultSemester,
                    startDate: this.defaultRange?.startDate,
                    endDate: this.defaultRange?.endDate,
                    testCourse: false,
                    gradeRelevant: true,
                    additionalTestCourse: false,
                    previousCourseId: null,
                    reason: '',
                });
                this.previousSemester = this.defaultSemester;
                this.isSubmitting.set(false);
            },
            error: (error: HttpErrorResponse) => {
                this.handleSubmitError(error);
                this.isSubmitting.set(false);
            },
        });
    }

    private handleSubmitError(error: HttpErrorResponse): void {
        const errorKey = error.error?.errorKey;
        const isShortNameConflict = errorKey === 'courseShortNameExists' || errorKey === 'courseRequestShortNameExists';

        if (isShortNameConflict) {
            const suggestedShortName = error.error?.params?.suggestedShortName;
            this.alertService.warning('artemisApp.courseRequest.form.shortNameNotUnique', { suggestedShortName: suggestedShortName ?? '' });
            if (suggestedShortName) {
                this.form.patchValue({ shortName: suggestedShortName });
            }
            return;
        }

        if (errorKey && COURSE_REQUEST_ALERTED_ERROR_KEYS.includes(errorKey)) {
            // The alert service already explains the problem with the additional test course or the previous course, so no generic message is added
            return;
        }

        onError(this.alertService, error);
    }
}
