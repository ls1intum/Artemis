import { Service, inject } from '@angular/core';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { submissionFromResponse } from 'app/exercise/submission/submission-response.mapper';
import { PagingService } from 'app/exercise/services/paging.service';
import { SearchResult, SearchTermPageableSearch } from 'app/foundation/pagination/pageable-table';
import { SubmissionApi } from 'app/openapi/api/submission-api';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';

@Service()
export class ExampleSubmissionImportPagingService extends PagingService<Submission> {
    private readonly submissionApi = inject(SubmissionApi);

    /**
     * Gets all submissions with exerciseId
     * @param pageable   pageable search containing information required for pagination and sorting
     * @param options exerciseId id of exercise which submissions belongs to
     */
    override search(pageable: SearchTermPageableSearch, options: { exerciseId: number }): Observable<SearchResult<Submission>> {
        const { searchTerm, page, pageSize, sortingOrder, sortedColumn } = pageable;
        return this.submissionApi
            .getSubmissionsOnPageWithSize(options.exerciseId, searchTerm, page, pageSize, sortingOrder, sortedColumn)
            .pipe(map(({ resultsOnPage, numberOfPages }) => ({ resultsOnPage: resultsOnPage?.map(submissionFromResponse) ?? [], numberOfPages })));
    }
}
