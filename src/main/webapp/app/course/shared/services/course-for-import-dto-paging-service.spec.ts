import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { CourseForImportDTO } from 'app/course/shared/entities/course.model';
import { SortingOrder } from 'app/foundation/pagination/pageable-table';
import { provideHttpClient } from '@angular/common/http';
import { CourseForImportDTOPagingService } from 'app/course/shared/services/course-for-import-dto-paging-service';

describe('CourseForImportDtoPagingService', () => {
    let pagingService: CourseForImportDTOPagingService;
    let httpTestingController: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AccountService, useClass: MockAccountService }],
        });

        pagingService = TestBed.inject(CourseForImportDTOPagingService);
        httpTestingController = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpTestingController.verify();
        vi.restoreAllMocks();
    });

    it('should get a paginated list of courses', async () => {
        const returnedFromService = { resultsOnPage: [new CourseForImportDTO()], numberOfPages: 1 };
        const pageable = { pageSize: 1, page: 1, sortingOrder: SortingOrder.ASCENDING, searchTerm: 'search', sortedColumn: 'ID' };
        const promise = firstValueFrom(pagingService.search(pageable));

        const req = httpTestingController.expectOne({ method: 'GET' });
        req.flush(returnedFromService);

        const actualResult = await promise;
        expect(actualResult).toEqual(returnedFromService);
    });

    it('should send the course the material is imported into, so the server ranks the related courses first', async () => {
        const pageable = { pageSize: 10, page: 1, sortingOrder: SortingOrder.ASCENDING, searchTerm: '', sortedColumn: 'TITLE' };
        const promise = firstValueFrom(pagingService.search(pageable, { courseId: 42 }));

        const req = httpTestingController.expectOne((request) => request.url === 'api/course/courses/for-import');
        expect(req.request.params.get('courseId')).toBe('42');
        req.flush({ resultsOnPage: [], numberOfPages: 0 });

        await promise;
    });

    it('should not send a course id when none is given', async () => {
        const pageable = { pageSize: 10, page: 1, sortingOrder: SortingOrder.ASCENDING, searchTerm: '', sortedColumn: 'TITLE' };
        const promise = firstValueFrom(pagingService.search(pageable));

        const req = httpTestingController.expectOne((request) => request.url === 'api/course/courses/for-import');
        expect(req.request.params.has('courseId')).toBe(false);
        req.flush({ resultsOnPage: [], numberOfPages: 0 });

        await promise;
    });
});
