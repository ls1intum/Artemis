import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { SearchResult, SortingOrder } from 'app/foundation/pagination/pageable-table';
import { take } from 'rxjs/operators';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ExampleSubmissionImportPagingService } from 'app/exercise/example-submission/example-submission-import/example-submission-import-paging.service';
import { getLatestResultOfStudentParticipation } from 'app/exercise/participation/participation.utils';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { SearchResultPageDTOSubmissionResponse } from 'app/openapi/model/search-result-page-dto-submission-response';
import { provideHttpClient } from '@angular/common/http';
import dayjs from 'dayjs/esm';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

describe('Example Submission Import Paging Service', () => {
    let service: ExampleSubmissionImportPagingService;
    let httpMock: HttpTestingController;
    const pageable = { pageSize: 2, page: 3, sortingOrder: SortingOrder.DESCENDING, searchTerm: 'testSearchTerm', sortedColumn: 'testSortedColumn' };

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

    it('should return an empty list if the search has no hit', () => {
        let found: SearchResult<Submission> | undefined;

        service.search(pageable, { exerciseId: 1 }).subscribe((page) => (found = page));
        // the server leaves out an empty list
        httpMock.expectOne({ method: 'GET' }).flush({ numberOfPages: 0 });

        expect(found).toEqual({ resultsOnPage: [], numberOfPages: 0 });
    });

    it('should keep the results of all submissions of the participation, from which the dialog picks the rated one', () => {
        const searchResult: SearchResultPageDTOSubmissionResponse = {
            numberOfPages: 1,
            resultsOnPage: [
                {
                    id: 6,
                    submissionExerciseType: 'text',
                    participation: {
                        id: 4,
                        type: 'student',
                        testRun: false,
                        submissions: [
                            { id: 5, submissionExerciseType: 'text', results: [{ id: 7, score: 80, rated: true, completionDate: '2026-01-02T10:00:00Z' }] },
                            { id: 6, submissionExerciseType: 'text', results: [{ id: 8, score: 30, rated: false, completionDate: '2026-01-03T10:00:00Z' }] },
                        ],
                    },
                },
            ],
        };
        let found: SearchResult<Submission> | undefined;

        service.search(pageable, { exerciseId: 1 }).subscribe((page) => (found = page));
        httpMock.expectOne({ method: 'GET' }).flush(searchResult);

        const participation = found!.resultsOnPage[0].participation!;
        expect(participation.submissions!.map((submission) => submission.id)).toEqual([5, 6]);
        expect(participation.submissions!.every((submission) => submission instanceof TextSubmission)).toBe(true);
        expect(getLatestResultOfStudentParticipation(participation, false, ExerciseType.TEXT)).toMatchObject({
            id: 7,
            score: 80,
            rated: true,
            completionDate: dayjs('2026-01-02T10:00:00Z'),
        });
        expect(participation.submissions![1].results![0]).toMatchObject({ id: 8, rated: false, completionDate: dayjs('2026-01-03T10:00:00Z') });
    });
});
