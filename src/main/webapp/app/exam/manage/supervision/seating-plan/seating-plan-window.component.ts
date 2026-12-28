import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { ProjectorFrameComponent } from 'app/exam/manage/supervision/projector-frame/projector-frame.component';
import { SeatingPlanDisplayComponent, type SeatingPlanDisplayError } from 'app/exam/manage/supervision/seating-plan/seating-plan-display.component';
import { paginate } from 'app/exam/manage/supervision/seating-plan/seating-plan-paging';
import { REFRESH_MS, SECONDS_DEFAULT, parseSeatingPlanParameters, toPositiveInteger } from 'app/exam/manage/supervision/seating-plan/seating-plan-parameters';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { type ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamSupervisionApi } from 'app/openapi/api/exam-supervision-api';
import type { ExamSupervisionSeatingPlan } from 'app/openapi/model/exam-supervision-seating-plan';
import type { SeatingPlanIdentifier } from 'app/openapi/model/seating-plan-identifier';
import type { ExamSupervisionSeatingPlanEntry } from 'app/openapi/model/exam-supervision-seating-plan-entry';
import type { Subscription } from 'rxjs';

/** How often the progress and the countdown are re-evaluated; the page only turns every few seconds. */
const TICK_MS = 250;

/**
 * The failures the projector window can show.
 *
 * `invalidLink`, `conflict` and `loadError` have no counterpart in the display, so the window renders them on the
 * stage itself: the link can be broken before a room is known, the display has no conflict state, and only the
 * generic failure offers a retry.
 */
type SeatingPlanWindowError = 'invalidLink' | 'loadError' | 'forbidden' | 'roomNotFound' | 'conflict';

/**
 * The reachable projector URL of one room's seating plan.
 *
 * The window is deliberately the only stateful part of the projector. It reads the query and route parameters once,
 * fetches the plan, slices it with the pure paging helper and turns the page on a timestamp-based timer. The display
 * stays a presentation component, so the timer can be tested without layout and the layout without fake timers.
 *
 * The index is only moved by {@link nextPage}, which both the timer and the manual controls use; it wraps at both
 * ends and resets the countdown, so an automatic turn, a previous click and a next click all share one rule. A hidden
 * tab contributes no time because every tick stores a fresh baseline, and a refetch after a reconnect keeps the plan
 * paused instead of flipping a page while nobody is watching. While the tab is visible, the plan is also refreshed in
 * the background, offline included, because a lost websocket says nothing about whether access to the plan still
 * holds. The refresh shows nothing unless an entry changed, and never moves the countdown.
 *
 * Only one plan request runs at a time: a new one cancels the one before, so an older answer can never replace a
 * newer one.
 */
@Component({
    selector: 'jhi-seating-plan-window',
    imports: [RouterLink, ProjectorFrameComponent, SeatingPlanDisplayComponent, TumAetUiButtonDirective, TumAetUiProgressSpinnerComponent, ArtemisTranslatePipe],
    templateUrl: './seating-plan-window.component.html',
    styleUrl: './seating-plan-window.component.css',
})
export class SeatingPlanWindowComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly examSupervisionApi = inject(ExamSupervisionApi);
    private readonly websocketService = inject(WebsocketService);
    private readonly destroyRef = inject(DestroyRef);

    /** Whether the first plan request is still running. */
    protected readonly loading = signal(true);
    /** The failure to show instead of a plan, absent while the plan is loading or available. */
    protected readonly error = signal<SeatingPlanWindowError | undefined>(undefined);
    /** Whether the connection is lost, which pauses the plan and disables the controls. */
    protected readonly offline = signal(false);
    /** Whether the automatic paging is paused. */
    protected readonly paused = signal(false);
    /** The elapsed share of the page interval, from 0 to 1. */
    protected readonly progress = signal(0);

    private readonly plan = signal<ExamSupervisionSeatingPlan | undefined>(undefined);
    private readonly pages = signal<ExamSupervisionSeatingPlanEntry[][]>([]);
    private readonly currentPage = signal(0);
    protected readonly identifier = signal<SeatingPlanIdentifier>('NAME');

    /** Empty entries for the display's error state; the error state never renders the columns. */
    protected readonly noEntries: readonly ExamSupervisionSeatingPlanEntry[] = [];

    /** Whether the window shows the loading state; a refetch after a reconnect keeps the current plan on screen. */
    protected readonly showLoading = computed(() => this.loading() && this.plan() === undefined);
    /** The 1-based page index the display shows. */
    protected readonly pageIndex = computed(() => this.currentPage() + 1);
    /** The number of pages of the plan, `0` for an empty room. */
    protected readonly pageCount = computed(() => this.pages().length);
    /** The entries of the current page, in server order. */
    protected readonly currentEntries = computed(() => this.pages()[this.currentPage()] ?? []);
    /**
     * The entries of the page the timer turns to next, in server order.
     *
     * The timer wraps, so the page after the last one is the first one; a single page has no next page at all.
     */
    protected readonly nextEntries = computed(() => {
        const pages = this.pages();
        return pages.length > 1 ? pages[(this.currentPage() + 1) % pages.length] : [];
    });
    /** The failure the display can render itself; the other failures are rendered by the window. */
    protected readonly displayError = computed<SeatingPlanDisplayError | undefined>(() => {
        const error = this.error();
        return error === 'forbidden' || error === 'roomNotFound' ? error : undefined;
    });
    /** The room number of the loaded plan, empty while a window-rendered state is shown. */
    protected readonly roomNumber = computed(() => this.plan()?.roomNumber ?? '');
    /** The title of the exam for the header; absent until it is known or if it could not be loaded. */
    protected readonly examTitle = signal<string | undefined>(undefined);
    /** The room name of the loaded plan, empty while a window-rendered state is shown. */
    protected readonly roomName = computed(() => this.plan()?.roomName ?? '');
    /** The translation key of a window-rendered failure, absent while the display renders the failure. */
    protected readonly windowErrorMessageKey = computed(() => {
        switch (this.error()) {
            case 'invalidLink':
                return 'artemisApp.examSupervision.projector.invalidLink';
            case 'conflict':
                return 'artemisApp.examSupervision.conflict';
            case 'loadError':
                return 'artemisApp.examSupervision.projector.loadError';
            default:
                return undefined;
        }
    });

    private courseId?: number;
    private examId?: number;
    private roomId?: number;
    private intervalMs = SECONDS_DEFAULT * 1000;
    private elapsed = 0;
    private lastRefresh = Date.now();
    /** The running plan request, cancelled when the next one starts. */
    private request?: Subscription;
    private lastTick = Date.now();
    private timer?: ReturnType<typeof setInterval>;

    constructor() {
        this.readParameters();
        document.addEventListener('visibilitychange', this.onVisibilityChange);
        this.timer = setInterval(() => this.tick(), TICK_MS);
        this.websocketService.connectionState.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((state) => this.onConnectionState(state));
        this.destroyRef.onDestroy(() => {
            clearInterval(this.timer);
            this.request?.unsubscribe();
            document.removeEventListener('visibilitychange', this.onVisibilityChange);
        });
    }

    /**
     * Moves the page by the given delta and resets the countdown; the plan stays paused if it was paused.
     *
     * A delta of zero is the clamp after a refetch: a page that still exists is kept, a page that no longer
     * exists is clamped to the last page, and an empty plan falls back to zero. This is the only method that
     * writes the page index, so the timer, the previous control, the next control and the refetch share one rule.
     */
    protected nextPage(delta: number): void {
        const count = this.pages().length;
        if (count === 0) {
            this.currentPage.set(0);
        } else if (delta === 0) {
            this.currentPage.set(Math.min(this.currentPage(), count - 1));
        } else {
            this.currentPage.set((this.currentPage() + delta + count) % count);
        }
        this.elapsed = 0;
        this.progress.set(0);
    }

    /** Toggles the automatic paging and re-bases the timestamp so the switch itself consumes no time. */
    protected togglePause(): void {
        if (this.offline()) {
            return;
        }
        this.paused.update((paused) => !paused);
        this.lastTick = Date.now();
    }

    /** Repeats the plan request after a generic failure. */
    protected retry(): void {
        this.load();
    }

    /**
     * Reads and validates the route and query parameters once.
     *
     * A broken link is a terminal state: the window never falls back to another room or identifier, because a
     * silently substituted room would put the wrong seating plan on the projector.
     */
    private readParameters(): void {
        const courseId = toPositiveInteger(this.route.snapshot.paramMap.get('courseId'));
        const examId = toPositiveInteger(this.route.snapshot.paramMap.get('examId'));
        const parameters = parseSeatingPlanParameters(this.route.snapshot.queryParamMap);
        if (courseId === undefined || examId === undefined || !parameters.ok) {
            this.loading.set(false);
            this.error.set('invalidLink');
            return;
        }
        this.courseId = courseId;
        this.examId = examId;
        this.roomId = parameters.value.roomId;
        this.identifier.set(parameters.value.identifier);
        this.intervalMs = parameters.value.seconds * 1000;
        this.load();
        this.loadExamTitle();
    }

    /**
     * Fetches the exam title for the header, silently: the plan is complete without it, so a failure only leaves the
     * title out and never replaces the plan with an error.
     */
    private loadExamTitle(): void {
        if (this.courseId === undefined || this.examId === undefined) {
            return;
        }
        this.examSupervisionApi
            .getSupervisionContext(this.courseId, this.examId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) })
            .subscribe({ next: (context) => this.examTitle.set(context.title), error: () => undefined });
    }

    /**
     * Fetches the plan silently, so only the inline projector state reports a failure.
     *
     * After a reconnect the plan is already on screen. An answer then goes through the same in-place update as a
     * background refresh, so an unchanged plan keeps the countdown, and a failure that may pass keeps the plan. Only a
     * refused access, a removed room or a conflict replaces it.
     */
    private load(): void {
        if (this.courseId === undefined || this.examId === undefined || this.roomId === undefined) {
            return;
        }
        this.lastRefresh = Date.now();
        this.loading.set(true);
        this.error.set(undefined);
        this.request?.unsubscribe();
        this.request = this.examSupervisionApi
            .getSeatingPlan(this.courseId, this.examId, this.roomId, this.identifier(), {
                context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true),
            })
            .subscribe({
                next: (plan) => {
                    if (this.plan() === undefined) {
                        this.applyPlan(plan);
                    } else {
                        this.updatePlan(plan);
                    }
                    this.loading.set(false);
                },
                error: (error: HttpErrorResponse) => {
                    // A session expiry is handled by AuthExpiredInterceptor, which signs the tab out and navigates
                    // to /sign-in. Keeping the spinner up is less confusing than a projector state that says the
                    // plan could not be loaded.
                    if (error.status === 401) {
                        return;
                    }
                    this.loading.set(false);
                    if (this.plan() === undefined || isTerminal(error.status)) {
                        this.handleError(error.status);
                    }
                },
            });
    }

    /**
     * Shows a plan while none is on screen and starts its countdown from zero, through {@link nextPage} with a delta
     * of zero. A plan that replaces a shown one goes through {@link updatePlan} instead.
     */
    private applyPlan(plan: ExamSupervisionSeatingPlan): void {
        this.plan.set(plan);
        this.pages.set(paginate(plan.entries ?? []));
        this.nextPage(0);
    }

    /**
     * Fetches the plan in the background and shows it only if an entry changed.
     *
     * Neither the loading state nor the countdown is touched, so an unchanged plan causes no render at all and a
     * changed one only swaps the entries. A failure that may pass, such as a lost request or a server error, keeps the
     * shown plan until the next refresh; a refused access, a removed room or a conflict replaces it, since the plan no
     * longer applies.
     */
    private refresh(): void {
        if (this.courseId === undefined || this.examId === undefined || this.roomId === undefined) {
            return;
        }
        this.lastRefresh = Date.now();
        this.request?.unsubscribe();
        this.request = this.examSupervisionApi
            .getSeatingPlan(this.courseId, this.examId, this.roomId, this.identifier(), {
                context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true),
            })
            .subscribe({
                next: (plan) => {
                    if (this.plan() !== undefined) {
                        this.updatePlan(plan);
                    } else if (this.error() === 'roomNotFound') {
                        this.error.set(undefined);
                        this.applyPlan(plan);
                    }
                },
                error: (error: HttpErrorResponse) => {
                    if (isTerminal(error.status)) {
                        this.handleError(error.status);
                    }
                },
            });
    }

    /** Shows a plan only if an entry changed, keeping the page where possible and the countdown running. */
    private updatePlan(plan: ExamSupervisionSeatingPlan): void {
        const current = this.plan();
        if (current !== undefined && plansEqual(current, plan)) {
            return;
        }
        this.plan.set(plan);
        this.pages.set(paginate(plan.entries ?? []));
        this.clampPage();
    }

    /** Moves the page index back into range after the plan shrank, without touching the countdown. */
    private clampPage(): void {
        const last = Math.max(this.pages().length - 1, 0);
        if (this.currentPage() > last) {
            this.currentPage.set(last);
        }
    }

    /** Maps a request failure to the projector state that the plan deserves. */
    private handleError(status: number): void {
        switch (status) {
            case 403:
                this.error.set('forbidden');
                break;
            case 404:
                this.error.set('roomNotFound');
                break;
            case 409:
                this.error.set('conflict');
                break;
            default:
                this.error.set('loadError');
                break;
        }
        this.plan.set(undefined);
        this.pages.set([]);
        this.elapsed = 0;
        this.progress.set(0);
    }

    /**
     * Advances the countdown from timestamps, never from a counter, so a delayed tick cannot drift.
     *
     * At most one page turns per tick. The elapsed time is discarded when a page turns, and a hidden tab adds no
     * time because its ticks are ignored. A visible window with a plan refreshes it every {@link REFRESH_MS}; hidden
     * tabs and already running requests do not start another request. A window that found its room missing keeps
     * checking too, because a new distribution removes the room assignments before it saves the new ones, so the room
     * can come back under the same id.
     */
    private tick(): void {
        const now = Date.now();
        if (document.visibilityState === 'visible') {
            if (!this.paused() && !this.offline()) {
                this.elapsed += now - this.lastTick;
                if (this.elapsed >= this.intervalMs) {
                    this.nextPage(1);
                } else {
                    this.progress.set(this.elapsed / this.intervalMs);
                }
            }
            const requestRunning = this.request !== undefined && !this.request.closed;
            const checking = this.plan() !== undefined || this.error() === 'roomNotFound';
            if (!requestRunning && checking && now - this.lastRefresh >= REFRESH_MS) {
                this.refresh();
            }
        }
        this.lastTick = now;
    }

    /**
     * Keeps the offline flag and the pause in step with the connection.
     *
     * A first load is not offline even though the websocket starts disconnected: only a connection that existed
     * before can be lost. A reconnect refetches the plan, clamps the page and leaves the plan paused, so a page
     * cannot flip while the hall is unsupervised.
     */
    private onConnectionState(state: ConnectionState): void {
        const offline = !state.connected && state.wasEverConnectedBefore;
        const wasOffline = this.offline();
        this.offline.set(offline);
        if (offline && !wasOffline) {
            this.lastTick = Date.now();
            this.paused.set(true);
        }
        if (!offline && wasOffline) {
            this.load();
        }
    }

    /**
     * Resets the timestamp baseline on every visibility change.
     *
     * The interval is throttled while the tab is hidden, so the time since the last throttled tick would otherwise
     * count as visible time and flip a page the moment the tab comes back. Resetting the baseline makes that time
     * disappear. The manual pause is left untouched: a plan paused by hand stays paused after the tab returns.
     */
    private readonly onVisibilityChange = (): void => {
        this.lastTick = Date.now();
    };
}

/** Whether a failed plan request means the plan no longer applies, rather than a failure that may pass. */
function isTerminal(status: number): boolean {
    return status === 403 || status === 404 || status === 409;
}

/** Whether two plan responses show the same room title and entries in the same order. */
function plansEqual(left: ExamSupervisionSeatingPlan, right: ExamSupervisionSeatingPlan): boolean {
    const leftEntries = left.entries ?? [];
    const rightEntries = right.entries ?? [];
    return (
        left.roomId === right.roomId &&
        left.roomNumber === right.roomNumber &&
        left.roomName === right.roomName &&
        left.identifier === right.identifier &&
        leftEntries.length === rightEntries.length &&
        leftEntries.every((entry, index) => entry.label === rightEntries[index]?.label && entry.seat === rightEntries[index]?.seat)
    );
}
