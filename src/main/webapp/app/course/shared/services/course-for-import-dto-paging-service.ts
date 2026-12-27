import { HttpClient, HttpResponse } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { PagingService } from 'app/exercise/services/paging.service';
import { SearchResult, SearchTermPageableSearch } from 'app/foundation/pagination/pageable-table';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { CourseForImportDTO } from 'app/course/shared/entities/course.model';

type EntityResponseType = SearchResult<CourseForImportDTO>;

@Service()
export class CourseForImportDTOPagingService extends PagingService<CourseForImportDTO> {
    private http = inject(HttpClient);

    private readonly RESOURCE_URL = 'api/course/courses';

    constructor() {
        super();
    }

    /**
     * Searches the courses the user can import material from.
     *
     * @param pageable the page and the search term
     * @param options  the course the material is imported into: the server lists the courses related to it first and marks them
     */
    override search(pageable: SearchTermPageableSearch, options?: { courseId?: number }): Observable<EntityResponseType> {
        let params = this.createHttpParams(pageable);
        if (options?.courseId !== undefined) {
            params = params.set('courseId', String(options.courseId));
        }
        return this.http
            .get<EntityResponseType>(`${this.RESOURCE_URL}/for-import`, { params, observe: 'response' })
            .pipe(map((resp: HttpResponse<EntityResponseType>) => resp && resp.body!));
    }
}
