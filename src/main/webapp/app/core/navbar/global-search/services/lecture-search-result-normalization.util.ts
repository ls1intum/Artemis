import { LectureSearchResult } from 'app/core/navbar/global-search/models/lecture-search-result.model';
import { PyrisLectureSearchResult } from 'app/openapi/model/pyris-lecture-search-result';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { normalizeLectureDeepLinkQueryParams } from 'app/lecture/overview/course-lectures/lecture-deep-link.model';

/** Validates a search result's lecture target without mutating the received result. */
export function normalizeLectureSearchResultQueryParams(result: PyrisLectureSearchResult): LectureSearchResult {
    return cloneWith(result, {
        lectureUnit: cloneWith(result.lectureUnit, {
            queryParams: normalizeLectureDeepLinkQueryParams(result.lectureUnit.queryParams ?? {}),
        }),
    });
}
