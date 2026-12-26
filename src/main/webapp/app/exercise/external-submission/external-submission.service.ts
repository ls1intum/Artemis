import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { HttpContext } from '@angular/common/http';
import dayjs from 'dayjs/esm';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { map } from 'rxjs/operators';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { PageableResult, toPageableResult } from 'app/foundation/pagination/pageable-table';
import { ResultApi } from 'app/openapi/api/result-api';
import type { ExternalSubmissionCandidate } from 'app/openapi/model/external-submission-candidate';

@Service()
export class ExternalSubmissionService {
    private readonly resultApi = inject(ResultApi);

    /**
     * Searches the students of the exercise's course that match the search term, each flagged with the reason they cannot receive an external result, if any.
     * Failures are shown next to the search field, so the request raises no global error alert.
     * @param exercise   the exercise the external result is for
     * @param searchTerm part of the login, name, email or registration number
     * @param page       zero-based page index
     * @param pageSize   number of students per page
     */
    searchCandidates(exercise: Exercise, searchTerm: string, page: number, pageSize: number): Observable<PageableResult<ExternalSubmissionCandidate>> {
        return this.resultApi
            .searchExternalSubmissionCandidates(exercise.id!, searchTerm, page, pageSize, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) })
            .pipe(map(toPageableResult));
    }

    /**
     * Generates an initial manual result with default values.
     */
    generateInitialManualResult() {
        const newResult = new Result();
        newResult.completionDate = dayjs();
        newResult.successful = true;
        newResult.score = 100;
        newResult.rated = true;
        return newResult;
    }
}
