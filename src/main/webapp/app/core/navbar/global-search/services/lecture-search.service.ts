import { Service, inject } from '@angular/core';
import { HttpContext } from '@angular/common/http';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { Observable } from 'rxjs';
import { IrisGlobalSearchApi } from 'app/openapi/api/iris-global-search-api';
import { GlobalSearchLectureRequest } from 'app/openapi/model/global-search-lecture-request';
import { PyrisLectureSearchResult } from 'app/openapi/model/pyris-lecture-search-result';

@Service()
export class LectureSearchService {
    private readonly irisGlobalSearchApi = inject(IrisGlobalSearchApi);

    /**
     * Searches lecture content (slides and video transcripts) through Iris.
     *
     * @param query            the search term
     * @param limit            the maximum number of hits
     * @param courseIds        the courses to search, or undefined to search everything the user can reach
     * @param excludeCourseIds the courses to hide from the search
     * @param silent           true when the caller hides a failure itself, so no global error alert is shown for it
     * @return the matching content hits
     */
    search(query: string, limit = 10, courseIds?: number[], excludeCourseIds?: number[], silent = false): Observable<PyrisLectureSearchResult[]> {
        const body: GlobalSearchLectureRequest = { query, limit };
        if (courseIds?.length) {
            body.courseIds = courseIds;
        }
        if (excludeCourseIds?.length) {
            body.excludeCourseIds = excludeCourseIds;
        }
        return this.irisGlobalSearchApi.search(body, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, silent) });
    }
}
