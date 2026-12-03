import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { CourseLinksService } from './course-links.service';

describe('CourseLinksService', () => {
    let service: CourseLinksService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
        service = TestBed.inject(CourseLinksService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should read the links of a course', async () => {
        const result = new Promise((resolve) => service.getLinks(5).subscribe(resolve));

        const request = httpMock.expectOne('api/course/courses/5/links');
        expect(request.request.method).toBe('GET');
        request.flush({ seriesId: 2, previousCourseId: 4 });

        expect(await result).toEqual({ seriesId: 2, previousCourseId: 4 });
    });

    it('should set the previous course of a course', async () => {
        const result = new Promise((resolve) => service.setPreviousCourse(5, 4).subscribe(resolve));

        const request = httpMock.expectOne('api/course/courses/5/previous-course');
        expect(request.request.method).toBe('PUT');
        expect(request.request.body).toEqual({ previousCourseId: 4 });
        request.flush({ seriesId: 2, previousCourseId: 4 });

        expect(await result).toEqual({ seriesId: 2, previousCourseId: 4 });
    });

    it('should remove a course from its series by sending no previous course', async () => {
        const result = new Promise((resolve) => service.setPreviousCourse(5, null).subscribe(resolve));

        const request = httpMock.expectOne('api/course/courses/5/previous-course');
        expect(request.request.body).toEqual({ previousCourseId: null });
        request.flush({});

        expect(await result).toEqual({});
    });
});
