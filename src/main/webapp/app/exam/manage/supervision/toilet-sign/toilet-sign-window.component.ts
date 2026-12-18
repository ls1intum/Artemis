import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { ProjectorFrameComponent } from 'app/exam/manage/supervision/projector-frame/projector-frame.component';
import { toPositiveInteger } from 'app/exam/manage/supervision/seating-plan/seating-plan-parameters';
import { ToiletSignDisplayComponent, type ToiletSignDisplayError } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-display.component';
import { type ToiletSignActionError, groupOfRoom, mapToiletSignError, shouldAcceptBoard } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-board';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { type ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamSupervisionApi } from 'app/openapi/api/exam-supervision-api';
import { ExamToiletSignApi } from 'app/openapi/api/exam-toilet-sign-api';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { ExamToiletSignBoard } from 'app/openapi/model/exam-toilet-sign-board';
import type { ExamToiletSignGroup } from 'app/openapi/model/exam-toilet-sign-group';
import type { ExamToiletSignStatusUpdateStatusEnum } from 'app/openapi/model/exam-toilet-sign-status-update';
import type { Subscription } from 'rxjs';

/**
 * The failures the projector window can show.
 *
 * `invalidLink`, `conflict` and `loadError` have no counterpart in the display (or need a retry the display does not
 * offer), so the window renders them on the stage itself; `forbidden` and `roomNotFound` are drawn by the display,
 * exactly like the seating window splits its states.
 */
type ToiletSignWindowError = 'invalidLink' | 'loadError' | 'forbidden' | 'roomNotFound' | 'conflict';

/**
 * The reachable projector URL of one room's toilet sign.
 *
 * The window is the only stateful part of the toilet sign. It validates the route (course and exam) and the query
 * (`roomId`) once, loads the board and, after it, the supervision context for the room labels, and then applies the
 * board of every change the server pushes. Every board, from REST or from the topic, is applied through
 * {@link shouldAcceptBoard}, so an answer that arrives late cannot overwrite a newer state. There is no timer and no
 * polling: the board arrives by REST on open, after an action and on every connection, and by the topic in between.
 *
 * The display stays a pure presentation component, so the load and subscription wiring can be tested without layout
 * and the language of the sign without a websocket.
 */
@Component({
    selector: 'jhi-toilet-sign-window',
    imports: [RouterLink, ProjectorFrameComponent, ToiletSignDisplayComponent, TumAetUiButtonDirective, TumAetUiProgressSpinnerComponent, ArtemisTranslatePipe],
    templateUrl: './toilet-sign-window.component.html',
    styleUrl: './toilet-sign-window.component.css',
})
export class ToiletSignWindowComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly examToiletSignApi = inject(ExamToiletSignApi);
    private readonly examSupervisionApi = inject(ExamSupervisionApi);
    private readonly websocketService = inject(WebsocketService);
    private readonly destroyRef = inject(DestroyRef);

    /** Whether the first board request is still running. */
    protected readonly loading = signal(true);
    /** The failure to show instead of a sign, absent while the sign is loading or available. */
    protected readonly error = signal<ToiletSignWindowError | undefined>(undefined);
    /** Whether the connection is lost, which keeps the sign readable but disables its controls. */
    protected readonly offline = signal(false);
    /** Whether a status request is running, which disables the controls. */
    protected readonly pending = signal(false);
    /** The inline message of the last rejected action, absent after a successful one. */
    protected readonly actionError = signal<ToiletSignActionError | undefined>(undefined);
    /** Whether the shown board could not be reloaded, so it may miss changes; the controls stay disabled until a board arrives. */
    protected readonly stale = signal(false);

    private readonly board = signal<ExamToiletSignBoard | undefined>(undefined);
    /** The last accepted board, kept when the sign is hidden, so an older board that arrives later is still rejected. */
    private latestBoard?: ExamToiletSignBoard;
    /** Whether the connection state was seen once; the first value is the current state, not a new connection. */
    private connectionStateSeen = false;
    /** The running board request, cancelled when the next one starts, so only the latest answer or failure counts. */
    private boardRequest?: Subscription;
    /** The running context request; a second one is not started while it runs. */
    private contextRequest?: Subscription;
    private readonly rooms = signal<ExamSupervisionRoom[]>([]);

    protected readonly courseId = signal<number | undefined>(undefined);
    protected readonly examId = signal<number | undefined>(undefined);
    protected readonly roomId = signal<number | undefined>(undefined);

    /** Empty group for the display's error state; the error state never renders the sign. */
    protected readonly emptyGroup: ExamToiletSignGroup = { roomIds: [], status: 'FREE' };

    /** The id of the room this sign belongs to, `0` only while no valid id is known (never rendered then). */
    protected readonly ownRoomId = computed(() => this.roomId() ?? 0);
    /** The group containing the own room, read out of the board only through the pure helper. */
    protected readonly group = computed(() => {
        const board = this.board();
        const roomId = this.roomId();
        return board === undefined || roomId === undefined ? undefined : groupOfRoom(board, roomId);
    });
    /** The failure the display can render itself; the other failures are rendered by the window. */
    protected readonly displayError = computed<ToiletSignDisplayError | undefined>(() => {
        const error = this.error();
        return error === 'forbidden' || error === 'roomNotFound' ? error : undefined;
    });
    /** The translation key of a window-rendered failure, absent while the display renders the failure. */
    protected readonly windowErrorMessageKey = computed(() => {
        switch (this.error()) {
            case 'invalidLink':
                return 'artemisApp.examSupervision.toiletSign.invalidLink';
            case 'conflict':
                return 'artemisApp.examSupervision.conflict';
            case 'loadError':
                return 'artemisApp.examSupervision.toiletSign.loadError';
            default:
                return undefined;
        }
    });

    constructor() {
        this.readParameters();
        this.websocketService.connectionState.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((state) => this.onConnectionState(state));
        this.destroyRef.onDestroy(() => {
            this.boardRequest?.unsubscribe();
            this.contextRequest?.unsubscribe();
        });
    }

    /** Repeats the board and context requests after a generic failure. */
    protected retry(): void {
        this.load();
    }

    /**
     * Requests the given status for the own room's group.
     *
     * The request is `pending`-guarded so a double click cannot race itself; on success the returned board replaces
     * the shown one, and on failure the inline message of the server error is shown and the board refetched, because
     * a 409 is a lost race and the refetch displays the winning state.
     */
    protected setStatus(status: ExamToiletSignStatusUpdateStatusEnum): void {
        const courseId = this.courseId();
        const examId = this.examId();
        const roomId = this.roomId();
        if (this.pending() || courseId === undefined || examId === undefined || roomId === undefined) {
            return;
        }
        this.pending.set(true);
        this.actionError.set(undefined);
        this.examToiletSignApi.updateToiletSignStatus(courseId, examId, roomId, { status }, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) }).subscribe({
            next: (board) => {
                this.applyBoardWithLabels(board);
                this.pending.set(false);
            },
            error: (error: HttpErrorResponse) => {
                this.pending.set(false);
                // A session expiry signs the tab out globally; the window has no inline state for it.
                if (error.status === 401) {
                    return;
                }
                // A role change mid-session invalidates the right that the sign needs: show the forbidden state.
                if (error.status === 403) {
                    this.error.set('forbidden');
                    return;
                }
                this.actionError.set(mapToiletSignError(error.status, error.error?.errorKey));
                this.refetchBoard();
            },
        });
    }

    /**
     * Reads and validates the route and query parameters once.
     *
     * A broken link is a terminal state: the window never falls back to another room, because a silently substituted
     * room would put the wrong sign on the projector. The topic is subscribed only after the ids are valid, and only
     * once for the life of the window.
     */
    private readParameters(): void {
        const courseId = toPositiveInteger(this.route.snapshot.paramMap.get('courseId'));
        const examId = toPositiveInteger(this.route.snapshot.paramMap.get('examId'));
        const roomId = toPositiveInteger(this.route.snapshot.queryParamMap.get('roomId'));
        if (courseId === undefined || examId === undefined || roomId === undefined) {
            this.loading.set(false);
            this.error.set('invalidLink');
            return;
        }
        this.courseId.set(courseId);
        this.examId.set(examId);
        this.roomId.set(roomId);
        this.subscribe();
        this.load();
    }

    /**
     * Subscribes to the exam's toilet-sign topic, torn down with the window.
     *
     * Subscribing alone receives nothing (STOMP does not replay), so the first load and every reconnect refetch the
     * board through REST; the subscription only carries the changes made in between.
     */
    private subscribe(): void {
        const examId = this.examId();
        if (examId === undefined) {
            return;
        }
        this.websocketService
            .subscribe<ExamToiletSignBoard>(`/topic/exam/${examId}/supervision/toilet-signs`)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((board) => this.applyBoardWithLabels(board));
    }

    /** Fetches the board silently, then the context for the room labels; a refetch keeps a visible sign on screen. */
    private load(): void {
        const courseId = this.courseId();
        const examId = this.examId();
        // Reachable after a reconnect on a URL whose ids were never read: onConnectionState calls load() again.
        if (courseId === undefined || examId === undefined) {
            return;
        }
        // The first load shows the spinner; a retry after a failure starts without a board too. A reconnect refetch
        // keeps the current sign readable instead of blanking the projector.
        if (this.board() === undefined) {
            this.loading.set(true);
        }
        // A missing room stays on screen until the answer tells otherwise, instead of a blank projector meanwhile.
        if (this.error() !== 'roomNotFound') {
            this.error.set(undefined);
        }
        this.boardRequest?.unsubscribe();
        this.boardRequest = this.examToiletSignApi.getToiletSigns(courseId, examId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) }).subscribe({
            next: (board) => this.applyLoadedBoard(board),
            error: (error: HttpErrorResponse) => this.handleBoardFailure(error.status),
        });
    }

    /**
     * Applies a fresh board and loads the context afterwards, unless the own room is not on the board.
     *
     * The room is judged on the board that is shown afterwards, which is the shown one if the fresh board is older.
     */
    private applyLoadedBoard(board: ExamToiletSignBoard): void {
        this.applyBoard(board);
        if (this.group() === undefined) {
            this.loading.set(false);
            this.error.set('roomNotFound');
            return;
        }
        if (this.error() === 'roomNotFound') {
            this.error.set(undefined);
        }
        this.loadContext();
    }

    /** Fetches the supervision context silently for the room labels of the chips and the lock note. */
    private loadContext(): void {
        const courseId = this.courseId();
        const examId = this.examId();
        const contextRequestRunning = this.contextRequest !== undefined && !this.contextRequest.closed;
        if (courseId === undefined || examId === undefined || contextRequestRunning) {
            return;
        }
        this.contextRequest = this.examSupervisionApi.getSupervisionContext(courseId, examId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) }).subscribe({
            next: (context) => {
                this.rooms.set(context.rooms ?? []);
                this.loading.set(false);
                // A label failure of the first load is over once the labels arrive for a room that is on the board.
                if (this.error() === 'loadError' && this.group() !== undefined) {
                    this.error.set(undefined);
                }
            },
            error: (error: HttpErrorResponse) => {
                if (error.status === 401) {
                    return;
                }
                const firstLoad = this.loading();
                this.loading.set(false);
                // The labels are a convenience once a sign is shown: it stays with room ids, and the next board loads
                // the labels again. Only the first load, before a sign is shown, reports the failure.
                if (!firstLoad && this.group() !== undefined && !isTerminal(error.status)) {
                    return;
                }
                this.error.set(this.mapLoadError(error.status));
            },
        });
    }

    /**
     * Replaces the shown board only when it is not older than what the window already has.
     *
     * A board without a group for the own room means the room left the exam after the link was built, for example
     * through a new distribution: that is the room-not-found state, not an empty sign. A later board that lists the
     * room again clears it.
     */
    private applyBoard(board: ExamToiletSignBoard): void {
        if (!shouldAcceptBoard(this.latestBoard, board)) {
            return;
        }
        // Every board is complete, so an accepted one is current again.
        this.latestBoard = board;
        this.board.set(board);
        this.stale.set(false);
        const roomId = this.roomId();
        const listed = roomId !== undefined && groupOfRoom(board, roomId) !== undefined;
        if (!listed) {
            this.error.set('roomNotFound');
        } else if (this.error() === 'roomNotFound') {
            this.error.set(undefined);
        }
    }

    /**
     * Applies a pushed board or an action answer, and loads the room labels if the sign has none yet, as after a room
     * that was missing from the first board or a failed label request.
     */
    private applyBoardWithLabels(board: ExamToiletSignBoard): void {
        this.applyBoard(board);
        if (this.group() !== undefined && this.rooms().length === 0) {
            this.loadContext();
        }
    }

    /** Refetches the board after a rejected action, so the winning state of the race is shown. */
    private refetchBoard(): void {
        const courseId = this.courseId();
        const examId = this.examId();
        if (courseId === undefined || examId === undefined) {
            return;
        }
        this.boardRequest?.unsubscribe();
        this.boardRequest = this.examToiletSignApi.getToiletSigns(courseId, examId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) }).subscribe({
            next: (board) => this.applyBoardWithLabels(board),
            error: (error: HttpErrorResponse) => this.handleBoardFailure(error.status),
        });
    }

    /**
     * Handles a failed board request, from a load or from the refetch after a rejected action.
     *
     * A shown sign stays through a failure that may pass, such as a busy or restarting server, but it may miss changes,
     * so it is marked stale until a board arrives. A refused access, an unknown exam or a conflict replaces it. A session
     * expiry is handled by AuthExpiredInterceptor, which signs the tab out.
     */
    private handleBoardFailure(status: number): void {
        if (status === 401) {
            return;
        }
        this.loading.set(false);
        if (this.group() !== undefined && !isTerminal(status)) {
            this.stale.set(true);
            return;
        }
        this.board.set(undefined);
        this.error.set(this.mapLoadError(status));
    }

    /** Maps the status of a rejected load request to the state that explains it. */
    private mapLoadError(status: number): ToiletSignWindowError {
        switch (status) {
            case 403:
                return 'forbidden';
            case 404:
                return 'roomNotFound';
            case 409:
                return 'conflict';
            default:
                return 'loadError';
        }
    }

    /**
     * Keeps the offline flag in step with the connection and refetches both loads on every new connection.
     *
     * A first load is not offline even though the websocket starts disconnected: only a connection that existed before
     * can be lost. The refetch is the replay of the frames missed while no subscription was active. It runs on every
     * connection, not only after a shown outage, because the websocket service hides an outage of a few seconds and
     * the first connection can open after the first board request.
     */
    private onConnectionState(state: ConnectionState): void {
        const current = !this.connectionStateSeen;
        this.connectionStateSeen = true;
        this.offline.set(!state.connected && state.wasEverConnectedBefore);
        if (state.connected && !current) {
            this.load();
        }
    }
}

/** Whether a failed request means the sign no longer applies, rather than a failure that may pass. */
function isTerminal(status: number): boolean {
    return status === 403 || status === 404 || status === 409;
}
