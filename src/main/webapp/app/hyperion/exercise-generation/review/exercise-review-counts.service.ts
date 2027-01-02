import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of, shareReplay } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { ExerciseReviewApi } from 'app/openapi/api/exercise-review-api';

/** One summary request for all AI menus on a management page. No review data survives leaving the page. */
@Injectable()
export class ExerciseReviewCountsService {
    private readonly api = inject(ExerciseReviewApi);
    private readonly account = inject(AccountService);
    private current?: { courseId: number; counts: Observable<Map<number, number>> };

    forCourse(courseId: number) {
        if (!this.account.isAtLeastEditorInCourseWithId(courseId)) return of(new Map<number, number>());
        if (this.current?.courseId !== courseId) {
            const counts = this.api.getProgrammingReviewSummaries(courseId).pipe(
                map((rows) => new Map(rows.flatMap((row) => (row.exerciseId === undefined ? [] : [[row.exerciseId, row.openThreads ?? 0] as const])))),
                catchError(() => of(new Map<number, number>())),
                shareReplay({ bufferSize: 1, refCount: true }),
            );
            this.current = { courseId, counts };
        }
        return this.current.counts;
    }
}
