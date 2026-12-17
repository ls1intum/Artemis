import { Service, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { PagingService } from 'app/exercise/services/paging.service';
import { SearchResult, SearchTermPageableSearch } from 'app/foundation/pagination/pageable-table';
import { TextExerciseApi } from 'app/openapi/api/text-exercise-api';
import { TextExerciseListItem } from 'app/openapi/model/text-exercise-list-item';
import { hydrate } from 'app/foundation/util/deep-clone.util';

@Service()
export class TextExercisePagingService extends PagingService<TextExercise> {
    private readonly textExerciseApi = inject(TextExerciseApi);

    /**
     * Searches the text exercises the user may import.
     *
     * @param pageable the search term, sort order and page
     * @param options whether to include course exercises, exam exercises, or both
     * @returns one page of matching text exercises, each carrying only the fields of the search row
     */
    public override search(pageable: SearchTermPageableSearch, options: { isCourseFilter: boolean; isExamFilter: boolean }): Observable<SearchResult<TextExercise>> {
        // The generated method takes the search term first, unlike the quiz search.
        return this.textExerciseApi
            .getTextExercisesOnPage(
                pageable.searchTerm,
                pageable.page,
                pageable.pageSize,
                pageable.sortingOrder,
                pageable.sortedColumn,
                options.isCourseFilter,
                options.isExamFilter,
            )
            .pipe(
                map((page) => ({
                    resultsOnPage: (page.resultsOnPage ?? []).map(toTextExerciseFromSearchRow),
                    numberOfPages: page.numberOfPages ?? 0,
                })),
            );
    }
}

/**
 * Turns a row of the import search into a text exercise. The import table and the hosts it hands the selected row to read
 * only the id, the title, the course and the exercise group, so the dates stay as the server sent them.
 *
 * @param row the generated search row
 * @returns a class instance
 */
function toTextExerciseFromSearchRow(row: TextExerciseListItem): TextExercise {
    return hydrate(new TextExercise(undefined, undefined), row);
}
