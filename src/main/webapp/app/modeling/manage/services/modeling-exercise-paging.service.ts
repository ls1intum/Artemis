import { Service, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { PagingService } from 'app/exercise/services/paging.service';
import { SearchResult, SearchTermPageableSearch } from 'app/foundation/pagination/pageable-table';
import { ModelingExerciseApi } from 'app/openapi/api/modeling-exercise-api';
import { ModelingExerciseListItem } from 'app/openapi/model/modeling-exercise-list-item';
import { hydrate } from 'app/foundation/util/deep-clone.util';

@Service()
export class ModelingExercisePagingService extends PagingService<ModelingExercise> {
    private readonly modelingExerciseApi = inject(ModelingExerciseApi);

    /**
     * Searches the modeling exercises the user may import.
     *
     * @param pageable the search term, sort order and page
     * @param options whether to include course exercises, exam exercises, or both
     * @returns one page of matching modeling exercises, each carrying only the fields of the search row
     */
    public override search(pageable: SearchTermPageableSearch, options: { isCourseFilter: boolean; isExamFilter: boolean }): Observable<SearchResult<ModelingExercise>> {
        // The generated method takes the search term first and the sorted column last, unlike the quiz search.
        return this.modelingExerciseApi
            .getModelingExercisesOnPage(
                pageable.searchTerm,
                pageable.page,
                pageable.pageSize,
                pageable.sortingOrder,
                options.isCourseFilter,
                options.isExamFilter,
                pageable.sortedColumn,
            )
            .pipe(
                map((page) => ({
                    resultsOnPage: (page.resultsOnPage ?? []).map(toModelingExerciseFromSearchRow),
                    numberOfPages: page.numberOfPages ?? 0,
                })),
            );
    }
}

/**
 * Turns a row of the import search into a modeling exercise. The import table and the hosts it hands the selected row to read
 * only the id, the title, the course and the exercise group, so the dates stay as the server sent them.
 *
 * @param row the generated search row
 * @returns a class instance
 */
function toModelingExerciseFromSearchRow(row: ModelingExerciseListItem): ModelingExercise {
    return hydrate(new ModelingExercise(row.diagramType, undefined, undefined), row);
}
