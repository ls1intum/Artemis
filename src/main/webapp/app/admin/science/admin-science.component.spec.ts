import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { HttpErrorResponse, HttpHeaders, HttpResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MockProvider } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AdminScienceComponent } from 'app/admin/science/admin-science.component';
import { AdminScienceApi } from 'app/openapi/api/admin-science-api';
import { ScienceEnabledCourse } from 'app/openapi/model/science-enabled-course';
import { AlertService } from 'app/foundation/service/alert.service';
import { ScienceEventType } from 'app/openapi/model/science-event-type';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TumAetUiAutoCompleteSearchEvent } from '@tumaet/ui-angular/autocomplete';

describe('AdminScienceComponent', () => {
    let fixture: ComponentFixture<AdminScienceComponent>;
    let component: AdminScienceComponent;
    let adminScienceApi: AdminScienceApi;
    let alertService: AlertService;

    const enabledCourse: ScienceEnabledCourse = { courseId: 1, courseTitle: 'Course 1', courseShortName: 'C1', active: true };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [AdminScienceComponent],
            providers: [MockProvider(AdminScienceApi), MockProvider(AlertService), { provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        adminScienceApi = TestBed.inject(AdminScienceApi);
        alertService = TestBed.inject(AlertService);

        vi.spyOn(adminScienceApi, 'getScienceEnabledCourseHistory').mockReturnValue(of([enabledCourse]));
        vi.spyOn(adminScienceApi, 'getScienceResearchExportAudits').mockReturnValue(of([]));
        vi.spyOn(adminScienceApi, 'searchSelectableCourses').mockReturnValue(of([{ id: 1, title: 'Course 1', shortName: 'C1', semester: 'WS26' }]));

        fixture = TestBed.createComponent(AdminScienceComponent);
        component = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.unstubAllGlobals();
    });

    it('should suggest searched courses as labelled options rather than as bare ids', () => {
        fixture.detectChanges();

        component.searchCourses({ query: 'C1' } as TumAetUiAutoCompleteSearchEvent);

        expect(adminScienceApi.searchSelectableCourses).toHaveBeenCalledWith('C1', 10);
        expect(component.courseSuggestions()).toEqual([{ id: 1, label: 'C1 · Course 1 (WS26) #1' }]);
    });

    it('should not load any course before the administrator searches', () => {
        fixture.detectChanges();

        expect(adminScienceApi.searchSelectableCourses).not.toHaveBeenCalled();
    });

    it('should clear the suggestions when a search fails and keep searching afterwards', () => {
        const search = vi.mocked(adminScienceApi.searchSelectableCourses);
        fixture.detectChanges();
        component.searchCourses({ query: 'C1' } as TumAetUiAutoCompleteSearchEvent);
        expect(component.courseSuggestions()).toHaveLength(1);

        search.mockReturnValueOnce(throwError(() => new Error('boom')));
        component.searchCourses({ query: 'C2' } as TumAetUiAutoCompleteSearchEvent);
        expect(component.courseSuggestions()).toEqual([]);

        // The failure is caught inside the search, so the stream of search texts survives it.
        component.searchCourses({ query: 'C1' } as TumAetUiAutoCompleteSearchEvent);
        expect(component.courseSuggestions()).toEqual([{ id: 1, label: 'C1 · Course 1 (WS26) #1' }]);
    });

    it('should forget the chosen course once the administrator types again', () => {
        fixture.detectChanges();
        component.onCourseChange({ id: 42, label: 'Course 42 #42' });
        expect(component.courseIdToEnable()).toBe(42);

        component.onCourseChange('Cour');

        expect(component.courseIdToEnable()).toBeUndefined();
    });

    it('should load the activation history and the export audits on init', () => {
        fixture.detectChanges();

        expect(component.courses()).toEqual([enabledCourse]);
        expect(component.audits()).toEqual([]);
        expect(component.loading()).toBe(false);
    });

    it('should report a failed course load with the error text', () => {
        const alertSpy = vi.spyOn(alertService, 'error');
        vi.spyOn(adminScienceApi, 'getScienceEnabledCourseHistory').mockReturnValue(throwError(() => new Error('boom')));

        fixture.detectChanges();

        expect(alertSpy).toHaveBeenCalledWith('error.unexpectedError', { error: 'boom' });
        expect(component.loading()).toBe(false);
    });

    describe('enableCourse', () => {
        it('should do nothing without a course id', () => {
            vi.spyOn(adminScienceApi, 'enableScienceForCourse').mockReturnValue(of(enabledCourse));
            fixture.detectChanges();

            component.enableCourse();

            expect(adminScienceApi.enableScienceForCourse).not.toHaveBeenCalled();
        });

        it('should clear the input and reload after a successful enable', () => {
            vi.spyOn(adminScienceApi, 'enableScienceForCourse').mockReturnValue(of(enabledCourse));
            fixture.detectChanges();
            component.onCourseChange({ id: 42, label: 'Course 42 #42' });

            component.enableCourse();

            expect(adminScienceApi.enableScienceForCourse).toHaveBeenCalledWith(42);
            expect(component.courseIdToEnable()).toBeUndefined();
            expect(adminScienceApi.getScienceEnabledCourseHistory).toHaveBeenCalledTimes(2);
        });

        it('should keep the input and report the error when enabling fails', () => {
            const alertSpy = vi.spyOn(alertService, 'error');
            vi.spyOn(adminScienceApi, 'enableScienceForCourse').mockReturnValue(throwError(() => new Error('nope')));
            fixture.detectChanges();
            component.onCourseChange({ id: 42, label: 'Course 42 #42' });

            component.enableCourse();

            expect(alertSpy).toHaveBeenCalledWith('error.unexpectedError', { error: 'nope' });
            expect(component.courseIdToEnable()).toBe(42);
        });
    });

    it('should reload after disabling a course', () => {
        vi.spyOn(adminScienceApi, 'disableScienceForCourse').mockReturnValue(of({ ...enabledCourse, active: false }));
        fixture.detectChanges();

        component.disableCourse(enabledCourse);

        expect(adminScienceApi.disableScienceForCourse).toHaveBeenCalledWith(enabledCourse.courseId);
        expect(adminScienceApi.getScienceEnabledCourseHistory).toHaveBeenCalledTimes(2);
    });

    it('re-enables an inactive course directly from its history row', () => {
        vi.mocked(adminScienceApi.getScienceEnabledCourseHistory).mockReturnValue(of([{ ...enabledCourse, active: false }]));
        vi.spyOn(adminScienceApi, 'enableScienceForCourse').mockReturnValue(of(enabledCourse));
        fixture.detectChanges();

        fixture.nativeElement.querySelector('[data-testid="science-reenable-course-button"]').click();

        expect(adminScienceApi.enableScienceForCourse).toHaveBeenCalledWith(enabledCourse.courseId);
        expect(adminScienceApi.getScienceEnabledCourseHistory).toHaveBeenCalledTimes(2);
    });

    it('shows the stored export filters in the audit history', () => {
        vi.mocked(adminScienceApi.getScienceResearchExportAudits).mockReturnValue(
            of([
                {
                    id: 1,
                    createdBy: 'admin',
                    purpose: 'Study',
                    filter: { courseIds: [42, 43], dateFrom: '2026-01-01T00:00:00Z', dateTo: '2026-02-01T00:00:00Z', eventTypes: [ScienceEventType.IrisEntrypointImpression] },
                },
            ]),
        );
        fixture.detectChanges();

        const cells = fixture.nativeElement.querySelectorAll('[data-testid="science-export-audit-table"] tbody td');
        expect(cells[2].textContent).toContain('42, 43');
        expect(cells[3].textContent.trim()).not.toBe('');
        expect(cells[4].textContent.trim()).not.toBe('');
        expect(cells[5].textContent).toContain('IRIS__ENTRYPOINT_IMPRESSION');
    });

    it('should narrow the export filter when an event type checkbox is clicked', async () => {
        // Deliberately driven through the DOM rather than by calling toggleEventType: the binding was wired to an
        // output the component does not have, so the box moved while the filter did not - and a filter the form does
        // not reflect is exactly how an administrator ends up exporting more than they asked for.
        fixture.detectChanges();
        // ngModel writes into the control in a microtask, so the box is not actually ticked until this settles.
        await fixture.whenStable();
        fixture.detectChanges();
        const excluded = component.eventTypes[0];

        fixture.debugElement.queryAll(By.css('[data-testid="science-event-type"] input'))[0].nativeElement.click();
        fixture.detectChanges();

        expect(component.selectedEventTypes()).not.toContain(excluded);
        expect(component.selectedEventTypes()).toHaveLength(component.eventTypes.length - 1);
    });

    it('should select every event type up front so the form shows what will be exported', () => {
        fixture.detectChanges();

        expect(component.selectedEventTypes()).toEqual(component.eventTypes);
    });

    it('should report the reason the server gave rather than a transport failure', () => {
        const alertSpy = vi.spyOn(alertService, 'error');
        // The name and the already-prefixed value are what HeaderUtil.createFailureAlert actually writes; reading the
        // success-alert header instead made this whole path a no-op while the test still passed.
        const error = new HttpErrorResponse({ status: 400, headers: new HttpHeaders({ 'X-artemisApp-error': 'error.scienceExportInvalidDateRange' }) });
        vi.spyOn(adminScienceApi, 'createScienceResearchExport').mockReturnValue(throwError(() => error));
        fixture.detectChanges();
        component.exportCourseIdsToInclude.set([1]);
        component.exportPurpose.set('Study');

        component.createExport();

        expect(alertSpy).toHaveBeenCalledWith('error.scienceExportInvalidDateRange');
    });

    it('should add and remove event types from the export filter', () => {
        fixture.detectChanges();
        component.selectedEventTypes.set([]);

        component.toggleEventType(ScienceEventType.LectureOpen, true);
        component.toggleEventType(ScienceEventType.ExerciseOpen, true);
        expect(component.selectedEventTypes()).toEqual([ScienceEventType.LectureOpen, ScienceEventType.ExerciseOpen]);

        component.toggleEventType(ScienceEventType.LectureOpen, false);
        expect(component.selectedEventTypes()).toEqual([ScienceEventType.ExerciseOpen]);

        // A repeat of the same state must not list the type twice: the filter is what the export is audited by.
        component.toggleEventType(ScienceEventType.ExerciseOpen, true);
        expect(component.selectedEventTypes()).toEqual([ScienceEventType.ExerciseOpen]);
    });

    describe('createExport', () => {
        beforeEach(() => {
            vi.spyOn(adminScienceApi, 'createScienceResearchExport').mockReturnValue(of(new HttpResponse({ body: new Blob(['identity\n']) })));
            fixture.detectChanges();
        });

        it.each([
            ['no courses selected', [] as number[], 'Study'],
            ['a blank purpose', [1], '   '],
        ])('should refuse an export with %s', (_case, courseIds, purpose) => {
            const alertSpy = vi.spyOn(alertService, 'error');
            component.exportCourseIdsToInclude.set(courseIds);
            component.exportPurpose.set(purpose);

            component.createExport();

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.admin.science.export.validation');
            expect(adminScienceApi.createScienceResearchExport).not.toHaveBeenCalled();
        });

        it('should select a course for export when its checkbox is clicked', async () => {
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();

            fixture.debugElement.queryAll(By.css('[data-testid="science-export-course"] input'))[0].nativeElement.click();
            fixture.detectChanges();

            expect(component.exportCourseIdsToInclude()).toEqual([enabledCourse.courseId]);
        });

        it('should refuse an export that asks for no event types', () => {
            // The server reads an absent type filter as every type, so sending an empty one would be the broadest
            // export rather than the narrowest.
            const alertSpy = vi.spyOn(alertService, 'error');
            component.exportCourseIdsToInclude.set([1]);
            component.exportPurpose.set('Study');
            component.selectedEventTypes.set([]);

            component.createExport();

            // Its own message: the course and the purpose are both filled in, so the generic one would be misleading.
            expect(alertSpy).toHaveBeenCalledWith('artemisApp.admin.science.export.validationEventTypes');
            expect(adminScienceApi.createScienceResearchExport).not.toHaveBeenCalled();
        });

        it('should select and deselect courses without listing one twice', () => {
            component.toggleExportCourse(1, true);
            component.toggleExportCourse(2, true);
            component.toggleExportCourse(1, true);
            expect(component.exportCourseIdsToInclude()).toEqual([2, 1]);

            component.toggleExportCourse(2, false);
            expect(component.exportCourseIdsToInclude()).toEqual([1]);
        });

        it('should send the parsed filter and download the returned file', () => {
            const createObjectURL = vi.fn().mockReturnValue('blob:science');
            const revokeObjectURL = vi.fn();
            vi.stubGlobal('URL', { ...window.URL, createObjectURL, revokeObjectURL });
            const anchor = document.createElement('a');
            const click = vi.spyOn(anchor, 'click').mockImplementation(() => undefined);
            vi.spyOn(document, 'createElement').mockReturnValue(anchor);

            component.exportCourseIdsToInclude.set([1, 2]);
            component.exportPurpose.set('Study');
            component.exportFrom.set('2026-01-01T00:00');
            component.selectedEventTypes.set([ScienceEventType.LectureOpen]);

            component.createExport();

            expect(adminScienceApi.createScienceResearchExport).toHaveBeenCalledWith({
                courseIds: [1, 2],
                from: new Date('2026-01-01T00:00').toISOString(),
                to: undefined,
                eventTypes: [ScienceEventType.LectureOpen],
                purpose: 'Study',
            });
            expect(click).toHaveBeenCalledOnce();
            expect(anchor.download).toBe('science-research-export.csv');
            expect(revokeObjectURL).toHaveBeenCalledWith('blob:science');
        });

        it('should report a failed export with the error text', () => {
            const alertSpy = vi.spyOn(alertService, 'error');
            vi.spyOn(adminScienceApi, 'createScienceResearchExport').mockReturnValue(throwError(() => new Error('500')));
            component.exportCourseIdsToInclude.set([1]);
            component.exportPurpose.set('Study');

            component.createExport();

            expect(alertSpy).toHaveBeenCalledWith('error.unexpectedError', { error: '500' });
        });
    });
});

describe('AdminScienceComponent with the real API', () => {
    it('requests the export audits and shows each one as a row', async () => {
        await TestBed.configureTestingModule({
            imports: [AdminScienceComponent],
            providers: [provideHttpClient(), provideHttpClientTesting(), MockProvider(AlertService), { provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();
        const fixture = TestBed.createComponent(AdminScienceComponent);
        fixture.detectChanges();

        const request = TestBed.inject(HttpTestingController).expectOne({ method: 'GET', url: '/api/atlas/admin/science/export-audits' });
        request.flush([
            {
                id: 7,
                createdDate: '2026-03-01T12:00:00Z',
                createdBy: 'science-admin',
                purpose: 'Study on lecture use',
                filter: { courseIds: [42, 43], dateFrom: null, dateTo: null, eventTypes: [ScienceEventType.LectureOpen, ScienceEventType.ExerciseOpen] },
                fileChecksum: 'abc123',
            },
        ]);
        fixture.detectChanges();

        const table: HTMLElement = fixture.nativeElement.querySelector('[data-testid="science-export-audit-table"]');
        const cells = Array.from(table.querySelectorAll('tbody td')).map((cell) => cell.textContent?.trim());
        // The date text depends on the time zone of the machine, so only its year is checked.
        expect(cells[0]).toContain('2026');
        expect(cells.slice(1)).toEqual(['science-admin', '42, 43', '', '', 'LECTURE__OPEN, EXERCISE__OPEN', 'Study on lecture use', 'abc123']);
    });
});
