import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { provideTranslateService } from '@ngx-translate/core';
import { MockComponent, MockDirective } from 'ng-mocks';
import { CourseRequest } from 'app/course/request/course-request.model';
import dayjs from 'dayjs/esm';
import { of, throwError } from 'rxjs';

import { CourseRequestComponent } from 'app/course/request/course-request.component';
import { CourseForImportDTOPagingService } from 'app/course/shared/services/course-for-import-dto-paging-service';
import { CourseRequestService } from 'app/course/request/course-request.service';
import { CourseRequestFormComponent } from 'app/course/request/course-request-form.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { getSemesterDateRange } from 'app/foundation/util/semester-utils';

describe('CourseRequestComponent', () => {
    let component: CourseRequestComponent;
    let courseRequestService: {
        create: ReturnType<typeof vi.fn>;
        findAdminOverview: ReturnType<typeof vi.fn>;
        acceptRequest: ReturnType<typeof vi.fn>;
        rejectRequest: ReturnType<typeof vi.fn>;
    };
    let courseSearchService: { search: ReturnType<typeof vi.fn> };
    let alertService: {
        success: ReturnType<typeof vi.fn>;
        error: ReturnType<typeof vi.fn>;
        warning: ReturnType<typeof vi.fn>;
    };

    beforeEach(async () => {
        courseRequestService = {
            create: vi.fn(),
            findAdminOverview: vi.fn(),
            acceptRequest: vi.fn(),
            rejectRequest: vi.fn(),
        };

        alertService = {
            success: vi.fn(),
            error: vi.fn(),
            warning: vi.fn(),
        };

        courseSearchService = {
            search: vi.fn().mockReturnValue(of({ resultsOnPage: [{ id: 7, title: 'Software Engineering', shortName: 'se25', semester: 'WS25/26' }], numberOfPages: 1 })),
        };

        await TestBed.configureTestingModule({
            imports: [CourseRequestComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: CourseRequestService, useValue: courseRequestService },
                { provide: CourseForImportDTOPagingService, useValue: courseSearchService },
                { provide: AlertService, useValue: alertService },
                provideTranslateService(),
            ],
        })
            .overrideComponent(CourseRequestComponent, {
                set: {
                    imports: [
                        MockComponent(CourseRequestFormComponent),
                        MockComponent(FormFooterComponent),
                        MockComponent(FormSectionComponent),
                        MockDirective(TranslateDirective),
                    ],
                },
            })
            .compileComponents();

        component = TestBed.createComponent(CourseRequestComponent).componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should mark invalid date ranges and not submit', () => {
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-10'),
            endDate: dayjs('2025-01-05'),
        });

        component.submit();

        expect(component.dateRangeInvalid()).toBe(true);
        expect(courseRequestService.create).not.toHaveBeenCalled();
    });

    it('should name the fields that are missing in the footer and forget them once they are filled in', () => {
        const fixture = TestBed.createComponent(CourseRequestComponent);
        fixture.detectChanges();
        const footer = fixture.debugElement.query(By.directive(FormFooterComponent)).componentInstance as FormFooterComponent;
        const blockingFields = () => footer.invalidReasons().map((reason) => reason.field?.elementId);

        expect(blockingFields()).toEqual(['title', 'shortName', 'reason']);

        fixture.componentInstance.form.patchValue({ title: 'New Course', shortName: 'ABC', reason: 'A valid reason' });
        fixture.detectChanges();

        expect(blockingFields()).toEqual([]);
    });

    it('should name the end date in the footer until the course ends after it starts', () => {
        component.form.patchValue({ title: 'New Course', shortName: 'ABC', reason: 'A valid reason', startDate: dayjs('2025-01-10'), endDate: dayjs('2025-01-05') });

        expect(component['invalidReasons']().map((reason) => reason.field?.elementId)).toEqual(['endDate-input']);

        component.form.patchValue({ endDate: dayjs('2025-02-01') });

        expect(component['invalidReasons']()).toEqual([]);
    });

    it('should go back to the courses on cancel', () => {
        const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

        component['cancel']();

        expect(navigateSpy).toHaveBeenCalledExactlyOnceWith(['/courses']);
    });

    it('should submit when the form is valid', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
            testCourse: true,
        });

        component.submit();

        expect(component.dateRangeInvalid()).toBe(false);
        expect(courseRequestService.create).toHaveBeenCalledWith(
            expect.objectContaining({
                title: 'New Course',
                shortName: 'ABC',
                testCourse: true,
                gradeRelevant: false,
            }),
        );
        expect(alertService.success).toHaveBeenCalled();
    });

    it('should submit a regular course as grade relevant by default', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
        });

        component.submit();

        expect(courseRequestService.create).toHaveBeenCalledWith(expect.objectContaining({ testCourse: false, gradeRelevant: true }));
    });

    it('should submit the choice of a course that is not grade relevant', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
            gradeRelevant: false,
        });

        component.submit();

        expect(courseRequestService.create).toHaveBeenCalledWith(expect.objectContaining({ testCourse: false, gradeRelevant: false }));
    });

    it('should not ask for an additional test course by default', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
        });

        component.submit();

        expect(courseRequestService.create).toHaveBeenCalledWith(expect.objectContaining({ additionalTestCourse: false }));
    });

    it('should submit the request for an additional test course', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
            additionalTestCourse: true,
        });

        component.submit();

        expect(courseRequestService.create).toHaveBeenCalledWith(expect.objectContaining({ testCourse: false, additionalTestCourse: true }));
        expect(component.form.controls.additionalTestCourse.value).toBe(false);
    });

    it('should never ask for an additional test course for a request that is a test course', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
            testCourse: true,
            additionalTestCourse: true,
        });

        component.submit();

        expect(courseRequestService.create).toHaveBeenCalledWith(expect.objectContaining({ testCourse: true, additionalTestCourse: false }));
    });

    it('should offer the courses of the user as previous courses', () => {
        expect(component.previousCourseOptions()).toEqual([{ id: 7, label: 'Software Engineering (WS25/26)' }]);
    });

    it('should not offer a test course as a previous course', () => {
        courseSearchService.search.mockReturnValue(
            of({
                resultsOnPage: [
                    { id: 7, title: 'Software Engineering', semester: 'WS25/26' },
                    { id: 8, title: 'Test: Software Engineering', semester: 'WS25/26', testCourse: true },
                ],
                numberOfPages: 1,
            }),
        );

        const reloaded = TestBed.createComponent(CourseRequestComponent).componentInstance;

        expect(reloaded.previousCourseOptions().map((option) => option.id)).toEqual([7]);
    });

    it('should search the courses of the user on the server when text is typed into the select', () => {
        vi.useFakeTimers();
        try {
            courseSearchService.search.mockReturnValue(of({ resultsOnPage: [{ id: 12, title: 'Algorithms', semester: 'WS24/25' }], numberOfPages: 1 }));

            component['onPreviousCourseSearch']('algo');
            vi.advanceTimersByTime(300);

            expect(courseSearchService.search).toHaveBeenLastCalledWith(expect.objectContaining({ searchTerm: 'algo' }));
            expect(component.previousCourseOptions()).toEqual([{ id: 12, label: 'Algorithms (WS24/25)' }]);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should keep the chosen previous course and its name when a search no longer lists it', () => {
        vi.useFakeTimers();
        try {
            component.form.patchValue({ previousCourseId: 7 });
            courseSearchService.search.mockReturnValue(of({ resultsOnPage: [{ id: 12, title: 'Algorithms', semester: 'WS24/25' }], numberOfPages: 1 }));

            component['onPreviousCourseSearch']('algo');
            vi.advanceTimersByTime(300);

            expect(component.previousCourseOptions().map((option) => option.id)).toEqual([12, 7]);
            expect(component.previousCourseOptions()[1].label).toBe('Software Engineering (WS25/26)');
        } finally {
            vi.useRealTimers();
        }
    });

    it('should keep the options that are shown when a search fails', () => {
        vi.useFakeTimers();
        try {
            courseSearchService.search.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

            component['onPreviousCourseSearch']('algo');
            vi.advanceTimersByTime(300);

            expect(component.previousCourseOptions().map((option) => option.id)).toEqual([7]);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should keep offering the choice while a search finds no course', () => {
        expect(component.previousCourseSearchable()).toBe(true);
    });

    it('should keep offering the choice when the first page lists only test courses', () => {
        // the server pages before the test courses are left out, so a regular course may be on a later page and be found by typing
        courseSearchService.search.mockReturnValue(
            of({ resultsOnPage: [{ id: 8, title: 'Test: Software Engineering', semester: 'WS25/26', testCourse: true }], numberOfPages: 2 }),
        );

        const reloaded = TestBed.createComponent(CourseRequestComponent).componentInstance;

        expect(reloaded.previousCourseOptions()).toEqual([]);
        expect(reloaded.previousCourseSearchable()).toBe(true);
    });

    it('should not offer the choice to a user without courses', () => {
        courseSearchService.search.mockReturnValue(of({ resultsOnPage: [], numberOfPages: 0 }));

        const reloaded = TestBed.createComponent(CourseRequestComponent).componentInstance;

        expect(reloaded.previousCourseSearchable()).toBe(false);
    });

    it('should apply the response of a search that found nothing, which omits the list of results', () => {
        vi.useFakeTimers();
        try {
            expect(component.previousCourseOptions().length).toBeGreaterThan(0);
            courseSearchService.search.mockReturnValue(of({ numberOfPages: 0 }));

            component['onPreviousCourseSearch']('no such course');
            vi.advanceTimersByTime(300);

            expect(component.previousCourseOptions()).toEqual([]);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should submit the previous course of the request and forget it afterwards', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
            previousCourseId: 7,
        });

        component.submit();

        expect(courseRequestService.create).toHaveBeenCalledWith(expect.objectContaining({ previousCourseId: 7 }));
        expect(component.form.controls.previousCourseId.value).toBeNull();
    });

    it('should not send a previous course when none is chosen', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
        });

        component.submit();

        expect(courseRequestService.create.mock.calls[0][0].previousCourseId).toBeUndefined();
    });

    it('should never send a previous course for a request that is a test course', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
            startDate: dayjs('2025-01-01'),
            endDate: dayjs('2025-02-01'),
            testCourse: true,
            previousCourseId: 7,
        });

        component.submit();

        expect(courseRequestService.create.mock.calls[0][0].previousCourseId).toBeUndefined();
    });

    it('should handle short name conflict error and apply suggested short name', () => {
        const suggestedShortName = 'NC2025';
        const errorResponse = new HttpErrorResponse({
            error: {
                errorKey: 'courseShortNameExists',
                params: { suggestedShortName },
            },
            status: 400,
        });
        courseRequestService.create.mockReturnValue(throwError(() => errorResponse));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'EXISTING',
            reason: 'A valid reason for the request',
        });

        component.submit();

        expect(alertService.warning).toHaveBeenCalledWith('artemisApp.courseRequest.form.shortNameNotUnique', { suggestedShortName });
        expect(component.form.get('shortName')?.value).toBe(suggestedShortName);
        expect(component.isSubmitting()).toBe(false);
    });

    it.each([
        'courseRequestTestCourseShortNameExists',
        'courseRequestTestCourseTitleTooLong',
        'courseRequestTestCourseWithPreviousCourse',
        'courseRequestPreviousCourseIsTestCourse',
        'courseRequestPreviousCourseNotEarlier',
    ])('should leave the message for %s to the alert service', (errorKey) => {
        const errorResponse = new HttpErrorResponse({ error: { errorKey, params: { shortName: 'testNC' } }, status: 400 });
        courseRequestService.create.mockReturnValue(throwError(() => errorResponse));
        component.form.patchValue({
            title: 'New Course',
            semester: 'WS25/26',
            shortName: 'NC1',
            startDate: dayjs('2025-10-01'),
            endDate: dayjs('2026-03-31'),
            additionalTestCourse: true,
            reason: 'A valid reason for the request',
        });

        component.submit();

        // The alert service translates the key of the server, a second generic message would only repeat it
        expect(courseRequestService.create).toHaveBeenCalledOnce();
        expect(alertService.warning).not.toHaveBeenCalled();
        expect(alertService.error).not.toHaveBeenCalled();
        expect(component.isSubmitting()).toBe(false);
        // The form keeps the input, so the requester can change the short name or deselect the option
        expect(component.form.get('additionalTestCourse')?.value).toBe(true);
    });

    it('should handle course request short name conflict error', () => {
        const suggestedShortName = 'NC2025';
        const errorResponse = new HttpErrorResponse({
            error: {
                errorKey: 'courseRequestShortNameExists',
                params: { suggestedShortName },
            },
            status: 400,
        });
        courseRequestService.create.mockReturnValue(throwError(() => errorResponse));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'EXISTING',
            reason: 'A valid reason for the request',
        });

        component.submit();

        expect(alertService.warning).toHaveBeenCalledWith('artemisApp.courseRequest.form.shortNameNotUnique', { suggestedShortName });
        expect(component.form.get('shortName')?.value).toBe(suggestedShortName);
    });

    it('should not submit when semester is empty', () => {
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            semester: '',
            reason: 'A valid reason for the request',
        });

        component.submit();

        expect(component.form.get('semester')?.invalid).toBe(true);
        expect(courseRequestService.create).not.toHaveBeenCalled();
    });

    it('should have semester pre-filled with default value', () => {
        // The semester should be pre-filled based on the default semester logic
        expect(component.form.get('semester')?.value).toBeTruthy();
        expect(component.form.get('semester')?.value).toMatch(/^(WS|SS)\d+/);
    });

    it('should reset form after successful submission', () => {
        courseRequestService.create.mockReturnValue(of({} as CourseRequest));
        component.form.patchValue({
            title: 'New Course',
            shortName: 'ABC',
            reason: 'A valid reason for the request',
        });

        component.submit();

        expect(component.form.get('title')?.value).toBe('');
        expect(component.form.get('shortName')?.value).toBe('');
        expect(component.form.get('reason')?.value).toBe('');
        expect(component.isSubmitting()).toBe(false);
    });

    it('should not submit when form is invalid', () => {
        component.form.patchValue({
            title: '', // Invalid - required
            shortName: 'ABC',
            reason: 'A valid reason',
        });

        component.submit();

        expect(courseRequestService.create).not.toHaveBeenCalled();
        expect(component.form.get('title')?.touched).toBe(true);
    });

    describe('required dates', () => {
        it('prefills the dates from the default semester', () => {
            const semester = component.form.get('semester')!.value!;
            const range = getSemesterDateRange(semester)!;

            expect(component.form.get('startDate')!.value!.isSame(range.startDate)).toBe(true);
            expect(component.form.get('endDate')!.value!.isSame(range.endDate)).toBe(true);
        });

        it('marks the form invalid when a date is cleared', () => {
            component.form.get('startDate')!.setValue(undefined);

            expect(component.form.get('startDate')!.valid).toBe(false);
            expect(component.form.invalid).toBe(true);
        });

        it('follows the semester while the dates are untouched', () => {
            component.form.get('semester')!.setValue('WS25/26');
            component.form.get('semester')!.setValue('SS26');

            expect(component.form.get('startDate')!.value!.format('YYYY-MM-DD')).toBe('2026-04-01');
            expect(component.form.get('endDate')!.value!.format('YYYY-MM-DD')).toBe('2026-09-30');
        });

        it('keeps a hand-picked date when the semester changes', () => {
            component.form.get('semester')!.setValue('WS25/26');
            component.form.get('startDate')!.setValue(dayjs('2025-11-05'));
            component.form.get('semester')!.setValue('SS26');

            expect(component.form.get('startDate')!.value!.format('YYYY-MM-DD')).toBe('2025-11-05');
        });
    });
});
