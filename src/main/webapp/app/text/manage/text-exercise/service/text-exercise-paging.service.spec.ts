import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TextExercisePagingService } from 'app/text/manage/text-exercise/service/text-exercise-paging.service';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { SearchResult, SortingOrder } from 'app/foundation/pagination/pageable-table';

describe('TextExercisePagingService', () => {
    let service: TextExercisePagingService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), TextExercisePagingService],
        });
        service = TestBed.inject(TextExercisePagingService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    // Page and page size are both numbers, and the two filters are both flags, so a swap of either pair compiles.
    it('sends every search setting under its own query parameter and returns the rows', () => {
        let result: SearchResult<TextExercise> | undefined;
        service
            .search({ page: 3, pageSize: 25, searchTerm: '', sortedColumn: 'TITLE', sortingOrder: SortingOrder.ASCENDING }, { isCourseFilter: true, isExamFilter: false })
            .subscribe((page) => (result = page));

        const request = httpMock.expectOne(() => true);
        const url = new URL(request.request.urlWithParams, 'http://localhost/');
        expect(request.request.method).toBe('GET');
        expect(url.pathname).toBe('/api/text/text-exercises');
        expect(Object.fromEntries(url.searchParams)).toEqual({
            searchTerm: '',
            page: '3',
            pageSize: '25',
            sortingOrder: 'ASCENDING',
            sortedColumn: 'TITLE',
            isCourseFilter: 'true',
            isExamFilter: 'false',
        });
        const exerciseGroup = { id: 40, exam: { id: 41, title: 'Final' } };
        request.flush({ resultsOnPage: [{ id: 5, title: 'Essay', type: 'text', course: { id: 2, title: 'Writing' }, exerciseGroup }], numberOfPages: 4 });

        expect(result?.numberOfPages).toBe(4);
        expect(result?.resultsOnPage).toHaveLength(1);
        expect(result?.resultsOnPage[0]).toMatchObject({ id: 5, title: 'Essay', type: 'text', course: { id: 2, title: 'Writing' }, exerciseGroup });
    });
});
