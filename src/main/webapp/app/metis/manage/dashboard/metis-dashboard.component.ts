import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnInit, computed, inject, linkedSignal, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faArrowLeft } from '@fortawesome/free-solid-svg-icons/faArrowLeft';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faCog } from '@fortawesome/free-solid-svg-icons/faCog';
import { faComments } from '@fortawesome/free-solid-svg-icons/faComments';
import { faFileExport } from '@fortawesome/free-solid-svg-icons/faFileExport';
import { faListCheck } from '@fortawesome/free-solid-svg-icons/faListCheck';
import { faWandMagicSparkles } from '@fortawesome/free-solid-svg-icons/faWandMagicSparkles';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiSearchFieldComponent } from '@tumaet/ui-angular/search-field';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTagComponent, TumAetUiTagSeverity } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import dayjs from 'dayjs/esm';
import { EMPTY, Subscription, catchError, concat, concatMap, from, switchMap, takeWhile, tap, timer } from 'rxjs';
import { CourseTitleBarTitleComponent } from 'app/course/shared/course-title-bar-title/course-title-bar-title.component';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { windowEndFormat } from 'app/metis/shared/window-end.util';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { downloadFile } from 'app/foundation/util/download.util';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { QuestionThreadComponent } from 'app/metis/manage/dashboard/question-thread/question-thread.component';
import { RatingDistributionComponent } from 'app/metis/manage/dashboard/rating-distribution/rating-distribution.component';
import { METIS_DEFAULT_CONFIG, MetisCheckStatus, MetisDashboardDTO, MetisDashboardRowDTO, MetisDashboardSummaryDTO } from 'app/metis/shared/entities/metis.model';
import { RatingSquareComponent } from 'app/metis/shared/rating-square/rating-square.component';
import { MetisService } from 'app/metis/shared/services/metis.service';
import { tutorialGroupFilterOptions } from 'app/metis/shared/tutorial-group-filter.util';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

/** The filter value that keeps every row. */
const ALL = 'ALL';

/** How many rows the table shows at a time; the dashboard loads the rows of all students, which can be thousands. */
const PAGE_SIZE = 50;

/** The status groups the status filter offers; "not started" covers every state before the student opened the check. */
export type StatusFilter = 'ALL' | 'COMPLETED' | 'IN_PROGRESS' | 'NOT_STARTED' | 'SKIPPED' | 'FAILED';

/** The table columns that can be sorted. */
export type SortField = 'studentName' | 'tutorialGroupTitle' | 'status' | 'followUps' | 'average' | 'completedAt';

/** The sort orders the sort select offers; each one is a column and a direction. */
export type SortPreset = 'name' | 'lowestAverage' | 'mostFollowUps' | 'completedLast';

interface SelectOption<T> {
    label: string;
    value: T;
}

/** One table row: the DTO plus the figures the columns show, computed once per read of the rows instead of once per cell. */
export interface DashboardRowView {
    row: MetisDashboardRowDTO;
    /** The mean first-answer rating of the main questions, or undefined while none is rated. */
    average?: number;
    completedAt?: dayjs.Dayjs;
    /** The translation key of the reason why a skipped or failed check has no questions, when the server names one. */
    failureReasonKey?: string;
}

/** The states of a check that ended without questions, for which the server stores the reason. */
const UNAVAILABLE_STATES: readonly MetisCheckStatus[] = [MetisCheckStatus.SKIPPED, MetisCheckStatus.FAILED];

/** The states of a check that still waits for its questions. */
const AWAITING_QUESTIONS: readonly MetisCheckStatus[] = [MetisCheckStatus.PENDING, MetisCheckStatus.GENERATING];

/**
 * The waits after a "generate now" at which the dashboard is loaded again while a check still waits for its questions: short at first, since the questions
 * of a single check take seconds, then longer, about five minutes in all. A generation that takes longer shows when the page is loaded again.
 */
const GENERATION_REFRESH_DELAYS_MS: readonly number[] = [3000, 5000, 5000, 10000, 10000, 15000, 30000, 30000, 30000, 30000, 30000, 30000, 60000];

const STATUS_SEVERITY: Record<MetisCheckStatus, TumAetUiTagSeverity> = {
    [MetisCheckStatus.COMPLETED]: 'success',
    [MetisCheckStatus.IN_PROGRESS]: 'info',
    [MetisCheckStatus.READY]: 'secondary',
    [MetisCheckStatus.PENDING]: 'secondary',
    [MetisCheckStatus.GENERATING]: 'secondary',
    [MetisCheckStatus.IN_REVIEW]: 'secondary',
    [MetisCheckStatus.SKIPPED]: 'secondary',
    [MetisCheckStatus.FAILED]: 'danger',
};

const STATUS_FILTERS: Record<Exclude<StatusFilter, 'ALL'>, MetisCheckStatus[]> = {
    COMPLETED: [MetisCheckStatus.COMPLETED],
    IN_PROGRESS: [MetisCheckStatus.IN_PROGRESS],
    NOT_STARTED: [MetisCheckStatus.PENDING, MetisCheckStatus.GENERATING, MetisCheckStatus.IN_REVIEW, MetisCheckStatus.READY],
    SKIPPED: [MetisCheckStatus.SKIPPED],
    FAILED: [MetisCheckStatus.FAILED],
};

const STATUS_FILTER_OPTIONS: { value: StatusFilter; key: string }[] = [
    { value: 'ALL', key: 'allStatuses' },
    { value: 'COMPLETED', key: 'completed' },
    { value: 'IN_PROGRESS', key: 'inProgress' },
    { value: 'NOT_STARTED', key: 'notStarted' },
    { value: 'SKIPPED', key: 'skipped' },
    { value: 'FAILED', key: 'failed' },
];

const SORT_PRESETS: Record<SortPreset, { field: SortField; order: number; key: string }> = {
    name: { field: 'studentName', order: 1, key: 'sortName' },
    lowestAverage: { field: 'average', order: 1, key: 'sortLowestAverage' },
    mostFollowUps: { field: 'followUps', order: -1, key: 'sortMostFollowUps' },
    completedLast: { field: 'completedAt', order: -1, key: 'sortCompletedLast' },
};

const SORT_PRESET_KEYS: SortPreset[] = ['name', 'lowestAverage', 'mostFollowUps', 'completedLast'];

const SORT_FIELDS: SortField[] = ['studentName', 'tutorialGroupTitle', 'status', 'followUps', 'average', 'completedAt'];

/** What a row is sorted by in a column, or undefined for a row without a value there. */
function sortValue(view: DashboardRowView, field: SortField): string | number | undefined {
    switch (field) {
        case 'studentName':
            return view.row.studentName;
        case 'tutorialGroupTitle':
            return view.row.tutorialGroupTitle;
        case 'status':
            return view.row.check.status;
        case 'followUps':
            return view.row.followUps;
        case 'average':
            return view.average;
        case 'completedAt':
            return view.completedAt?.valueOf();
    }
}

function isSortField(field: string): field is SortField {
    return SORT_FIELDS.some((candidate) => candidate === field);
}

function toRowView(row: MetisDashboardRowDTO): DashboardRowView {
    const scores = row.ratings.map((rating) => rating.llmScore).filter((score): score is number => score !== undefined);
    return {
        row,
        average: scores.length ? scores.reduce((sum, score) => sum + score, 0) / scores.length : undefined,
        completedAt: row.check.completedAt,
        failureReasonKey: UNAVAILABLE_STATES.includes(row.check.status) && row.check.failureReason ? `artemisApp.metis.failureReason.${row.check.failureReason}` : undefined,
    };
}

/** Rows without a value for the column sink to the bottom whichever way the column sorts; ties fall back to the name. */
function compareRowViews(a: DashboardRowView, b: DashboardRowView, field: SortField, order: number): number {
    const valueA = sortValue(a, field);
    const valueB = sortValue(b, field);
    const byName = a.row.studentName.localeCompare(b.row.studentName);
    if (valueA === undefined || valueB === undefined) {
        if (valueA === valueB) {
            return byName;
        }
        return valueA === undefined ? 1 : -1;
    }
    const result = typeof valueA === 'string' && typeof valueB === 'string' ? valueA.localeCompare(valueB) : Number(valueA) - Number(valueB);
    return result !== 0 ? result * order : byName;
}

/**
 * The instructor's view of a comprehension check: how far the cohort is, how the ratings are distributed, and one
 * row per participation that opens into the student's question thread, which is read when the row is opened.
 *
 * The page reads the exercise the route resolved and everything else through {@link MetisService}. Instructors can
 * also have the missing checks generated at once, for an exercise whose due date the scheduler no longer sweeps.
 */
@Component({
    selector: 'jhi-metis-dashboard',
    templateUrl: './metis-dashboard.component.html',
    styleUrl: './metis-dashboard.component.css',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        DecimalPipe,
        FormsModule,
        RouterLink,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
        CourseTitleBarTitleDirective,
        CourseTitleBarActionsDirective,
        CourseTitleBarTitleComponent,
        TumAetUiButtonDirective,
        TumAetUiTooltipDirective,
        TumAetUiTagComponent,
        TumAetUiPaginatorComponent,
        TumAetUiTableDirective,
        TumAetUiTableSortableColumnComponent,
        TumAetUiSelectComponent,
        TumAetUiSearchFieldComponent,
        QuestionThreadComponent,
        RatingDistributionComponent,
        RatingSquareComponent,
    ],
})
export class MetisDashboardComponent implements OnInit {
    private readonly activatedRoute = inject(ActivatedRoute);
    private readonly metisService = inject(MetisService);
    private readonly alertService = inject(AlertService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);
    private readonly serverDateService = inject(ArtemisServerDateService);

    /** Resolved by the route; the page is only reachable with it. */
    protected readonly exercise: ProgrammingExercise = this.activatedRoute.snapshot.data['exercise'];
    protected readonly courseId = Number(this.activatedRoute.parent?.snapshot.paramMap.get('courseId'));

    /** The points of the exercise's Likert scale, from its configuration; every rating is read against it. */
    protected readonly points = signal(METIS_DEFAULT_CONFIG.likertScalePoints);

    /** The card of the table with its filters. */
    private readonly tableCard = viewChild.required<ElementRef<HTMLElement>>('tableCard');

    protected readonly pageSize = PAGE_SIZE;
    protected readonly faArrowLeft = faArrowLeft;
    protected readonly faChevronDown = faChevronDown;
    protected readonly faChevronRight = faChevronRight;
    protected readonly faCog = faCog;
    protected readonly faComments = faComments;
    protected readonly faFileExport = faFileExport;
    protected readonly faListCheck = faListCheck;
    protected readonly faWandMagicSparkles = faWandMagicSparkles;

    protected readonly summary = signal<MetisDashboardSummaryDTO | undefined>(undefined);
    /** The format of the window end in the tile of the students who have not started: the time alone while it is today, else with its date. */
    protected readonly windowEndFormat = computed(() => windowEndFormat(this.summary()?.windowEnd, this.serverDateService.now()));
    readonly rows = signal<MetisDashboardRowDTO[]>([]);
    /** Participations whose question thread is open. Everything starts collapsed. */
    readonly expandedIds = signal<ReadonlySet<number>>(new Set());

    readonly groupFilter = signal<string>(ALL);
    readonly statusFilter = signal<StatusFilter>(ALL);
    readonly sortField = signal<SortField>('studentName');
    readonly sortOrder = signal(1);
    readonly searchTerm = signal('');

    private readonly locale = getCurrentLocaleSignal(this.translateService);

    /**
     * The read of the rows under way: the first load, or the reloads that follow a "generate now" while checks wait for their questions. A newer read
     * replaces it, so a response that comes late cannot overwrite newer rows.
     */
    private rowsRead?: Subscription;

    protected readonly groupOptions = computed<SelectOption<string>[]>(() => {
        this.locale();
        const titles = this.rows().map((row) => row.tutorialGroupTitle);
        return tutorialGroupFilterOptions(titles, { label: this.translateService.instant('artemisApp.metis.dashboard.filters.allGroups'), value: ALL });
    });

    protected readonly statusOptions = computed<SelectOption<StatusFilter>[]>(() => {
        this.locale();
        return STATUS_FILTER_OPTIONS.map((option) => ({ label: this.translateService.instant(`artemisApp.metis.dashboard.filters.${option.key}`), value: option.value }));
    });

    protected readonly sortOptions = computed<SelectOption<SortPreset>[]>(() => {
        this.locale();
        return SORT_PRESET_KEYS.map((preset) => ({ label: this.translateService.instant(`artemisApp.metis.dashboard.filters.${SORT_PRESETS[preset].key}`), value: preset }));
    });

    /** The preset the current column sort corresponds to, or undefined after a header click that matches none. */
    protected readonly sortPreset = computed<SortPreset | undefined>(() =>
        SORT_PRESET_KEYS.find((preset) => SORT_PRESETS[preset].field === this.sortField() && SORT_PRESETS[preset].order === this.sortOrder()),
    );

    private readonly rowViews = computed<DashboardRowView[]>(() => this.rows().map(toRowView));

    /** Every row that the filters and the search keep, in the chosen order. */
    protected readonly matchingRows = computed<DashboardRowView[]>(() => {
        const group = this.groupFilter();
        const statusFilter = this.statusFilter();
        const statuses = statusFilter === ALL ? undefined : STATUS_FILTERS[statusFilter];
        const term = this.searchTerm().trim().toLowerCase();
        const field = this.sortField();
        const order = this.sortOrder();
        return this.rowViews()
            .filter((view) => group === ALL || view.row.tutorialGroupTitle === group)
            .filter((view) => !statuses || statuses.includes(view.row.check.status))
            .filter((view) => !term || view.row.studentName.toLowerCase().includes(term) || view.row.studentLogin.toLowerCase().includes(term))
            .sort((a, b) => compareRowViews(a, b, field, order));
    });

    /** The page the table was asked for; another filter, search term or order starts at the first page again. */
    private readonly requestedPage = linkedSignal({
        source: () => [this.groupFilter(), this.statusFilter(), this.searchTerm(), this.sortField(), this.sortOrder()],
        computation: () => 0,
    });

    /** The page on screen: the one asked for, or the last one when a new read of the rows left fewer of them. */
    protected readonly page = computed(() => Math.min(this.requestedPage(), Math.max(0, Math.ceil(this.matchingRows().length / PAGE_SIZE) - 1)));

    /** The rows on the current page. */
    readonly visibleRows = computed<DashboardRowView[]>(() => this.matchingRows().slice(this.page() * PAGE_SIZE, (this.page() + 1) * PAGE_SIZE));

    protected readonly totalCount = computed(() => this.rows().length);

    /** How many main questions a student gets, for the ratings column header. */
    protected readonly questionCount = computed(() => Math.max(0, ...this.rows().map((row) => row.ratings.length)));

    ngOnInit(): void {
        this.load();
    }

    private load(): void {
        this.metisService
            .config(this.exercise.id!)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((config) => this.points.set(config.likertScalePoints));
        this.rowsRead = this.metisService
            .dashboard(this.exercise.id!)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((dashboard) => this.applyDashboard(dashboard));
    }

    private applyDashboard(dashboard: MetisDashboardDTO): void {
        this.summary.set(dashboard.summary);
        this.rows.set([...dashboard.rows]);
    }

    toggleExpanded(participationId: number): void {
        this.expandedIds.update((ids) => {
            const next = new Set(ids);
            if (!next.delete(participationId)) {
                next.add(participationId);
            }
            return next;
        });
    }

    onGroupFilterChange(group: string): void {
        this.groupFilter.set(group);
    }

    onStatusFilterChange(status: StatusFilter): void {
        this.statusFilter.set(status);
    }

    onSearchTermChange(term: string): void {
        this.searchTerm.set(term);
    }

    onSortPresetChange(preset: SortPreset | undefined): void {
        if (!preset) {
            return;
        }
        this.sortField.set(SORT_PRESETS[preset].field);
        this.sortOrder.set(SORT_PRESETS[preset].order);
    }

    /** A header click sorts by that column; a second click on the same header turns the order around. */
    onSortChange(event: TumAetUiTableSortEvent): void {
        if (!isSortField(event.field)) {
            return;
        }
        this.sortField.set(event.field);
        this.sortOrder.set(event.order);
    }

    /** Shows another page of the table from its top; the paginator sits below the rows, so the page would otherwise open at its end. */
    protected onPageChange(page: number): void {
        this.requestedPage.set(page);
        this.tableCard().nativeElement.scrollIntoView({ block: 'start' });
    }

    statusSeverity(status: MetisCheckStatus): TumAetUiTagSeverity {
        return STATUS_SEVERITY[status];
    }

    /** Downloads the server's CSV export: one row per question of every check, with the answers and ratings. */
    exportCsv(): void {
        this.metisService
            .exportCsv(this.exercise.id!)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (blob) => {
                    const fileName = `${this.exercise.shortName ?? this.exercise.title}-comprehension-check`;
                    this.downloadBlob(blob, fileName);
                    this.alertService.success('artemisApp.metis.dashboard.exported', { fileName, count: this.totalCount() });
                },
                error: (error: unknown) => {
                    // The global HTTP error handling reports a refused request; a response without a file needs a message of its own.
                    if (!(error instanceof HttpErrorResponse)) {
                        this.alertService.error('artemisApp.metis.dashboard.exportFailed');
                    }
                },
            });
    }

    /**
     * Creates the missing checks of the exercise and queues the failed ones again. The page loads the rows at once and then follows the generation, so the
     * questions appear without a reload. Only instructors see the button.
     */
    generateNow(): void {
        this.metisService
            .generateNow(this.exercise.id!)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((result) => {
                this.alertService.success('artemisApp.metis.dashboard.generated', { created: result.createdChecks, requeued: result.requeuedChecks });
                this.followGeneration();
            });
    }

    /**
     * Loads the rows at once and again after each of the growing waits while a check waits for its questions, and stops once none does or the waits are
     * spent. A load that fails is left to the global error handling, and the next wait loads again. The read under way, the first load or the reloads of an
     * earlier "generate now", ends here.
     */
    private followGeneration(): void {
        this.rowsRead?.unsubscribe();
        const exerciseId = this.exercise.id!;
        const loadRows = () => this.metisService.dashboard(exerciseId).pipe(catchError(() => EMPTY));
        const reloads = from(GENERATION_REFRESH_DELAYS_MS).pipe(concatMap((delay) => timer(delay).pipe(switchMap(loadRows))));
        this.rowsRead = concat(loadRows(), reloads)
            .pipe(
                tap((dashboard) => this.applyDashboard(dashboard)),
                takeWhile((dashboard) => dashboard.rows.some((row) => AWAITING_QUESTIONS.includes(row.check.status))),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe();
    }

    /** Hands the file to the browser's download. A method of its own so a spec can observe the call without reaching into the util module. */
    protected downloadBlob(blob: Blob, fileName: string): void {
        downloadFile(blob, `${fileName}.csv`);
    }
}
