import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ModelingSubmissionService } from 'app/modeling/overview/modeling-submission/modeling-submission.service';
import { take } from 'rxjs/operators';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { provideHttpClient } from '@angular/common/http';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import dayjs from 'dayjs/esm';

describe('ModelingSubmission Service', () => {
    let service: ModelingSubmissionService;
    let httpMock: HttpTestingController;
    let elemDefault: ModelingSubmission;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AccountService, useClass: MockAccountService }],
        });
        service = TestBed.inject(ModelingSubmissionService);
        httpMock = TestBed.inject(HttpTestingController);

        elemDefault = new ModelingSubmission();
        elemDefault.id = 5;
    });

    afterEach(() => {
        vi.restoreAllMocks();
        httpMock.verify();
    });

    it('should keep every result of a submission when the server lists the newest result first', () => {
        // The history endpoint sorts results by completion date, newest first, so the older result sits behind the newer one.
        const newerResult = { id: 25, completionDate: dayjs('2026-08-30T10:00:00Z'), feedbacks: [{ id: 3, text: 'newer' }] };
        const olderResult = { id: 24, completionDate: dayjs('2026-08-29T10:00:00Z'), feedbacks: [{ id: 2, text: 'older' }] };
        const submissionFromServer = deepClone(elemDefault);
        submissionFromServer.results = [newerResult, olderResult];

        let converted: ModelingSubmission[] = [];
        service
            .getSubmissionsWithResultsForParticipation(4)
            .pipe(take(1))
            .subscribe((resp) => (converted = resp));
        httpMock.expectOne({ method: 'GET', url: '/api/modeling/participations/4/submissions-with-results' }).flush([submissionFromServer]);

        const results = converted[0].results!;
        expect(results.map((result) => result.id)).toEqual([25, 24]);
        expect(converted[0].latestResult?.id).toBe(25);
        expect(results.find((result) => result.id === 24)?.feedbacks?.[0]?.text).toBe('older');
    });
});
