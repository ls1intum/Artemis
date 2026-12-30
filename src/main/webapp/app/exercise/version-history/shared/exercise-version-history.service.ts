import { HttpHeaders } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { ParseLinks } from 'app/admin/system-notification-management/parse-links.service';
import { ExerciseVersionApi } from 'app/openapi/api/exercise-version-api';
import { ExerciseVersionMetadata as ExerciseVersionMetadataResponse } from 'app/openapi/model/exercise-version-metadata';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import dayjs from 'dayjs/esm';
import { Observable, map } from 'rxjs';
import { ExerciseVersionMetadata, ExerciseVersionPage } from 'app/exercise/version-history/shared/exercise-version-history.model';

/**
 * Loads the version list of an exercise page by page, with the dates and the paging information that the version history view needs.
 */
@Service()
export class ExerciseVersionHistoryService {
    private readonly exerciseVersionApi = inject(ExerciseVersionApi);
    private readonly parseLinks = inject(ParseLinks);

    /**
     * Fetches a paginated list of version metadata for the given exercise.
     *
     * Pagination information (next page, total count) is extracted from
     * the `Link` and `X-Total-Count` response headers.
     *
     * @param exerciseId the exercise whose versions to load
     * @param page       zero-based page index
     * @param size       number of items per page
     * @returns an observable that emits a single {@link ExerciseVersionPage}
     */
    getVersions(exerciseId: number, page: number, size: number): Observable<ExerciseVersionPage> {
        return this.exerciseVersionApi.getExerciseVersions(exerciseId, page, size).pipe(
            map((response) => {
                const versions = (response.body ?? []).map((item) => this.convertMetadata(item));
                return {
                    versions,
                    nextPage: this.parseNextPage(response.headers),
                    totalItems: Number(response.headers.get('X-Total-Count') ?? 0),
                };
            }),
        );
    }

    /** Converts a raw server response into a typed {@link ExerciseVersionMetadata} with a dayjs date. */
    private convertMetadata(item: ExerciseVersionMetadataResponse): ExerciseVersionMetadata {
        return {
            id: item.id,
            author: item.author,
            createdDate: item.createdDate ? (convertDateStringFromServer(item.createdDate) ?? dayjs(item.createdDate)) : undefined,
        };
    }

    /** Extracts the `next` page number from a RFC 5988 `Link` header, or `undefined` if absent. */
    private parseNextPage(headers: HttpHeaders): number | undefined {
        const linkHeader = headers.get('link');
        if (!linkHeader) {
            return undefined;
        }

        try {
            return this.parseLinks.parse(linkHeader).next;
        } catch {
            return undefined;
        }
    }
}
