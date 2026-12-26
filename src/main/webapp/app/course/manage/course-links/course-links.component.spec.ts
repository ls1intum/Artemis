import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { provideTranslateService } from '@ngx-translate/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseForImportDTOPagingService } from 'app/course/shared/services/course-for-import-dto-paging-service';
import { CourseLinksComponent } from './course-links.component';
import { CourseLinksService } from './course-links.service';
import { CourseRelation } from 'app/course/shared/entities/course.model';

describe('CourseLinksComponent', () => {
    let fixture: ComponentFixture<CourseLinksComponent>;
    let component: CourseLinksComponent;
    let linksService: { getLinks: ReturnType<typeof vi.fn>; setPreviousCourse: ReturnType<typeof vi.fn> };
    let courseSearchService: { search: ReturnType<typeof vi.fn> };
    let alertService: { success: ReturnType<typeof vi.fn>; warning: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

    const courses = [
        { id: 5, title: 'Software Engineering', shortName: 'se26', semester: 'WS26/27', relation: CourseRelation.OTHER },
        { id: 4, title: 'Software Engineering', shortName: 'se25', semester: 'WS25/26', relation: CourseRelation.PREVIOUS_INSTANCE },
        { id: 8, title: 'Databases', shortName: 'db', semester: 'WS25/26', relation: CourseRelation.OTHER },
    ];

    function createComponent(testCourse = false) {
        fixture = TestBed.createComponent(CourseLinksComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', 5);
        fixture.componentRef.setInput('testCourse', testCourse);
        fixture.detectChanges();
    }

    beforeEach(async () => {
        linksService = { getLinks: vi.fn().mockReturnValue(of({ seriesId: 2, previousCourseId: 4 })), setPreviousCourse: vi.fn() };
        courseSearchService = { search: vi.fn().mockReturnValue(of({ resultsOnPage: courses, numberOfPages: 1 })) };
        alertService = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };

        await TestBed.configureTestingModule({
            imports: [CourseLinksComponent],
            providers: [
                provideRouter([]),
                provideTranslateService(),
                { provide: CourseLinksService, useValue: linksService },
                { provide: CourseForImportDTOPagingService, useValue: courseSearchService },
                { provide: AlertService, useValue: alertService },
            ],
        }).compileComponents();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should load the links and offer the other courses of the user, ranked by the server relative to this course', () => {
        createComponent();

        expect(linksService.getLinks).toHaveBeenCalledWith(5);
        expect(courseSearchService.search).toHaveBeenCalledWith(expect.anything(), { courseId: 5 });
        // the course itself is not offered as its own previous course
        expect(component['options']().map((option) => option.id)).toEqual([4, 8]);
        expect(component['selected']()).toBe(4);
    });

    it('should not offer a test course as the previous course', () => {
        courseSearchService.search.mockReturnValue(
            of({ resultsOnPage: [...courses, { id: 9, title: 'Test: Databases', semester: 'WS25/26', testCourse: true }], numberOfPages: 1 }),
        );
        createComponent();

        expect(component['options']().map((option) => option.id)).toEqual([4, 8]);
    });

    it('should set the chosen previous course', () => {
        linksService.setPreviousCourse.mockReturnValue(of({ seriesId: 2, previousCourseId: 8 }));
        createComponent();
        component['selected'].set(8);

        component['save']();

        expect(linksService.setPreviousCourse).toHaveBeenCalledWith(5, 8);
        expect(component['links']()).toEqual({ seriesId: 2, previousCourseId: 8 });
        expect(alertService.success).toHaveBeenCalledWith('artemisApp.course.links.saved');
    });

    it('should say so when the course shown as the previous instance is not the one that was chosen', () => {
        // the course is in the series of the chosen one already, and the previous instance is derived from the start dates
        linksService.setPreviousCourse.mockReturnValue(of({ seriesId: 2, previousCourseId: 4 }));
        createComponent();
        component['selected'].set(8);

        component['save']();

        expect(alertService.warning).toHaveBeenCalledWith('artemisApp.course.links.notDirectPrevious');
        expect(alertService.success).not.toHaveBeenCalled();
        expect(component['selected']()).toBe(4);
    });

    it('should keep showing the previous instance when the user has no role in it', () => {
        courseSearchService.search.mockReturnValue(of({ resultsOnPage: [courses[0], courses[2]], numberOfPages: 1 }));
        createComponent();

        expect(component['choices']().map((option) => option.id)).toContain(4);
    });

    it('should leave the explanation of a refused link to the alert service', () => {
        linksService.setPreviousCourse.mockReturnValue(throwError(() => ({ status: 400, error: { errorKey: 'courseLinkDifferentSeries' } })));
        createComponent();
        component['selected'].set(8);

        const onDone = vi.fn();
        component.save(onDone);

        expect(component['isSaving']()).toBe(false);
        expect(component['links']()).toEqual({ seriesId: 2, previousCourseId: 4 });
        expect(onDone).toHaveBeenCalledExactlyOnceWith(false);
        expect(component.hasUnsavedChoice()).toBe(true);
    });

    it('should remove the course from its series', () => {
        linksService.setPreviousCourse.mockReturnValue(of({}));
        createComponent();

        component['removeFromSeries']();

        expect(linksService.setPreviousCourse).toHaveBeenCalledWith(5, null);
        expect(component['links']()).toEqual({});
        expect(component['selected']()).toBeNull();
    });

    it('should only offer to save a changed choice', () => {
        createComponent();

        expect(component['hasUnsavedChoice']()).toBe(false);
        component['selected'].set(8);
        expect(component['hasUnsavedChoice']()).toBe(true);
        component['selected'].set(null);
        expect(component['hasUnsavedChoice']()).toBe(false);
    });

    it('should show the main course of a test course instead of the choice', () => {
        linksService.getLinks.mockReturnValue(of({ mainCourseId: 4 }));
        createComponent(true);

        expect(fixture.nativeElement.querySelector('[data-testid="main-course-link"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="previous-course-choice"]')).toBeNull();
        expect(component['labelOf'](4)).toBe('Software Engineering (WS25/26)');
    });

    it('should search the courses on the server when text is typed into the select', () => {
        vi.useFakeTimers();
        try {
            createComponent();
            courseSearchService.search.mockReturnValue(of({ resultsOnPage: [{ id: 12, title: 'Algorithms', semester: 'WS24/25' }], numberOfPages: 1 }));

            component['onSearch']('algo');
            vi.advanceTimersByTime(300);

            expect(courseSearchService.search).toHaveBeenLastCalledWith(expect.objectContaining({ searchTerm: 'algo' }), { courseId: 5 });
            expect(component['options']().map((option) => option.id)).toEqual([12]);
            // the previous instance stays chosen and keeps its name although the search no longer lists it
            expect(component['choices']().find((option) => option.id === 4)?.label).toBe('Software Engineering (WS25/26)');
        } finally {
            vi.useRealTimers();
        }
    });

    it('should keep the options that are shown when a search fails', () => {
        vi.useFakeTimers();
        try {
            createComponent();
            courseSearchService.search.mockReturnValue(throwError(() => ({ status: 500 })));

            component['onSearch']('algo');
            vi.advanceTimersByTime(300);

            expect(component['options']().map((option) => option.id)).toEqual([4, 8]);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should ignore the response of an earlier course when the course changes', () => {
        const slowLinks = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.getLinks.mockReturnValueOnce(slowLinks);
        createComponent();
        // the user moves on to another course while the first one is still loading
        linksService.getLinks.mockReturnValue(of({ previousCourseId: 8 }));
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();

        slowLinks.next({ seriesId: 2, previousCourseId: 4 });
        // forkJoin only emits once its sources complete, so without the cancellation the late response would be applied now
        slowLinks.complete();

        expect(component['selected']()).toBe(8);
        expect(component['links']()).toEqual({ previousCourseId: 8 });
    });

    it('should ignore the answer of a search for an earlier course when the course changes', () => {
        vi.useFakeTimers();
        try {
            createComponent();
            const slowSearch = new Subject<{ resultsOnPage: object[]; numberOfPages: number }>();
            courseSearchService.search.mockReturnValueOnce(slowSearch);
            component['onSearch']('algo');
            vi.advanceTimersByTime(300);
            // the user moves on to another course while the search for the first one is still running
            fixture.componentRef.setInput('courseId', 6);
            fixture.detectChanges();
            const optionsOfNewCourse = component['options']().map((option) => option.id);

            slowSearch.next({ resultsOnPage: [{ id: 12, title: 'Algorithms', semester: 'WS24/25' }], numberOfPages: 1 });
            slowSearch.complete();

            expect(component['options']().map((option) => option.id)).toEqual(optionsOfNewCourse);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should not replace the result of a search with the initial options when the links load slowly', () => {
        vi.useFakeTimers();
        try {
            const slowLinks = new Subject<{ seriesId: number; previousCourseId: number }>();
            linksService.getLinks.mockReturnValue(slowLinks);
            createComponent();
            courseSearchService.search.mockReturnValue(of({ resultsOnPage: [{ id: 12, title: 'Algorithms', semester: 'WS24/25' }], numberOfPages: 1 }));
            component['onSearch']('algo');
            vi.advanceTimersByTime(300);

            slowLinks.next({ seriesId: 2, previousCourseId: 4 });
            slowLinks.complete();

            expect(component['options']().map((option) => option.id)).toEqual([12]);
            expect(component['selected']()).toBe(4);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should search the same text again for the next course after a search for the earlier course was cancelled', () => {
        vi.useFakeTimers();
        try {
            createComponent();
            courseSearchService.search.mockReturnValueOnce(new Subject());
            component['onSearch']('algo');
            vi.advanceTimersByTime(300);
            fixture.componentRef.setInput('courseId', 6);
            fixture.detectChanges();
            courseSearchService.search.mockClear();

            component['onSearch']('algo');
            vi.advanceTimersByTime(300);

            expect(courseSearchService.search).toHaveBeenCalledWith(expect.objectContaining({ searchTerm: 'algo' }), { courseId: 6 });
        } finally {
            vi.useRealTimers();
        }
    });

    it('should not offer to save before the links are read, so the late read cannot undo the save', () => {
        const slowLinks = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.getLinks.mockReturnValue(slowLinks);
        createComponent();
        component['selected'].set(8);

        expect(component['hasUnsavedChoice']()).toBe(false);

        slowLinks.next({ seriesId: 2, previousCourseId: 4 });
        slowLinks.complete();
        component['selected'].set(8);

        expect(component['hasUnsavedChoice']()).toBe(true);
    });

    it('should ignore the answer of a save for an earlier course when the course changes', () => {
        const slowSave = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.setPreviousCourse.mockReturnValue(slowSave);
        createComponent();
        component['selected'].set(8);
        component['save']();
        // the user moves on to another course while the save of the first one is still running
        linksService.getLinks.mockReturnValue(of({ previousCourseId: 9 }));
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();

        slowSave.next({ seriesId: 2, previousCourseId: 8 });
        slowSave.complete();

        expect(component['links']()).toEqual({ previousCourseId: 9 });
        expect(component['selected']()).toBe(9);
        expect(component['isSaving']()).toBe(false);
        expect(alertService.success).not.toHaveBeenCalled();
    });

    it('should not offer the choice of the earlier course when the links of the next course fail to load', () => {
        createComponent();
        component['selected'].set(8);
        linksService.getLinks.mockReturnValue(throwError(() => ({ status: 500 })));
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();

        expect(component['selected']()).toBeNull();
        expect(component['links']()).toEqual({});
        expect(component['hasUnsavedChoice']()).toBe(false);
        expect(fixture.nativeElement.querySelector('[data-testid="remove-from-series"]')).toBeNull();
    });

    it('should keep the links that were read when the search for the first options fails', () => {
        courseSearchService.search.mockReturnValue(throwError(() => ({ status: 500 })));
        createComponent();

        expect(component['links']()).toEqual({ seriesId: 2, previousCourseId: 4 });
        expect(component['selected']()).toBe(4);
        expect(component['loaded']()).toBe(true);
    });

    it('should ignore the answer of a save from an earlier visit of the same course', () => {
        const firstSave = new Subject<{ seriesId: number; previousCourseId: number }>();
        const secondSave = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.setPreviousCourse.mockReturnValueOnce(firstSave).mockReturnValueOnce(secondSave);
        createComponent();
        component['selected'].set(8);
        component['save']();
        // the user visits another course and comes back before the first save has answered
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();
        fixture.componentRef.setInput('courseId', 5);
        fixture.detectChanges();
        component['selected'].set(9);
        component['save']();

        firstSave.next({ seriesId: 2, previousCourseId: 8 });

        // neither the choice of the current visit nor its busy state is touched by the answer of the first save
        expect(component['selected']()).toBe(9);
        expect(component['isSaving']()).toBe(true);
        expect(alertService.success).not.toHaveBeenCalled();
    });

    it('should refresh a returning course when an earlier save finishes while the options are still loading', () => {
        const save = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.setPreviousCourse.mockReturnValue(save);
        createComponent();
        component['selected'].set(8);
        component['save']();
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();

        const options = new Subject<{ resultsOnPage: typeof courses; numberOfPages: number }>();
        courseSearchService.search.mockReturnValueOnce(options);
        fixture.componentRef.setInput('courseId', 5);
        fixture.detectChanges();
        expect(component['loaded']()).toBe(false);

        // The link read has completed with the old value. The options response is still pending.
        linksService.getLinks.mockReturnValue(of({ seriesId: 2, previousCourseId: 8 }));
        save.next({ seriesId: 2, previousCourseId: 8 });
        options.next({ resultsOnPage: courses, numberOfPages: 1 });
        options.complete();

        expect(component['loaded']()).toBe(true);
        expect(component['links']().previousCourseId).toBe(8);
        expect(component['selected']()).toBe(8);
        expect(alertService.success).not.toHaveBeenCalled();
    });

    it('should read the links again when the answer of a save arrives after the course was loaded again', () => {
        const firstSave = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.setPreviousCourse.mockReturnValue(firstSave);
        createComponent();
        component['selected'].set(8);
        component['save']();
        // the user visits another course and comes back, and the second load reads the links before the save was stored
        linksService.getLinks.mockReturnValueOnce(of({ previousCourseId: 9 })).mockReturnValueOnce(of({ seriesId: 2, previousCourseId: 4 }));
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();
        fixture.componentRef.setInput('courseId', 5);
        fixture.detectChanges();
        expect(component['links']()).toEqual({ seriesId: 2, previousCourseId: 4 });
        linksService.getLinks.mockClear();
        linksService.getLinks.mockReturnValueOnce(of({ seriesId: 2, previousCourseId: 8 }));

        firstSave.next({ seriesId: 2, previousCourseId: 8 });

        expect(linksService.getLinks).toHaveBeenCalledTimes(1);
        expect(linksService.getLinks).toHaveBeenCalledWith(5);
        expect(component['links']()).toEqual({ seriesId: 2, previousCourseId: 8 });
        expect(component['selected']()).toBe(8);
        // the answer itself does not touch the busy state of this visit and shows no message
        expect(component['isSaving']()).toBe(false);
        expect(alertService.success).not.toHaveBeenCalled();
    });

    it('should not let a read of the links that was overtaken by a later save restore the earlier links', () => {
        const firstSave = new Subject<{ seriesId: number; previousCourseId: number }>();
        const removal = new Subject<Record<string, never>>();
        linksService.setPreviousCourse.mockReturnValueOnce(firstSave).mockReturnValueOnce(removal);
        createComponent();
        component['selected'].set(8);
        component['save']();
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();
        fixture.componentRef.setInput('courseId', 5);
        fixture.detectChanges();
        // the answer of the first save starts a read of the links, whose answer is delayed
        const delayedRead = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.getLinks.mockReturnValueOnce(delayedRead);
        firstSave.next({ seriesId: 2, previousCourseId: 8 });
        component['removeFromSeries']();
        removal.next({});
        expect(component['links']()).toEqual({});

        delayedRead.next({ seriesId: 2, previousCourseId: 8 });

        // the removal stays visible
        expect(component['links']()).toEqual({});
        expect(component['selected']()).toBeNull();
    });

    it('should show a read of the links when no save started or was answered since', () => {
        const firstSave = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.setPreviousCourse.mockReturnValue(firstSave);
        createComponent();
        component['selected'].set(8);
        component['save']();
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();
        fixture.componentRef.setInput('courseId', 5);
        fixture.detectChanges();
        const delayedRead = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.getLinks.mockReturnValueOnce(delayedRead);
        firstSave.next({ seriesId: 2, previousCourseId: 8 });

        delayedRead.next({ seriesId: 2, previousCourseId: 8 });

        expect(component['links']()).toEqual({ seriesId: 2, previousCourseId: 8 });
        expect(component['selected']()).toBe(8);
    });

    it('should not read the links again when the answer of a save arrives while another course is shown', () => {
        const firstSave = new Subject<{ seriesId: number; previousCourseId: number }>();
        linksService.setPreviousCourse.mockReturnValue(firstSave);
        createComponent();
        component['selected'].set(8);
        component['save']();
        linksService.getLinks.mockReturnValue(of({ previousCourseId: 9 }));
        fixture.componentRef.setInput('courseId', 6);
        fixture.detectChanges();
        linksService.getLinks.mockClear();

        firstSave.next({ seriesId: 2, previousCourseId: 8 });

        expect(linksService.getLinks).not.toHaveBeenCalled();
        expect(component['links']()).toEqual({ previousCourseId: 9 });
    });

    it('should keep the way out of the series reachable when the course is turned into a test course', () => {
        linksService.getLinks.mockReturnValue(of({ seriesId: 2 }));
        linksService.setPreviousCourse.mockReturnValue(of({}));
        createComponent(true);

        const remove = fixture.nativeElement.querySelector('[data-testid="remove-from-series"]');
        expect(remove).not.toBeNull();
        remove.click();

        expect(linksService.setPreviousCourse).toHaveBeenCalledWith(5, null);
    });

    it('should not offer to leave a series to a test course that is in none', () => {
        linksService.getLinks.mockReturnValue(of({ mainCourseId: 4 }));
        createComponent(true);

        expect(fixture.nativeElement.querySelector('[data-testid="remove-from-series"]')).toBeNull();
    });

    it('should name a course by its id when it is not among the courses of the user', () => {
        createComponent();

        expect(component['labelOf'](99)).toBe('99');
    });
});
