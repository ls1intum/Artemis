import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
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

        component['save']();

        expect(component['isSaving']()).toBe(false);
        expect(component['links']()).toEqual({ seriesId: 2, previousCourseId: 4 });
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

        expect(component['canSave']()).toBe(false);
        component['selected'].set(8);
        expect(component['canSave']()).toBe(true);
        component['selected'].set(null);
        expect(component['canSave']()).toBe(false);
    });

    it('should show the main course of a test course instead of the choice', () => {
        linksService.getLinks.mockReturnValue(of({ mainCourseId: 4 }));
        createComponent(true);

        expect(fixture.nativeElement.querySelector('[data-testid="main-course-link"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="previous-course-choice"]')).toBeNull();
        expect(component['labelOf'](4)).toBe('Software Engineering (WS25/26)');
    });

    it('should name a course by its id when it is not among the courses of the user', () => {
        createComponent();

        expect(component['labelOf'](99)).toBe('99');
    });
});
