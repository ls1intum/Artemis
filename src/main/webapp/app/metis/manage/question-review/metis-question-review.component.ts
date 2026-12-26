import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faArrowLeft } from '@fortawesome/free-solid-svg-icons/faArrowLeft';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faCheckDouble } from '@fortawesome/free-solid-svg-icons/faCheckDouble';
import { faPen } from '@fortawesome/free-solid-svg-icons/faPen';
import { faSync } from '@fortawesome/free-solid-svg-icons/faSync';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiTagComponent, TumAetUiTagSeverity } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { Observable, Subscription, forkJoin } from 'rxjs';
import { finalize } from 'rxjs/operators';
import { CourseTitleBarTitleComponent } from 'app/course/shared/course-title-bar-title/course-title-bar-title.component';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisDurationFromSecondsPipe } from 'app/foundation/pipes/artemis-duration-from-seconds.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { MetisCheckStatus, MetisQuestionDTO, MetisReviewPageDTO, MetisReviewRowDTO } from 'app/metis/shared/entities/metis.model';
import { FocusChipComponent } from 'app/metis/shared/focus-chip/focus-chip.component';
import { MetisTextComponent } from 'app/metis/shared/metis-text/metis-text.component';
import { MetisService } from 'app/metis/shared/services/metis.service';
import { tutorialGroupFilterOptions } from 'app/metis/shared/tutorial-group-filter.util';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

/** The filter value that keeps every student. */
const ALL = 'ALL';

/** How many students a page of the review shows. */
const PAGE_SIZE = 20;

/** Where a student's questions stand in the review: not generated yet, waiting for an approval, released to the student, or never generated. */
export type ReviewStatus = 'PREPARING' | 'AWAITING' | 'RELEASED' | 'SKIPPED' | 'FAILED';

export type ReviewStatusFilter = 'ALL' | ReviewStatus;

/** One student card: the DTO plus the figures the card head shows, computed once per render. */
export interface ReviewStudentView {
    row: MetisReviewRowDTO;
    unapproved: MetisQuestionDTO[];
    status: ReviewStatus;
    files: number;
    changedLines: number;
}

interface SelectOption<T> {
    label: string;
    value: T;
}

/**
 * The review status that each state of a check stands for. Only a check in review waits for an approval: without a review the questions are released as soon
 * as they are generated, and a check the student has started is past its review.
 */
const REVIEW_STATUS: Record<MetisCheckStatus, ReviewStatus> = {
    [MetisCheckStatus.PENDING]: 'PREPARING',
    [MetisCheckStatus.GENERATING]: 'PREPARING',
    [MetisCheckStatus.IN_REVIEW]: 'AWAITING',
    [MetisCheckStatus.READY]: 'RELEASED',
    [MetisCheckStatus.IN_PROGRESS]: 'RELEASED',
    [MetisCheckStatus.COMPLETED]: 'RELEASED',
    [MetisCheckStatus.SKIPPED]: 'SKIPPED',
    [MetisCheckStatus.FAILED]: 'FAILED',
};

const CHECK_STATUSES = Object.values(MetisCheckStatus);

const STATUS_FILTER_VALUES: ReviewStatusFilter[] = ['ALL', 'AWAITING', 'RELEASED', 'PREPARING', 'SKIPPED', 'FAILED'];

const REVIEW_STATUS_SEVERITY: Record<ReviewStatus, TumAetUiTagSeverity> = {
    PREPARING: 'info',
    AWAITING: 'warn',
    RELEASED: 'success',
    SKIPPED: 'secondary',
    FAILED: 'danger',
};

/** The check states in which the server still changes questions: generated, not started, and in review or released. */
const EDITABLE_CHECK_STATUSES: readonly MetisCheckStatus[] = [MetisCheckStatus.IN_REVIEW, MetisCheckStatus.READY];

const STATUS_FILTER_KEYS: Record<ReviewStatusFilter, string> = {
    ALL: 'artemisApp.metis.review.filters.allStatuses',
    AWAITING: 'artemisApp.metis.review.status.AWAITING',
    RELEASED: 'artemisApp.metis.review.status.RELEASED',
    PREPARING: 'artemisApp.metis.review.status.PREPARING',
    SKIPPED: 'artemisApp.metis.review.status.SKIPPED',
    FAILED: 'artemisApp.metis.review.status.FAILED',
};

function toStudentView(row: MetisReviewRowDTO): ReviewStudentView {
    // With fewer changed files than questions, several questions share a focus file, whose lines count once
    const changedLinesPerFile = new Map<string, number>();
    for (const question of row.questions) {
        if (question.focusFilePath) {
            changedLinesPerFile.set(question.focusFilePath, question.focusFileChangedLines ?? 0);
        }
    }
    return {
        row,
        unapproved: row.questions.filter((question) => question.approvedAt === undefined),
        status: REVIEW_STATUS[row.check.status],
        files: changedLinesPerFile.size,
        changedLines: [...changedLinesPerFile.values()].reduce((sum, lines) => sum + lines, 0),
    };
}

/**
 * The review gate of a comprehension check: every generated main question, per student, with the instructor's
 * three ways out of the gate: approve it as it is, change its text, or have the model generate it again.
 *
 * The page reads the exercise the route resolved and everything else through {@link MetisService}. The server filters the
 * students and sends them page by page, together with the counts of the whole exercise. An action shows the question the
 * server returns at once and then reads the page again, because it can move a check between review and released, which
 * changes the counts and whom the filters keep.
 */
@Component({
    selector: 'jhi-metis-question-review',
    templateUrl: './metis-question-review.component.html',
    styleUrl: './metis-question-review.component.css',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        FormsModule,
        RouterLink,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
        ArtemisDurationFromSecondsPipe,
        CourseTitleBarTitleDirective,
        CourseTitleBarActionsDirective,
        CourseTitleBarTitleComponent,
        TumAetUiButtonComponent,
        TumAetUiButtonDirective,
        TumAetUiTooltipDirective,
        TumAetUiTagComponent,
        TumAetUiMessageComponent,
        TumAetUiPaginatorComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiSelectComponent,
        TumAetUiInputDirective,
        FocusChipComponent,
        MetisTextComponent,
    ],
})
export class MetisQuestionReviewComponent implements OnInit {
    private readonly activatedRoute = inject(ActivatedRoute);
    private readonly metisService = inject(MetisService);
    private readonly alertService = inject(AlertService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);

    /** Resolved by the route; the page is only reachable with it. */
    protected readonly exercise: ProgrammingExercise = this.activatedRoute.snapshot.data['exercise'];
    protected readonly courseId = Number(this.activatedRoute.parent?.snapshot.paramMap.get('courseId'));

    protected readonly faArrowLeft = faArrowLeft;
    protected readonly faCheck = faCheck;
    protected readonly faCheckDouble = faCheckDouble;
    protected readonly faPen = faPen;
    protected readonly faSync = faSync;

    /** The content of the page, from the counts and the filters down to the paginator. */
    private readonly content = viewChild.required<ElementRef<HTMLElement>>('content');

    protected readonly pageSize = PAGE_SIZE;

    /** The last page the server sent; undefined until the first one is there. */
    readonly reviewPage = signal<MetisReviewPageDTO | undefined>(undefined);
    protected readonly loadFailed = signal(false);
    readonly groupFilter = signal<string>(ALL);
    readonly statusFilter = signal<ReviewStatusFilter>(ALL);
    /** The question whose text is open in the editor, if any; only one is edited at a time. */
    readonly editingQuestionId = signal<number | undefined>(undefined);
    readonly editDraft = signal('');
    /** Questions the model is generating again right now; their buttons are disabled meanwhile. */
    readonly regeneratingIds = signal<ReadonlySet<number>>(new Set());

    /** The page to read next. It can be ahead of the page on screen while that page is on its way. */
    private requestedPage = 0;

    /** The read of the page under way, if any. Every read asks for what the filters and the paginator say now, so a newer one replaces it. */
    private pageRead?: Subscription;

    private readonly locale = getCurrentLocaleSignal(this.translateService);

    /** The page on screen: none after a failed read, because the last one might not be what the filters and the paginator ask for. */
    protected readonly shownPage = computed(() => (this.loadFailed() ? undefined : this.reviewPage()));

    readonly students = computed<ReviewStudentView[]>(() => (this.shownPage()?.rows ?? []).map(toStudentView));

    /** How many students of the whole exercise are in each review status, whatever the filters keep. */
    readonly counts = computed<Record<ReviewStatus, number>>(() => {
        const counts: Record<ReviewStatus, number> = { PREPARING: 0, AWAITING: 0, RELEASED: 0, SKIPPED: 0, FAILED: 0 };
        for (const status of CHECK_STATUSES) {
            counts[REVIEW_STATUS[status]] += this.reviewPage()?.statusCounts[status] ?? 0;
        }
        return counts;
    });

    protected readonly groupOptions = computed<SelectOption<string>[]>(() => {
        this.locale();
        const titles = this.reviewPage()?.tutorialGroupTitles ?? [];
        return tutorialGroupFilterOptions(titles, { label: this.translateService.instant('artemisApp.metis.review.filters.allGroups'), value: ALL });
    });

    protected readonly statusOptions = computed<SelectOption<ReviewStatusFilter>[]>(() => {
        this.locale();
        return STATUS_FILTER_VALUES.map((status) => ({ label: this.translateService.instant(STATUS_FILTER_KEYS[status]), value: status }));
    });

    ngOnInit(): void {
        this.load();
    }

    /** Reads the requested page of the students that the filters keep. A read still under way ends here. */
    protected load(): void {
        const group = this.groupFilter();
        const status = this.statusFilter();
        this.pageRead?.unsubscribe();
        this.pageRead = this.metisService
            .reviewPage(this.exercise.id!, {
                tutorialGroupTitle: group === ALL ? undefined : group,
                statuses: status === ALL ? undefined : CHECK_STATUSES.filter((checkStatus) => REVIEW_STATUS[checkStatus] === status),
                page: this.requestedPage,
                size: PAGE_SIZE,
            })
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (reviewPage) => {
                    this.requestedPage = reviewPage.page;
                    this.reviewPage.set(reviewPage);
                    this.loadFailed.set(false);
                },
                error: () => this.loadFailed.set(true),
            });
    }

    onGroupFilterChange(group: string): void {
        this.groupFilter.set(group);
        this.requestedPage = 0;
        this.load();
    }

    onStatusFilterChange(status: ReviewStatusFilter): void {
        this.statusFilter.set(status);
        this.requestedPage = 0;
        this.load();
    }

    /** Shows another page of students from its top; the paginator sits below them, so the page would otherwise open at its end. */
    protected onPageChange(page: number): void {
        this.requestedPage = page;
        this.load();
        this.content().nativeElement.scrollIntoView({ block: 'start' });
    }

    statusSeverity(status: ReviewStatus): TumAetUiTagSeverity {
        return REVIEW_STATUS_SEVERITY[status];
    }

    /** The label of the regenerate button: it reads "Regenerating…" while the model works on that question. */
    regenerateLabelKey(questionId: number): string {
        return this.regeneratingIds().has(questionId) ? 'artemisApp.metis.review.regenerating' : 'artemisApp.metis.review.regenerate';
    }

    /**
     * Whether the server still accepts a new text or a regeneration for the question: nobody has seen it, and the check
     * of its student is generated but not started (in review or released). Everything else is answered with 409.
     * @param row the student the question belongs to
     * @param question the main question
     */
    isEditable(row: MetisReviewRowDTO, question: MetisQuestionDTO): boolean {
        return !question.shownAt && EDITABLE_CHECK_STATUSES.includes(row.check.status);
    }

    /**
     * The failure reason of a skipped or failed check as a translation key, or undefined when the server named none.
     * @param row the student whose check was skipped or failed
     */
    failureReasonKey(row: MetisReviewRowDTO): string | undefined {
        return row.check.failureReason ? `artemisApp.metis.failureReason.${row.check.failureReason}` : undefined;
    }

    approveQuestion(question: MetisQuestionDTO): void {
        this.run(this.metisService.approveQuestion(this.exercise.id!, question), (approved) => this.patchQuestions([approved]));
    }

    /** Approves what is still open for one student; questions approved earlier are left alone. */
    approveStudent(view: ReviewStudentView): void {
        if (view.unapproved.length === 0) {
            return;
        }
        const approvals = view.unapproved.map((question) => this.metisService.approveQuestion(this.exercise.id!, question));
        this.run(forkJoin(approvals), (approved) => this.patchQuestions(approved));
    }

    /** Approves every open main question of the exercise, also those the filters hide and those on other pages. */
    approveAllRemaining(): void {
        this.run(this.metisService.approveAllQuestions(this.exercise.id!));
    }

    startEditing(question: MetisQuestionDTO): void {
        this.editingQuestionId.set(question.id);
        this.editDraft.set(question.questionText);
    }

    cancelEditing(): void {
        this.editingQuestionId.set(undefined);
    }

    saveText(question: MetisQuestionDTO): void {
        const text = this.editDraft().trim();
        if (!text) {
            return;
        }
        this.run(this.metisService.updateQuestionText(this.exercise.id!, question.id, text), (updated) => {
            // The editor closes only while it still holds the saved text: the editor may have typed on or opened another question while the save ran
            if (this.editingQuestionId() === question.id && this.editDraft().trim() === text) {
                this.editingQuestionId.set(undefined);
            }
            this.patchQuestions([updated]);
        });
    }

    /**
     * Asks the model for a new wording; the old text stays visible until the new one is there. The new wording is not
     * approved, so with a review the server returns the check to review, also one that an approval released while the
     * model was working.
     */
    regenerate(question: MetisQuestionDTO): void {
        this.regeneratingIds.update((ids) => new Set([...ids, question.id]));
        const regeneration = this.metisService.regenerateQuestion(this.exercise.id!, question.id).pipe(
            finalize(() =>
                this.regeneratingIds.update((ids) => {
                    const next = new Set(ids);
                    next.delete(question.id);
                    return next;
                }),
            ),
        );
        this.run(regeneration, (regenerated) => {
            this.patchQuestions([regenerated]);
            this.alertService.info('artemisApp.metis.review.regenerated', { count: regenerated.regenerationCount });
        });
    }

    /**
     * Runs a review action, applies its result at once and then reads the page again. A read under way started before the action and could bring back the
     * state from before it, so it is replaced. A refused action only reads the page again: the global HTTP error handling shows the server's message, and the
     * read removes the buttons the server no longer accepts.
     */
    private run<T>(action: Observable<T>, apply?: (result: T) => void): void {
        action.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
            next: (result) => {
                apply?.(result);
                this.load();
            },
            error: () => this.load(),
        });
    }

    /** Puts the questions the server returned into their rows. A question that is no longer on the page, because another page was opened meanwhile, changes nothing. */
    private patchQuestions(questions: MetisQuestionDTO[]): void {
        const byId = new Map(questions.map((question) => [question.id, question]));
        this.reviewPage.update((reviewPage) => {
            if (!reviewPage) {
                return undefined;
            }
            const rows = reviewPage.rows.map((row) => cloneWith(row, { questions: row.questions.map((question) => byId.get(question.id) ?? question) }));
            return cloneWith(reviewPage, { rows });
        });
    }
}
