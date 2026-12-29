import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { SortingOrder } from 'app/foundation/pagination/pageable-table';
import { take } from 'rxjs/operators';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ExampleSubmissionImportPagingService } from 'app/exercise/example-submission/example-submission-import/example-submission-import-paging.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { SearchResultPageDTOSubmissionResponse } from 'app/openapi/model/search-result-page-dto-submission-response';
import { provideHttpClient } from '@angular/common/http';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

describe('Example Submission Import Paging Service', () => {
    let service: ExampleSubmissionImportPagingService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: TranslateService, useClass: MockTranslateService }, SessionStorageService, LocalStorageService],
        });
        service = TestBed.inject(ExampleSubmissionImportPagingService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should find submission', () => {
        const exercise = {
            id: 1,
        } as Exercise;
        const searchResult: SearchResultPageDTOSubmissionResponse = { resultsOnPage: [{ id: 5, submissionExerciseType: 'text', text: 'answer' }], numberOfPages: 4 };
        const pageable = { pageSize: 2, page: 3, sortingOrder: SortingOrder.DESCENDING, searchTerm: 'testSearchTerm', sortedColumn: 'testSortedColumn' };
        service
            .search(pageable, { exerciseId: exercise.id! })
            .pipe(take(1))
            .subscribe((resp) => {
                expect(resp.numberOfPages).toBe(4);
                expect(resp.resultsOnPage).toHaveLength(1);
                expect(resp.resultsOnPage[0]).toBeInstanceOf(TextSubmission);
                expect(resp.resultsOnPage[0]).toMatchObject({ id: 5, text: 'answer' });
            });
        const req = httpMock.expectOne({
            method: 'GET',
            url: '/api/exercise/exercises/1/submissions-for-import?searchTerm=testSearchTerm&page=3&pageSize=2&sortingOrder=DESCENDING&sortedColumn=testSortedColumn',
        });

        req.flush(searchResult);
    });
});
