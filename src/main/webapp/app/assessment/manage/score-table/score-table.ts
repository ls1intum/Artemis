import { ElementRef, Signal, computed, signal } from '@angular/core';
import { TumAetUiTableSortEvent } from '@tumaet/ui-angular/table-directive';
import { Observable, Subject, catchError, forkJoin, map, of, startWith, switchMap, tap, timer } from 'rxjs';

export interface ScorePageRequest {
    page: number;
    size: number;
    sort: string;
    ascending: boolean;
    search: string;
    minScore?: number;
    maxScore?: number;
    submitted?: boolean;
    snapshot?: string;
}

export interface ScorePage<T, S> {
    rows?: T[];
    total: number;
    page: number;
    snapshot: string;
    summary?: S;
}

/** Query state shared by both instructor score tables. Only the latest request may update the view. */
export class ScoreTable {
    readonly page = signal(0);
    readonly size = signal(50);
    readonly total = signal(0);
    readonly search = signal('');
    readonly minScore = signal<number | undefined>(undefined);
    readonly maxScore = signal<number | undefined>(undefined);
    readonly submitted = signal<boolean | undefined>(undefined);
    readonly sort = signal('');
    readonly ascending = signal(true);
    readonly loading = signal(false);
    readonly failed = signal(false);
    readonly filtered = computed(() => !!this.search() || this.minScore() != undefined || this.maxScore() != undefined || this.submitted() !== undefined);
    private readonly changes = new Subject<boolean>();

    constructor(private readonly rows: Signal<ElementRef<HTMLTableElement> | undefined>) {}

    pages<T, S>(defaultSort: string, fetch: (query: ScorePageRequest) => Observable<ScorePage<T, S>>, refreshSettings: () => Observable<unknown>) {
        this.page.set(0);
        this.sort.set(defaultSort);
        this.ascending.set(true);
        this.clearFilters();
        let snapshot: string | undefined;
        return this.changes.pipe(
            startWith(false),
            switchMap((debounce) => {
                this.loading.set(true);
                this.failed.set(false);
                const request = {
                    page: this.page(),
                    size: this.size(),
                    sort: this.sort(),
                    ascending: this.ascending(),
                    search: this.search().trim(),
                    minScore: this.minScore(),
                    maxScore: this.maxScore(),
                    submitted: this.submitted(),
                    snapshot,
                };
                return (debounce ? timer(500) : of(0)).pipe(
                    switchMap(() => {
                        const page = fetch(request);
                        // Load in parallel on entry. Only refresh settings again when the server replaces the snapshot.
                        if (!request.snapshot) {
                            return forkJoin([page, refreshSettings()]).pipe(map(([response]) => response));
                        }
                        return page.pipe(switchMap((response) => (response.summary ? refreshSettings().pipe(map(() => response)) : of(response))));
                    }),
                    tap((response) => {
                        // Start each result set at its first row. Keep the horizontal position on wide exams.
                        const scrollBody = this.rows()?.nativeElement.parentElement;
                        if (scrollBody) {
                            scrollBody.scrollTop = 0;
                        }
                        snapshot = response.snapshot;
                        this.total.set(response.total);
                        this.page.set(response.page);
                        this.loading.set(false);
                    }),
                    catchError(() => {
                        this.failed.set(true);
                        this.loading.set(false);
                        return of(undefined);
                    }),
                );
            }),
        );
    }

    changePage(page: number, size = this.size()) {
        this.page.set(page);
        this.size.set(size);
        this.changes.next(false);
    }

    changeSort(event: TumAetUiTableSortEvent) {
        this.sort.set(event.field);
        this.ascending.set(event.order === 1);
        this.changePage(0);
    }

    filter() {
        this.page.set(0);
        this.changes.next(true);
    }

    clearFilters() {
        this.search.set('');
        this.minScore.set(undefined);
        this.maxScore.set(undefined);
        this.submitted.set(undefined);
        this.changePage(0);
    }
}
