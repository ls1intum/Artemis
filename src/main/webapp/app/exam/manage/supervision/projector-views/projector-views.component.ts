import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { Observable } from 'rxjs';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { SeatingPlanCardComponent } from 'app/exam/manage/supervision/projector-views/seating-plan-card/seating-plan-card.component';
import { ToiletSignCardComponent } from 'app/exam/manage/supervision/projector-views/toilet-sign-card/toilet-sign-card.component';
import { REFRESH_MS, toPositiveInteger } from 'app/exam/manage/supervision/seating-plan/seating-plan-parameters';
import { rememberRoom, restoreRoom } from 'app/exam/manage/supervision/room-selection';
import { mapToiletSignError, shouldAcceptBoard } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-board';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { type ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamSupervisionApi } from 'app/openapi/api/exam-supervision-api';
import { ExamToiletSignApi } from 'app/openapi/api/exam-toilet-sign-api';
import type { ExamSupervisionContext } from 'app/openapi/model/exam-supervision-context';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { Subscription } from 'rxjs';
import type { ExamToiletSignBoard } from 'app/openapi/model/exam-toilet-sign-board';

/** The failures the Projector Views page can show instead of the room selection. */
type ProjectorViewsError = 'forbidden' | 'notFound' | 'conflict' | 'generic';

/** The translation key of each load failure. The record is exhaustive by type, so a new state cannot miss its key. */
const LOAD_ERROR_TITLE_KEYS: Record<ProjectorViewsError, string> = {
    forbidden: 'artemisApp.examSupervision.forbidden',
    notFound: 'artemisApp.examSupervision.notFound',
    conflict: 'artemisApp.examSupervision.conflict',
    generic: 'artemisApp.examSupervision.loadError',
};

/** The board failures the page explains in the toilet-sign cell; only `loadError` is retryable. */
type ToiletBoardError = 'forbidden' | 'notFound' | 'conflict' | 'loadError';

/** The translation key of each board failure; the record is exhaustive by type, as for the page's own states. */
const TOILET_BOARD_ERROR_TITLE_KEYS: Record<ToiletBoardError, string> = {
    forbidden: 'artemisApp.examSupervision.forbidden',
    notFound: 'artemisApp.examSupervision.notFound',
    conflict: 'artemisApp.examSupervision.conflict',
    loadError: 'artemisApp.examSupervision.toiletSign.loadError',
};

/**
 * The editor-facing entry point of the exam supervision displays.
 *
 * The page loads the supervision context, keeps the room the staff selected for this exam and hands the selected
 * room to the seating-plan card. It never requests a seating plan itself: the card only prepares the projector URL
 * and the projector window fetches the plan when it is opened.
 *
 * The page also owns the toilet-sign board of the exam: it loads it beside the context, keeps it live over the
 * exam's topic and runs the sync and release requests the toilet-sign card reports. The sign window is a separate
 * document with its own board, so the two consumers never share state.
 *
 * A room that is no longer offered falls back to the first offered room, and a lost connection only disables the
 * open button: the room list stays readable and a reconnect refetches it. While the page is visible, the context is
 * also refreshed in the background, so the student counts follow a changed seating; the refresh shows nothing unless
 * a room changed. Only one context request runs at a time, and a new one cancels the one before.
 */
@Component({
    selector: 'jhi-projector-views',
    imports: [
        FormsModule,
        ArtemisTranslatePipe,
        CourseTitleBarActionsDirective,
        CourseTitleBarTitleDirective,
        SeatingPlanCardComponent,
        ToiletSignCardComponent,
        TumAetUiButtonDirective,
        TumAetUiEmptyStateActionsDirective,
        TumAetUiEmptyStateComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiSelectComponent,
    ],
    templateUrl: './projector-views.component.html',
    styleUrl: './projector-views.component.css',
})
export class ProjectorViewsComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly examSupervisionApi = inject(ExamSupervisionApi);
    private readonly examToiletSignApi = inject(ExamToiletSignApi);
    private readonly localStorage = inject(LocalStorageService);
    private readonly websocketService = inject(WebsocketService);
    private readonly alertService = inject(AlertService);
    private readonly destroyRef = inject(DestroyRef);

    /** The loaded supervision context, absent while the first request runs or after a failure. */
    readonly context = signal<ExamSupervisionContext | undefined>(undefined);
    /** Whether the context request is still running. */
    readonly loading = signal(true);
    /** The failure to show instead of the room selection, absent while loading or after a success. */
    readonly loadError = signal<ProjectorViewsError | undefined>(undefined);
    /** The room the seating-plan card uses, remembered per exam. */
    readonly selectedRoomId = signal<number | undefined>(undefined);
    /** Whether an existing connection was lost, which disables the open button. */
    readonly disconnected = signal(false);

    /** The toilet-sign board of the exam, absent until the first board request succeeds. */
    readonly toiletBoard = signal<ExamToiletSignBoard | undefined>(undefined);
    /** The last accepted board, kept when the board is dropped, so an older board that arrives later is still rejected. */
    private latestToiletBoard?: ExamToiletSignBoard;
    /** Whether the connection state was seen once; the first value is the current state, not a new connection. */
    private connectionStateSeen = false;
    /** Whether a sync or release request is running, which disables the toilet-sign card's controls. */
    readonly toiletPending = signal(false);
    /** The failure of the last board request, which the toilet-sign cell explains instead of the card. */
    readonly toiletLoadError = signal<ToiletBoardError | undefined>(undefined);

    /** The rooms the exam offers, in server order. */
    protected readonly rooms = computed(() => this.context()?.rooms ?? []);
    /** The options of the room select; the composed label is built here because the select renders one property. */
    protected readonly roomOptions = computed(() => this.rooms().map((room) => ({ id: room.id, label: `${room.roomNumber} · ${room.name}` })));
    /**
     * Whether the page shows the loading state instead of its content.
     *
     * Only the first request does: a refetch after a reconnect keeps the rooms and the seating-plan card on screen,
     * so the identifier and the seconds the user chose survive it.
     */
    protected readonly showLoading = computed(() => this.loading() && this.context() === undefined);
    /** The room of the current selection, absent for an exam without rooms. */
    protected readonly selectedRoom = computed(() => this.rooms().find((room) => room.id === this.selectedRoomId()));
    /** The translation key of the current load failure, absent while the page loads or shows the rooms. */
    protected readonly loadErrorTitleKey = computed(() => {
        const error = this.loadError();
        return error ? LOAD_ERROR_TITLE_KEYS[error] : undefined;
    });
    /** The translation key of the current board failure, absent while the board loads or is shown. */
    protected readonly toiletLoadErrorTitleKey = computed(() => {
        const error = this.toiletLoadError();
        return error === undefined ? undefined : TOILET_BOARD_ERROR_TITLE_KEYS[error];
    });

    protected readonly courseId = signal<number | undefined>(undefined);
    protected readonly examId = signal<number | undefined>(undefined);

    /** The running context request, cancelled when the next one starts. */
    private request?: Subscription;
    /** The running board request, cancelled when the next one starts, so only the latest answer or failure counts. */
    private toiletRequest?: Subscription;

    constructor() {
        this.readParameters();
        this.websocketService.connectionState.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((state) => this.onConnectionState(state));
        const timer = setInterval(() => this.refreshContext(), REFRESH_MS);
        this.destroyRef.onDestroy(() => {
            clearInterval(timer);
            this.request?.unsubscribe();
            this.toiletRequest?.unsubscribe();
        });
    }

    /**
     * Selects a room from the title-bar select and remembers it for this exam.
     *
     * The select is bound with `optionValue="id"`, so the emitted value is the numeric room id. Anything else is
     * ignored rather than written into the selection: a room object in the signal would break the card.
     */
    protected selectRoom(roomId: unknown): void {
        const examId = this.examId();
        if (typeof roomId !== 'number' || examId === undefined) {
            return;
        }
        this.selectedRoomId.set(roomId);
        rememberRoom(this.localStorage, examId, roomId);
    }

    /** Repeats the context request after a generic failure. */
    protected retry(): void {
        this.load();
    }

    /** Repeats only the toilet-sign board request after it failed, leaving the context and the seating card alone. */
    protected retryToiletBoard(): void {
        this.loadToiletBoard();
    }

    /**
     * Syncs the selected room with the rooms the card reported.
     *
     * The card emits the full list without the own room id (the server adds it) and never calls the API itself.
     * The list replaces the whole group, so it carries the version of the shown board: the server refuses it when
     * another window changed the board in the meantime instead of dropping that change.
     */
    protected syncRooms(roomIds: number[]): void {
        const board = this.toiletBoard();
        if (board === undefined) {
            return;
        }
        const syncedRooms = { roomIds, generation: board.generation ?? 0, revision: board.revision ?? 0 };
        this.runToiletAction((courseId, examId, roomId) => this.examToiletSignApi.updateSyncedRooms(courseId, examId, roomId, syncedRooms, this.silentOptions()));
    }

    /** Releases the lock of the selected room's group; the server frees the group and audits the release. */
    protected releaseLock(): void {
        this.runToiletAction((courseId, examId, roomId) => this.examToiletSignApi.releaseToiletSignLock(courseId, examId, roomId, this.silentOptions()));
    }

    /**
     * Reads the route ids once.
     *
     * A broken route is a terminal generic failure: without a course and an exam there is nothing to ask the server
     * for, and the shell can only be entered through the real exam url.
     */
    private readParameters(): void {
        const courseId = toPositiveInteger(this.route.snapshot.paramMap.get('courseId'));
        const examId = toPositiveInteger(this.route.snapshot.paramMap.get('examId'));
        if (courseId === undefined || examId === undefined) {
            this.loading.set(false);
            this.loadError.set('generic');
            return;
        }
        this.courseId.set(courseId);
        this.examId.set(examId);
        this.subscribeToiletSigns(examId);
        this.load();
    }

    /**
     * Subscribes once to the exam's toilet-sign topic, torn down with the page.
     *
     * Subscribing alone receives nothing (STOMP does not replay), so the board is fetched beside the context on open
     * and on every reconnect; the subscription only carries the changes made in between. The ids are validated
     * before this runs, so the page never subscribes to a topic it cannot name.
     */
    private subscribeToiletSigns(examId: number): void {
        this.websocketService
            .subscribe<ExamToiletSignBoard>(`/topic/exam/${examId}/supervision/toilet-signs`)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((board) => this.applyToiletBoard(board));
    }

    /**
     * Fetches the context silently, so only the inline page state reports a failure.
     *
     * After a reconnect the rooms are already on screen, and a failure that may pass keeps them there together with
     * the card and its settings. Only a refused access, an unknown exam or a conflict replaces them.
     */
    private load(): void {
        const courseId = this.courseId();
        const examId = this.examId();
        // Reachable after a reconnect on a URL whose ids were never read: onConnectionState calls load() again.
        if (courseId === undefined || examId === undefined) {
            return;
        }
        this.loading.set(true);
        this.loadError.set(undefined);
        this.loadToiletBoard();
        this.request?.unsubscribe();
        this.request = this.examSupervisionApi.getSupervisionContext(courseId, examId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) }).subscribe({
            next: (context) => {
                this.context.set(context);
                this.selectedRoomId.set(restoreRoom(this.localStorage, examId, context.rooms ?? []));
                this.loading.set(false);
            },
            error: (error: HttpErrorResponse) => {
                // A session expiry is handled by AuthExpiredInterceptor, which signs the user out; the page has
                // no inline state for it.
                if (error.status === 401) {
                    return;
                }
                this.loading.set(false);
                if (this.context() === undefined || isTerminal(error.status)) {
                    this.showError(error.status);
                }
            },
        });
    }

    /**
     * Fetches the context in the background and shows it only if a room changed.
     *
     * The loading and error states stay untouched and the remembered room is only replaced when the exam no longer
     * offers it, so the card keeps the identifier and the seconds the user chose. A failure that may pass keeps the
     * shown rooms until the next refresh; a refused access, an unknown exam or a conflict replaces them, since the
     * rooms must not stay usable once the server refused them.
     */
    private refreshContext(): void {
        const courseId = this.courseId();
        const examId = this.examId();
        const current = this.context();
        if (courseId === undefined || examId === undefined || current === undefined) {
            return;
        }
        const requestRunning = this.request !== undefined && !this.request.closed;
        if (requestRunning || document.visibilityState !== 'visible') {
            return;
        }
        this.request = this.examSupervisionApi.getSupervisionContext(courseId, examId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) }).subscribe({
            next: (context) => {
                if (sameContext(current, context)) {
                    return;
                }
                this.context.set(context);
                const rooms = context.rooms ?? [];
                if (!rooms.some((room) => room.id === this.selectedRoomId())) {
                    this.selectedRoomId.set(restoreRoom(this.localStorage, examId, rooms));
                }
                // A new room assignment changes the board too. Reading it lets the server store and send the new
                // revision, which also reaches every open sign window.
                if (!sameRoomIds(current, context)) {
                    this.loadToiletBoard();
                }
            },
            error: (error: HttpErrorResponse) => {
                if (isTerminal(error.status)) {
                    this.showError(error.status);
                }
            },
        });
    }

    /** Replaces the rooms and the card with the page state of a failed context request. */
    private showError(status: number): void {
        this.context.set(undefined);
        this.selectedRoomId.set(undefined);
        this.loadError.set(this.mapError(status));
    }

    /** Maps the status of a rejected context request to the page state that explains it. */
    private mapError(status: number): ProjectorViewsError {
        switch (status) {
            case 403:
                return 'forbidden';
            case 404:
                return 'notFound';
            case 409:
                return 'conflict';
            default:
                return 'generic';
        }
    }

    /**
     * Fetches the toilet-sign board silently, beside the context.
     *
     * A failed board request never touches the page-level load state: the seating card keeps working and the toilet
     * cell explains the failure itself. Only the generic failure is retryable; the mapped 403/404/409 states are not
     * and drop the board. After a generic failure a shown board stays readable beside the message and its retry, but
     * its actions are disabled until a request succeeds, because the board may be outdated.
     */
    private loadToiletBoard(): void {
        const courseId = this.courseId();
        const examId = this.examId();
        if (courseId === undefined || examId === undefined) {
            return;
        }
        // The failure stays until a request succeeds, so a stale board stays disabled while the retry runs.
        this.toiletRequest?.unsubscribe();
        this.toiletRequest = this.examToiletSignApi.getToiletSigns(courseId, examId, this.silentOptions()).subscribe({
            next: (board) => {
                this.toiletLoadError.set(undefined);
                this.applyToiletBoard(board);
            },
            error: (error: HttpErrorResponse) => {
                // A session expiry is handled by AuthExpiredInterceptor, which signs the user out; the page has
                // no inline state for it.
                if (error.status === 401) {
                    return;
                }
                const boardError = this.mapToiletBoardError(error.status);
                if (boardError !== 'loadError') {
                    this.toiletBoard.set(undefined);
                }
                this.toiletLoadError.set(boardError);
            },
        });
    }

    /** Maps the status of a rejected board request to the state that explains it, as the page's own load does. */
    private mapToiletBoardError(status: number): ToiletBoardError {
        switch (status) {
            case 403:
                return 'forbidden';
            case 404:
                return 'notFound';
            case 409:
                return 'conflict';
            default:
                return 'loadError';
        }
    }

    /** Replaces the shown board only when it is not older than what the page already has, whether it came by REST or by the topic. */
    private applyToiletBoard(board: ExamToiletSignBoard): void {
        if (shouldAcceptBoard(this.latestToiletBoard, board)) {
            this.latestToiletBoard = board;
            this.toiletBoard.set(board);
        }
    }

    /**
     * Runs one toilet-sign action for the selected room, guarded by `pending`.
     *
     * The answer is applied through the revision guard, so a stale answer cannot overwrite a newer board. A rejected
     * action clears `pending` first, shows the standard Artemis alert of the server error and refetches the board, because a
     * conflict is a lost race and the refetch displays the winning state.
     */
    private runToiletAction(request: (courseId: number, examId: number, roomId: number) => Observable<ExamToiletSignBoard>): void {
        const courseId = this.courseId();
        const examId = this.examId();
        const roomId = this.selectedRoomId();
        if (this.toiletPending() || courseId === undefined || examId === undefined || roomId === undefined) {
            return;
        }
        this.toiletPending.set(true);
        request(courseId, examId, roomId).subscribe({
            next: (board) => {
                this.applyToiletBoard(board);
                this.toiletPending.set(false);
            },
            error: (error: HttpErrorResponse) => {
                this.toiletPending.set(false);
                // A session expiry signs the tab out globally; the page has no inline state for it.
                if (error.status === 401) {
                    return;
                }
                this.alertService.error(`artemisApp.examSupervision.toiletSign.error.${mapToiletSignError(error.status, error.error?.errorKey)}`);
                this.loadToiletBoard();
            },
        });
    }

    /** The silent options every toilet-sign request passes, so the inline page states are the only failure UI. */
    private silentOptions(): { context: HttpContext } {
        return { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) };
    }

    /**
     * Keeps the offline flag in step with the connection and refetches the context after a reconnect.
     *
     * A first load is not offline even though the websocket starts disconnected: only a connection that existed
     * before can be lost. The refetch restores the remembered room if the exam still offers it. The board is also
     * refetched on every other new connection, because the websocket service hides an outage of a few seconds and the
     * first connection can open after the first board request, so topic pushes may have been missed either way.
     */
    private onConnectionState(state: ConnectionState): void {
        const current = !this.connectionStateSeen;
        this.connectionStateSeen = true;
        const disconnected = !state.connected && state.wasEverConnectedBefore;
        const wasDisconnected = this.disconnected();
        this.disconnected.set(disconnected);
        if (!disconnected && wasDisconnected) {
            this.load();
        } else if (state.connected && !current) {
            this.loadToiletBoard();
        }
    }
}

/** Whether a failed context request means the rooms no longer apply, rather than a failure that may pass. */
function isTerminal(status: number): boolean {
    return status === 403 || status === 404 || status === 409;
}

/** Whether two context responses carry the same exam data and the same rooms with the same student counts, in order. */
function sameContext(left: ExamSupervisionContext, right: ExamSupervisionContext): boolean {
    const leftRooms = left.rooms ?? [];
    const rightRooms = right.rooms ?? [];
    return (
        left.examId === right.examId &&
        left.title === right.title &&
        left.startDate === right.startDate &&
        left.endDate === right.endDate &&
        leftRooms.length === rightRooms.length &&
        leftRooms.every((room, index) => sameRoom(room, rightRooms[index]))
    );
}

/** Whether two context responses offer the same rooms, whatever their counts and names. */
function sameRoomIds(left: ExamSupervisionContext, right: ExamSupervisionContext): boolean {
    const leftIds = (left.rooms ?? []).map((room) => room.id);
    const rightIds = (right.rooms ?? []).map((room) => room.id);
    return leftIds.length === rightIds.length && leftIds.every((id, index) => id === rightIds[index]);
}

/** Whether two rooms of a context response would render the same. */
function sameRoom(left: ExamSupervisionRoom, right: ExamSupervisionRoom | undefined): boolean {
    return (
        left.id === right?.id && left.roomNumber === right.roomNumber && left.name === right.name && left.building === right.building && left.studentCount === right.studentCount
    );
}
