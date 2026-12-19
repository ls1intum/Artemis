import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, inject } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TranslateService } from '@ngx-translate/core';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CourseTitleBarService } from 'app/course/shared/services/course-title-bar.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { ProjectorViewsComponent } from 'app/exam/manage/supervision/projector-views/projector-views.component';
import { SeatingPlanCardComponent } from 'app/exam/manage/supervision/projector-views/seating-plan-card/seating-plan-card.component';
import { ToiletSignCardComponent } from 'app/exam/manage/supervision/projector-views/toilet-sign-card/toilet-sign-card.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamSupervisionApi } from 'app/openapi/api/exam-supervision-api';
import { ExamToiletSignApi } from 'app/openapi/api/exam-toilet-sign-api';
import type { ExamSupervisionContext } from 'app/openapi/model/exam-supervision-context';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { ExamToiletSignBoard } from 'app/openapi/model/exam-toilet-sign-board';

/** A room with students and a second one the tests can switch to. */
const ROOM: ExamSupervisionRoom = { id: 7, roomNumber: 'MI HS 1', name: 'Main hall', building: 'MI', studentCount: 230 };
const OTHER_ROOM: ExamSupervisionRoom = { id: 9, roomNumber: 'MI HS 2', name: 'Second hall', building: 'MI', studentCount: 12 };
const STORAGE_KEY = 'examSupervision.room.4';
/** The free board of the contract fixture: rooms 7 and 9 share the toilets, room 11 is on its own. */
const FREE_BOARD: ExamToiletSignBoard = {
    examId: 4,
    revision: 5,
    groups: [
        { roomIds: [7, 9], status: 'FREE' },
        { roomIds: [11], status: 'FREE' },
    ],
};
/** The board after a sync change, one revision later. */
const SYNCED_BOARD: ExamToiletSignBoard = { ...FREE_BOARD, revision: 6, groups: [{ roomIds: [7, 9, 11], status: 'FREE' }] };

/** The page's protected action handlers, reachable in the spec to cover the guard the card cannot trigger. */
interface PageActions {
    syncRooms(roomIds: number[]): void;
    releaseLock(): void;
}

/** The host renders the title-bar actions template, which the page itself only declares. */
@Component({
    imports: [NgTemplateOutlet, ProjectorViewsComponent],
    template: `
        <jhi-projector-views />
        @if (courseTitleBarService.actionsTemplate(); as actionsTemplate) {
            <ng-container *ngTemplateOutlet="actionsTemplate" />
        }
    `,
})
class ProjectorViewsHostComponent {
    readonly courseTitleBarService = inject(CourseTitleBarService);
}

/** The context the API returns; the rooms keep the order the server delivered. */
function contextOf(rooms: ExamSupervisionRoom[]): ExamSupervisionContext {
    return { examId: 4, title: 'Exam', rooms };
}

/** A storage port stub that records every write instead of touching the browser storage. */
interface StorageStub {
    values: Map<string, unknown>;
    store: Mock;
    retrieve: Mock;
}

describe('ProjectorViewsComponent', () => {
    let fixture: ComponentFixture<ProjectorViewsHostComponent> | undefined;
    let api: { getSupervisionContext: Mock };
    let toiletApi: { getToiletSigns: Mock; updateSyncedRooms: Mock; releaseToiletSignLock: Mock };
    let boardStream: Subject<ExamToiletSignBoard>;
    let storage: StorageStub;
    let connectionState: BehaviorSubject<ConnectionState>;
    let websocket: { connectionState: ReturnType<BehaviorSubject<ConnectionState>['asObservable']>; subscribe: Mock };
    let navigationUtil: { routeInNewTab: Mock; routeInWindow: Mock };
    let alertService: { error: Mock };
    /** The route params the page reads; changed per test before the component is created. */
    let routeParams: Record<string, string>;

    const page = () => fixture!.debugElement.query(By.directive(ProjectorViewsComponent)).componentInstance as ProjectorViewsComponent;
    const actions = () => page() as unknown as PageActions;
    const select = () => fixture!.debugElement.query(By.directive(TumAetUiSelectComponent)).componentInstance as TumAetUiSelectComponent;
    const card = () => fixture!.debugElement.query(By.directive(SeatingPlanCardComponent))?.componentInstance as SeatingPlanCardComponent | undefined;
    const toiletCard = () => fixture!.debugElement.query(By.directive(ToiletSignCardComponent))?.componentInstance as ToiletSignCardComponent | undefined;
    const query = (testId: string) => fixture!.debugElement.query(By.css(`[data-testid="${testId}"]`));

    const createPage = (): void => {
        fixture = TestBed.createComponent(ProjectorViewsHostComponent);
        fixture.detectChanges();
    };

    beforeEach(async () => {
        routeParams = { courseId: '3', examId: '4' };
        api = { getSupervisionContext: vi.fn().mockReturnValue(of(contextOf([ROOM, OTHER_ROOM]))) };
        toiletApi = {
            getToiletSigns: vi.fn().mockReturnValue(of(FREE_BOARD)),
            updateSyncedRooms: vi.fn().mockReturnValue(of(SYNCED_BOARD)),
            releaseToiletSignLock: vi.fn().mockReturnValue(of(FREE_BOARD)),
        };
        boardStream = new Subject<ExamToiletSignBoard>();
        connectionState = new BehaviorSubject(new ConnectionState(false, false));
        websocket = { connectionState: connectionState.asObservable(), subscribe: vi.fn().mockReturnValue(boardStream.asObservable()) };
        navigationUtil = { routeInNewTab: vi.fn(), routeInWindow: vi.fn() };
        alertService = { error: vi.fn() };
        const values = new Map<string, unknown>();
        storage = {
            values,
            store: vi.fn((key: string, value: unknown) => values.set(key, value)),
            retrieve: vi.fn((key: string) => values.get(key)),
        };

        await TestBed.configureTestingModule({
            imports: [ProjectorViewsHostComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        snapshot: {
                            get paramMap() {
                                return convertToParamMap(routeParams);
                            },
                        },
                    },
                },
                { provide: ExamSupervisionApi, useValue: api },
                { provide: ExamToiletSignApi, useValue: toiletApi },
                { provide: LocalStorageService, useValue: storage },
                { provide: WebsocketService, useValue: websocket },
                { provide: ArtemisNavigationUtilService, useValue: navigationUtil },
                { provide: AlertService, useValue: alertService },
            ],
        }).compileComponents();
    });

    afterEach(() => {
        fixture?.destroy();
        fixture = undefined;
        vi.restoreAllMocks();
    });

    it('should load the context silently and select the first offered room', () => {
        createPage();

        expect(api.getSupervisionContext).toHaveBeenCalledTimes(1);
        const [courseId, examId, options] = api.getSupervisionContext.mock.calls[0];
        expect({ courseId, examId }).toEqual({ courseId: 3, examId: 4 });
        expect(options.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(page().selectedRoomId()).toBe(7);
        expect(page().loading()).toBe(false);
        expect(storage.values.get(STORAGE_KEY)).toBe(7);
        expect(card()!.room().id).toBe(7);
    });

    it('should keep the server order and compose the room labels', () => {
        createPage();

        expect(select().optionValue()).toBe('id');
        expect(select().options()).toEqual([
            { id: 7, label: 'MI HS 1 · Main hall' },
            { id: 9, label: 'MI HS 2 · Second hall' },
        ]);
    });

    it('should restore the remembered room of the exam', () => {
        storage.values.set(STORAGE_KEY, 9);

        createPage();

        expect(page().selectedRoomId()).toBe(9);
        expect(storage.values.get(STORAGE_KEY)).toBe(9);
    });

    it('should fall back to the first room when the remembered one is gone', () => {
        storage.values.set(STORAGE_KEY, 99);

        createPage();

        expect(page().selectedRoomId()).toBe(7);
        expect(storage.values.get(STORAGE_KEY)).toBe(7);
    });

    it('should persist a room change through the storage port', () => {
        createPage();

        select().selectionChange.emit(9);
        fixture!.detectChanges();

        expect(page().selectedRoomId()).toBe(9);
        expect(storage.values.get(STORAGE_KEY)).toBe(9);
        expect(card()!.room().id).toBe(9);
    });

    it('should show the empty state and clear the key when the exam offers no room', () => {
        api.getSupervisionContext.mockReturnValue(of(contextOf([])));

        createPage();

        expect(query('projector-views-no-rooms')).toBeTruthy();
        expect(card()).toBeUndefined();
        expect(storage.values.get(STORAGE_KEY)).toBeUndefined();
        expect(storage.store).toHaveBeenCalledWith(STORAGE_KEY, undefined);
    });

    it('should not render the room select when the exam offers no room', () => {
        api.getSupervisionContext.mockReturnValue(of(contextOf([])));

        createPage();

        // An empty select would open a panel without options ("No item available"); the empty state explains it.
        expect(fixture!.debugElement.query(By.directive(TumAetUiSelectComponent))).toBeNull();
    });

    it.each([
        [403, 'forbidden'],
        [404, 'notFound'],
        [409, 'conflict'],
    ])('should render the %i state without a retry', (status, expected) => {
        api.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));

        createPage();

        expect(query('projector-views-error')).toBeTruthy();
        expect(page().loadError()).toBe(expected);
        expect(query('projector-views-retry')).toBeNull();
        expect(card()).toBeUndefined();
    });

    it('should offer a retry only for a generic failure', () => {
        api.getSupervisionContext.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValueOnce(of(contextOf([ROOM])));

        createPage();
        expect(page().loadError()).toBe('generic');
        const retry = query('projector-views-retry');
        expect(retry).toBeTruthy();

        retry.nativeElement.click();
        fixture!.detectChanges();

        expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);
        expect(page().loadError()).toBeUndefined();
        expect(card()!.room().id).toBe(7);
    });

    it('should reject an invalid route id with the generic error and never request the context', () => {
        routeParams = { courseId: 'abc', examId: '4' };

        createPage();

        expect(api.getSupervisionContext).not.toHaveBeenCalled();
        expect(page().loading()).toBe(false);
        expect(page().loadError()).toBe('generic');
        expect(query('projector-views-error')).toBeTruthy();
        expect(query('projector-views-retry')).toBeNull();
    });

    it('should not offer a retry for a route id that a new attempt cannot fix', () => {
        routeParams = { courseId: '3', examId: '0' };

        createPage();

        expect(query('projector-views-error')).toBeTruthy();
        expect(query('projector-views-retry')).toBeNull();
        expect(api.getSupervisionContext).not.toHaveBeenCalled();
    });

    it('should leave the inline states untouched when the session expired', () => {
        api.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401 })));

        createPage();

        expect(page().loadError()).toBeUndefined();
        expect(page().context()).toBeUndefined();
        expect(query('projector-views-error')).toBeNull();
        expect(query('projector-views-retry')).toBeNull();
    });

    it('should ignore a room selection that is not a numeric id', () => {
        createPage();

        select().selectionChange.emit({ id: 9 });
        fixture!.detectChanges();

        expect(page().selectedRoomId()).toBe(7);
        expect(storage.store).not.toHaveBeenCalledWith(STORAGE_KEY, 9);
    });

    it('should disable the select while the context is loading', () => {
        const response = new Subject<ExamSupervisionContext>();
        api.getSupervisionContext.mockReturnValue(response.asObservable());

        createPage();
        expect(select().disabled()).toBe(true);

        response.next(contextOf([ROOM, OTHER_ROOM]));
        response.complete();
        fixture!.detectChanges();

        expect(select().disabled()).toBe(false);
        expect(page().selectedRoomId()).toBe(7);
    });

    it('should disable the open button while offline and keep the room readable', () => {
        createPage();

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();

        expect(page().disconnected()).toBe(true);
        expect(query('projector-views-offline')).toBeTruthy();
        expect(card()!.offline()).toBe(true);
        expect(query('seating-plan-open').nativeElement.disabled).toBe(true);
        expect(page().selectedRoomId()).toBe(7);
    });

    it('should keep the card and its choices on screen while the refetch after a reconnect runs', () => {
        createPage();
        card()!.identifier.set('REGISTRATION_NUMBER');
        const refetch = new Subject<ExamSupervisionContext>();
        api.getSupervisionContext.mockReturnValue(refetch);

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(query('projector-views-loading')).toBeNull();
        expect(card()!.identifier()).toBe('REGISTRATION_NUMBER');

        refetch.next(contextOf([ROOM, OTHER_ROOM]));
        fixture!.detectChanges();
        expect(card()!.identifier()).toBe('REGISTRATION_NUMBER');
    });

    it('should keep the card and its choices when the refetch after a reconnect fails with a server error', () => {
        createPage();
        card()!.identifier.set('REGISTRATION_NUMBER');
        api.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);
        expect(page().loadError()).toBeUndefined();
        expect(card()!.room().id).toBe(7);
        expect(card()!.identifier()).toBe('REGISTRATION_NUMBER');
    });

    it('should show the forbidden state when the refetch after a reconnect is refused', () => {
        createPage();
        api.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(page().loadError()).toBe('forbidden');
        expect(card()).toBeUndefined();
    });

    it('should refetch the context after a reconnect and keep the remembered room', () => {
        createPage();

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);
        expect(page().disconnected()).toBe(false);
        expect(page().selectedRoomId()).toBe(7);
    });

    it('should take the toilet-sign board of a newer generation after a restarted server counts from zero again', () => {
        createPage();
        boardStream.next(SYNCED_BOARD);
        expect(page().toiletBoard()).toEqual(SYNCED_BOARD);

        const restarted: ExamToiletSignBoard = { ...FREE_BOARD, generation: 2, revision: 0 };
        toiletApi.getToiletSigns.mockReturnValue(of(restarted));
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(page().toiletBoard()).toEqual(restarted);
    });

    it('should refetch only the toilet-sign board on a new connection without a shown outage', () => {
        createPage();

        connectionState.next(new ConnectionState(true, false));
        fixture!.detectChanges();

        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        expect(api.getSupervisionContext).toHaveBeenCalledTimes(1);
    });

    it('should keep a pushed board when the board refetch of a reconnect answers with an older one', () => {
        createPage();
        const reload = new Subject<ExamToiletSignBoard>();
        toiletApi.getToiletSigns.mockReturnValue(reload);
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));

        boardStream.next(SYNCED_BOARD);
        reload.next(FREE_BOARD);

        expect(page().toiletBoard()).toEqual(SYNCED_BOARD);
    });

    it('should keep a shown board beside a retry after a generic board failure and disable its actions', () => {
        createPage();
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(query('projector-views-toilet-stale')).toBeTruthy();
        expect(toiletCard()!.board()).toEqual(FREE_BOARD);
        expect(toiletCard()!.pending()).toBe(true);

        toiletApi.getToiletSigns.mockReturnValue(of(SYNCED_BOARD));
        query('projector-views-toilet-retry').nativeElement.click();
        fixture!.detectChanges();

        expect(query('projector-views-toilet-stale')).toBeNull();
        expect(toiletCard()!.pending()).toBe(false);
        expect(toiletCard()!.board()).toEqual(SYNCED_BOARD);
    });

    it('should keep a stale board disabled while its retry is still running', () => {
        createPage();
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();
        const retry = new Subject<ExamToiletSignBoard>();
        toiletApi.getToiletSigns.mockReturnValue(retry);

        query('projector-views-toilet-retry').nativeElement.click();
        fixture!.detectChanges();

        expect(query('projector-views-toilet-stale')).toBeTruthy();
        expect(toiletCard()!.pending()).toBe(true);

        retry.next(SYNCED_BOARD);
        fixture!.detectChanges();

        expect(query('projector-views-toilet-stale')).toBeNull();
        expect(toiletCard()!.pending()).toBe(false);
    });

    it('should ignore the failure of a board request that a newer one replaced', () => {
        const first = new Subject<ExamToiletSignBoard>();
        toiletApi.getToiletSigns.mockReturnValueOnce(first).mockReturnValue(of(SYNCED_BOARD));
        createPage();

        connectionState.next(new ConnectionState(true, false));
        fixture!.detectChanges();
        first.error(new HttpErrorResponse({ status: 503 }));
        fixture!.detectChanges();

        expect(page().toiletBoard()).toEqual(SYNCED_BOARD);
        expect(page().toiletLoadError()).toBeUndefined();
        expect(toiletCard()!.pending()).toBe(false);
    });

    it('should keep rejecting older boards after a refused board request dropped the board', () => {
        createPage();
        boardStream.next(SYNCED_BOARD);
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
        connectionState.next(new ConnectionState(true, true));
        expect(page().toiletBoard()).toBeUndefined();

        boardStream.next(FREE_BOARD);

        expect(page().toiletBoard()).toBeUndefined();
    });

    it('should drop a shown board when the board request is refused', () => {
        createPage();
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));

        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(page().toiletBoard()).toBeUndefined();
        expect(query('projector-views-toilet-error')).toBeTruthy();
        expect(query('projector-views-toilet-stale')).toBeNull();
    });

    it('should load the toilet-sign board silently beside the context and subscribe to the exam topic once', () => {
        createPage();

        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(1);
        const [courseId, examId, options] = toiletApi.getToiletSigns.mock.calls[0];
        expect({ courseId, examId }).toEqual({ courseId: 3, examId: 4 });
        expect(options.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(page().toiletBoard()).toEqual(FREE_BOARD);

        expect(websocket.subscribe).toHaveBeenCalledTimes(1);
        expect(websocket.subscribe).toHaveBeenCalledWith('/topic/exam/4/supervision/toilet-signs');
    });

    it('should render the toilet-sign card beside the seating-plan card for a selected room', () => {
        createPage();

        expect(card()!.room().id).toBe(7);
        const toilet = toiletCard()!;
        expect(toilet.room().id).toBe(7);
        expect(toilet.rooms()).toEqual([ROOM, OTHER_ROOM]);
        expect(toilet.board()).toEqual(FREE_BOARD);
        expect(toilet.offline()).toBe(false);
        expect(toilet.pending()).toBe(false);
    });

    it('should not render the toilet-sign card when the exam offers no room', () => {
        api.getSupervisionContext.mockReturnValue(of(contextOf([])));

        createPage();

        expect(card()).toBeUndefined();
        expect(toiletCard()).toBeUndefined();
    });

    it('should keep the seating card usable when the board load fails and retry only the board', () => {
        toiletApi.getToiletSigns.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValueOnce(of(FREE_BOARD));

        createPage();

        expect(page().loadError()).toBeUndefined();
        expect(card()!.room().id).toBe(7);
        expect(page().toiletBoard()).toBeUndefined();
        expect(page().toiletLoadError()).toBe('loadError');
        expect(query('projector-views-toilet-error')).toBeTruthy();
        expect(toiletCard()).toBeUndefined();

        query('projector-views-toilet-retry').nativeElement.click();
        fixture!.detectChanges();

        expect(api.getSupervisionContext).toHaveBeenCalledTimes(1);
        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        expect(page().toiletLoadError()).toBeUndefined();
        expect(page().toiletBoard()).toEqual(FREE_BOARD);
        expect(toiletCard()!.board()).toEqual(FREE_BOARD);
    });

    it('should leave the inline states untouched when the board request expires the session', () => {
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401 })));
        toiletApi.updateSyncedRooms.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401 })));

        createPage();
        actions().syncRooms([9]);
        fixture!.detectChanges();

        expect(page().toiletLoadError()).toBeUndefined();
        expect(alertService.error).not.toHaveBeenCalled();
        expect(query('projector-views-toilet-error')).toBeNull();
    });

    it.each([
        [403, 'forbidden'],
        [404, 'notFound'],
        [409, 'conflict'],
    ])('should explain a %i board failure without a retry', (status, expected) => {
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));

        createPage();

        expect(page().toiletLoadError()).toBe(expected);
        expect(query('projector-views-toilet-error')).toBeTruthy();
        expect(query('projector-views-toilet-retry')).toBeNull();
        expect(page().loadError()).toBeUndefined();
        expect(card()!.room().id).toBe(7);
    });

    it('should apply a newer topic board and drop an older one', () => {
        createPage();

        boardStream.next({ ...FREE_BOARD, revision: 7 });
        expect(page().toiletBoard()!.revision).toBe(7);

        boardStream.next({ ...FREE_BOARD, revision: 6, groups: [{ roomIds: [7], status: 'CLOSED' }] });
        expect(page().toiletBoard()!.revision).toBe(7);
        expect(page().toiletBoard()!.groups).toEqual(FREE_BOARD.groups);
    });

    it('should refetch the board with the context after a reconnect', () => {
        createPage();

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);
        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
    });

    it('should sync the selected room with the emitted ids and apply the returned board', () => {
        createPage();

        toiletCard()!.syncRooms.emit({ roomIds: [9, 11], generation: 0, revision: 5 });
        fixture!.detectChanges();

        expect(toiletApi.updateSyncedRooms).toHaveBeenCalledTimes(1);
        const [courseId, examId, roomId, payload, options] = toiletApi.updateSyncedRooms.mock.calls[0];
        expect({ courseId, examId, roomId }).toEqual({ courseId: 3, examId: 4, roomId: 7 });
        expect(payload).toEqual({ roomIds: [9, 11], generation: 0, revision: 5 });
        expect(options.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(page().toiletBoard()).toEqual(SYNCED_BOARD);
        expect(page().toiletPending()).toBe(false);
    });

    it('should send the board version the card emitted with the rooms, even when a newer board arrived since', () => {
        createPage();
        boardStream.next({ ...FREE_BOARD, generation: 2, revision: 8 });
        fixture!.detectChanges();

        toiletCard()!.syncRooms.emit({ roomIds: [11], generation: 0, revision: 5 });
        fixture!.detectChanges();

        expect(toiletApi.updateSyncedRooms.mock.calls[0][3]).toEqual({ roomIds: [11], generation: 0, revision: 5 });
    });

    it('should alert the board-changed message and refetch the board when another window changed the board first', () => {
        toiletApi.getToiletSigns.mockReturnValueOnce(of(FREE_BOARD)).mockReturnValueOnce(of(SYNCED_BOARD));
        toiletApi.updateSyncedRooms.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'boardChanged' } })));

        createPage();
        toiletCard()!.syncRooms.emit({ roomIds: [], generation: 0, revision: 5 });
        fixture!.detectChanges();

        expect(alertService.error).toHaveBeenCalledExactlyOnceWith('artemisApp.examSupervision.toiletSign.error.boardChanged');
        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        expect(page().toiletBoard()).toEqual(SYNCED_BOARD);
        expect(page().toiletPending()).toBe(false);
    });

    it('should alert the group-not-free message and refetch the board when a sync loses the race', () => {
        toiletApi.getToiletSigns
            .mockReturnValueOnce(of(FREE_BOARD))
            .mockReturnValueOnce(of({ ...SYNCED_BOARD, groups: [{ roomIds: [7, 9], status: 'OCCUPIED', lockHolderRoomId: 9 }] }));
        toiletApi.updateSyncedRooms.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'groupNotFree' } })));

        createPage();
        toiletCard()!.syncRooms.emit({ roomIds: [11], generation: 0, revision: 5 });
        fixture!.detectChanges();

        expect(alertService.error).toHaveBeenCalledExactlyOnceWith('artemisApp.examSupervision.toiletSign.error.groupNotFree');
        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        expect(query('toilet-sign-action-error')).toBeNull();
        expect(page().toiletBoard()!.groups[0].status).toBe('OCCUPIED');
        expect(page().toiletPending()).toBe(false);
    });

    it('should release the lock of the selected room and clear pending', () => {
        createPage();

        toiletCard()!.releaseLock.emit();
        fixture!.detectChanges();

        expect(toiletApi.releaseToiletSignLock).toHaveBeenCalledTimes(1);
        const [courseId, examId, roomId, options] = toiletApi.releaseToiletSignLock.mock.calls[0];
        expect({ courseId, examId, roomId }).toEqual({ courseId: 3, examId: 4, roomId: 7 });
        expect(options.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(page().toiletPending()).toBe(false);
    });

    it('should keep a running action pending until its answer and ignore a second one meanwhile', () => {
        const response = new Subject<ExamToiletSignBoard>();
        toiletApi.updateSyncedRooms.mockReturnValue(response.asObservable());

        createPage();
        toiletCard()!.syncRooms.emit({ roomIds: [9], generation: 0, revision: 5 });
        fixture!.detectChanges();
        expect(page().toiletPending()).toBe(true);

        toiletCard()!.syncRooms.emit({ roomIds: [11], generation: 0, revision: 5 });
        actions().releaseLock();
        expect(toiletApi.updateSyncedRooms).toHaveBeenCalledTimes(1);
        expect(toiletApi.releaseToiletSignLock).not.toHaveBeenCalled();

        response.next(SYNCED_BOARD);
        response.complete();
        fixture!.detectChanges();

        expect(page().toiletPending()).toBe(false);
        expect(page().toiletBoard()).toEqual(SYNCED_BOARD);
    });

    it('should not run a toilet-sign action without a selected room', () => {
        api.getSupervisionContext.mockReturnValue(of(contextOf([])));

        createPage();
        actions().syncRooms([9]);
        actions().releaseLock();
        fixture!.detectChanges();

        expect(toiletApi.updateSyncedRooms).not.toHaveBeenCalled();
        expect(toiletApi.releaseToiletSignLock).not.toHaveBeenCalled();
        expect(page().toiletPending()).toBe(false);
    });

    describe('background refresh', () => {
        let visibilityState: DocumentVisibilityState;

        beforeEach(() => {
            visibilityState = 'visible';
            Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => visibilityState });
            vi.useFakeTimers();
        });

        afterEach(() => {
            vi.useRealTimers();
        });

        it('should show changed student counts after 15 seconds without the loading state or a new room choice', async () => {
            createPage();
            card()!.identifier.set('REGISTRATION_NUMBER');
            api.getSupervisionContext.mockReturnValue(of(contextOf([{ ...ROOM, studentCount: 231 }, OTHER_ROOM])));

            await vi.advanceTimersByTimeAsync(14_999);
            expect(api.getSupervisionContext).toHaveBeenCalledTimes(1);

            await vi.advanceTimersByTimeAsync(1);
            fixture!.detectChanges();

            expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);
            expect(card()!.room().studentCount).toBe(231);
            expect(card()!.identifier()).toBe('REGISTRATION_NUMBER');
            expect(page().selectedRoomId()).toBe(7);
            expect(query('projector-views-loading')).toBeNull();
        });

        it('should reload the toilet-sign board when the rooms of the exam change, and not for new counts only', async () => {
            createPage();
            api.getSupervisionContext.mockReturnValue(of(contextOf([{ ...ROOM, studentCount: 231 }, OTHER_ROOM])));
            await vi.advanceTimersByTimeAsync(15_000);
            expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(1);

            api.getSupervisionContext.mockReturnValue(of(contextOf([ROOM])));
            await vi.advanceTimersByTimeAsync(15_000);

            expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        });

        it('should keep the context instance when nothing changed', async () => {
            createPage();
            const shown = page().context();

            await vi.advanceTimersByTimeAsync(15_000);

            expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);
            expect(page().context()).toBe(shown);
        });

        it('should fall back to an offered room when the selected one left the exam', async () => {
            createPage();
            api.getSupervisionContext.mockReturnValue(of(contextOf([OTHER_ROOM])));

            await vi.advanceTimersByTimeAsync(15_000);
            fixture!.detectChanges();

            expect(page().selectedRoomId()).toBe(9);
            expect(card()!.room().id).toBe(9);
        });

        it('should keep the shown rooms when a refresh fails', async () => {
            createPage();
            api.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

            await vi.advanceTimersByTimeAsync(15_000);
            fixture!.detectChanges();

            expect(page().loadError()).toBeUndefined();
            expect(card()!.room().id).toBe(7);
        });

        it('should replace the rooms with the forbidden state when a refresh is refused', async () => {
            createPage();
            api.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));

            await vi.advanceTimersByTimeAsync(15_000);
            fixture!.detectChanges();

            expect(page().loadError()).toBe('forbidden');
            expect(page().context()).toBeUndefined();
            expect(card()).toBeUndefined();
            expect(query('projector-views-error')).toBeTruthy();
        });

        it('should not refresh while hidden or while a refresh is running', async () => {
            createPage();
            visibilityState = 'hidden';
            await vi.advanceTimersByTimeAsync(30_000);
            expect(api.getSupervisionContext).toHaveBeenCalledTimes(1);

            visibilityState = 'visible';
            api.getSupervisionContext.mockReturnValue(new Subject<ExamSupervisionContext>());
            await vi.advanceTimersByTimeAsync(45_000);
            expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);
        });

        it('should keep refreshing while offline so a refused access still shows', async () => {
            createPage();
            connectionState.next(new ConnectionState(false, true));
            api.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));

            await vi.advanceTimersByTimeAsync(15_000);
            fixture!.detectChanges();

            expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);
            expect(page().loadError()).toBe('forbidden');
        });

        it('should ignore a refresh answer that arrives after the refetch of a reconnect', async () => {
            createPage();
            const refresh = new Subject<ExamSupervisionContext>();
            api.getSupervisionContext.mockReturnValue(refresh);
            await vi.advanceTimersByTimeAsync(15_000);
            expect(api.getSupervisionContext).toHaveBeenCalledTimes(2);

            api.getSupervisionContext.mockReturnValue(of(contextOf([{ ...ROOM, studentCount: 240 }, OTHER_ROOM])));
            connectionState.next(new ConnectionState(false, true));
            connectionState.next(new ConnectionState(true, true));
            refresh.next(contextOf([OTHER_ROOM]));
            fixture!.detectChanges();

            expect(page().selectedRoomId()).toBe(7);
            expect(card()!.room().studentCount).toBe(240);
        });

        it('should stop refreshing when the page is left', async () => {
            createPage();
            fixture!.destroy();
            fixture = undefined;

            await vi.advanceTimersByTimeAsync(60_000);

            expect(api.getSupervisionContext).toHaveBeenCalledTimes(1);
        });
    });
});
