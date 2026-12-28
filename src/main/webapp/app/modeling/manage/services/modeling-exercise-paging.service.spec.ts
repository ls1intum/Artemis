import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ModelingExercisePagingService } from 'app/modeling/manage/services/modeling-exercise-paging.service';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { SearchResult, SortingOrder } from 'app/foundation/pagination/pageable-table';

describe('ModelingExercisePagingService', () => {
    let service: ModelingExercisePagingService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), ModelingExercisePagingService],
        });
        service = TestBed.inject(ModelingExercisePagingService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    // The generated method takes its arguments in another order than the quiz search, and page and page size are both numbers.
    it('sends every search setting under its own query parameter and returns the rows as modeling exercises', () => {
        let result: SearchResult<ModelingExercise> | undefined;
        service
            .search({ page: 3, pageSize: 25, searchTerm: '', sortedColumn: 'TITLE', sortingOrder: SortingOrder.ASCENDING }, { isCourseFilter: true, isExamFilter: false })
            .subscribe((page) => (result = page));

        const request = httpMock.expectOne((req) => req.url.startsWith('/api/modeling/modeling-exercises?'));
        const params = new URL(request.request.url, 'http://localhost').searchParams;
        expect(request.request.method).toBe('GET');
        expect(Object.fromEntries(params)).toEqual({
            searchTerm: '',
            page: '3',
            pageSize: '25',
            sortingOrder: 'ASCENDING',
            isCourseFilter: 'true',
            isExamFilter: 'false',
            sortedColumn: 'TITLE',
        });

        request.flush({ resultsOnPage: [{ id: 5, title: 'UML', diagramType: 'ClassDiagram', exerciseGroup: { id: 9 } }], numberOfPages: 2 });

        expect(result?.numberOfPages).toBe(2);
        const [exercise] = result?.resultsOnPage ?? [];
        expect(exercise).toBeInstanceOf(ModelingExercise);
        expect(exercise.id).toBe(5);
        expect(exercise.title).toBe('UML');
        expect(exercise.exerciseGroup?.id).toBe(9);
    });
});
