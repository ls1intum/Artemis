import { ChangeDetectionStrategy, Component, computed, effect, inject, input, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { of, switchMap, timer } from 'rxjs';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExerciseScoresChartApi } from 'app/openapi/api/exercise-scores-chart-api';
import { ExercisePeerComparison } from 'app/openapi/model/exercise-peer-comparison';

/** The last exercise of a page. The server continues after it. */
interface ExercisePeerCursor {
    before: string;
    beforeId: number;
}

@Component({
    selector: 'jhi-course-statistics-performance',
    templateUrl: './course-statistics-performance.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        FormsModule,
        RouterLink,
        TranslateDirective,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TumAetUiSelectComponent,
    ],
})
export class CourseStatisticsPerformanceComponent {
    private readonly exerciseScoresChartApi = inject(ExerciseScoresChartApi);
    private readonly translateService = inject(TranslateService);
    private readonly language = toSignal(this.translateService.onLangChange);

    readonly courseId = input.required<number>();
    readonly refresh = input(0);
    readonly excludedExerciseIds = input<number[]>([]);
    readonly search = linkedSignal({ source: this.courseId, computation: () => '' });
    readonly type = linkedSignal<number, ExerciseType | ''>({ source: this.courseId, computation: () => '' });
    readonly loading = signal(true);
    readonly failed = signal(false);
    readonly response = signal<ExercisePeerComparison | undefined>(undefined);
    private readonly retry = signal(0);
    // An equal list in a new array must not reload the chart or reset its pages.
    private readonly excludedIds = computed(() => this.excludedExerciseIds(), { equal: (a, b) => a.join() === b.join() });
    private readonly filters = computed(() => ({
        courseId: this.courseId(),
        refresh: this.refresh(),
        search: this.search().trim(),
        type: this.type(),
        excludedIds: this.excludedIds(),
    }));
    // A partial first week and tied deadlines make page numbers unsuitable for locating the next slice.
    readonly history = linkedSignal({ source: this.filters, computation: (): ExercisePeerCursor[] => [] });
    readonly exercises = computed(() => this.response()?.exercises ?? []);
    readonly hasComparison = computed(() => this.exercises().some((exercise) => exercise.peerAverage !== undefined));
    readonly hasScores = computed(() => this.exercises().some((exercise) => exercise.ownScore !== undefined));
    readonly maximum = computed(() => Math.max(100, ...this.exercises().flatMap((exercise) => [exercise.ownScore ?? 0, exercise.peerAverage ?? 0])));
    readonly types = computed(() => {
        this.language();
        const prefix = 'artemisApp.courseOverview.statistics.redesign.';
        return [
            { value: '', label: this.translateService.instant(prefix + 'all') },
            ...Object.values(ExerciseType).map((value) => ({ value, label: this.translateService.instant(prefix + 'types.' + value) })),
        ];
    });

    constructor() {
        effect((cleanup) => {
            const { courseId, search, type, excludedIds } = this.filters();
            const cursor = this.history().at(-1);
            this.retry();
            this.loading.set(true);
            this.failed.set(false);
            this.response.set(undefined);
            // Cancel both the pending search and the old HTTP request on a filter, page or course change.
            const subscription = (search && !cursor ? timer(250) : of(0))
                .pipe(
                    switchMap(() =>
                        this.exerciseScoresChartApi.getPeerComparison(courseId, search || undefined, type ? `${type}` : undefined, excludedIds, cursor?.before, cursor?.beforeId),
                    ),
                )
                .subscribe({
                    next: (response) => {
                        this.response.set(response);
                        this.loading.set(false);
                    },
                    error: () => {
                        this.failed.set(true);
                        this.loading.set(false);
                    },
                });
            cleanup(() => subscription.unsubscribe());
        });
    }

    older(): void {
        const last = this.exercises().at(-1);
        if (this.response()?.hasMore && last) {
            this.history.update((pages) => [...pages, { before: last.deadline, beforeId: last.exerciseId }]);
        }
    }

    newer(): void {
        this.history.update((pages) => pages.slice(0, -1));
    }

    reload(): void {
        this.retry.update((value) => value + 1);
    }
}
