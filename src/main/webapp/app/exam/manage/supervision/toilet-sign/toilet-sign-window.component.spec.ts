import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, RouterLink, convertToParamMap } from '@angular/router';
import { MockDirective, MockPipe } from 'ng-mocks';
import { BehaviorSubject, Observable, Subject, of, throwError } from 'rxjs';
import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { ToiletSignDisplayComponent } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-display.component';
import { ToiletSignWindowComponent } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-window.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamSupervisionApi } from 'app/openapi/api/exam-supervision-api';
import { ExamToiletSignApi } from 'app/openapi/api/exam-toilet-sign-api';
import type { ExamSupervisionContext } from 'app/openapi/model/exam-supervision-context';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { ExamToiletSignBoard } from 'app/openapi/model/exam-toilet-sign-board';
import type { ExamToiletSignGroup } from 'app/openapi/model/exam-toilet-sign-group';

/**
 * The strings the spec asserts on.
 *
 * The templates render through the translate pipe, so the spec replaces it with this small deterministic map instead
 * of relying on the real translation files. A key without an entry is returned unchanged, which keeps the structural
 * assertions independent of the copy.
 */
const TRANSLATIONS: Record<string, string> = {
    loading: 'Loading',
    'artemisApp.examSupervision.retry': 'Retry',
    'artemisApp.examSupervision.conflict': 'This exam does not belong to this course.',
    'artemisApp.examSupervision.projector.back': 'Back to projector views',
    'artemisApp.examSupervision.toiletSign.heading': 'Toilet',
    'artemisApp.examSupervision.toiletSign.syncedRooms': 'Synced rooms',
    'artemisApp.examSupervision.toiletSign.controls': 'Toilet sign controls',
    'artemisApp.examSupervision.toiletSign.occupancy': 'Toilet occupation',
    'artemisApp.examSupervision.toiletSign.statusFree': 'Free',
    'artemisApp.examSupervision.toiletSign.statusOccupied': 'Occupied',
    'artemisApp.examSupervision.toiletSign.statusClosed': 'Closed',
    'artemisApp.examSupervision.toiletSign.instructionFree': 'Raise your hand and wait for a supervisor',
    'artemisApp.examSupervision.toiletSign.instructionOccupied': 'Please wait until the sign shows FREE.',
    'artemisApp.examSupervision.toiletSign.instructionClosed': 'Toilet visits are no longer possible',
    'artemisApp.examSupervision.toiletSign.close': 'Close toilets',
    'artemisApp.examSupervision.toiletSign.reopen': 'Reopen toilets',
    'artemisApp.examSupervision.toiletSign.lockedByOther': '{{ room }} holds the lock',
    'artemisApp.examSupervision.toiletSign.loadError': 'The toilet sign could not be loaded.',
    'artemisApp.examSupervision.toiletSign.forbidden': 'You no longer have access. Ask an instructor.',
    'artemisApp.examSupervision.toiletSign.roomNotFound': 'This room is not part of the exam.',
    'artemisApp.examSupervision.toiletSign.invalidLink': 'This toilet-sign link is incomplete or invalid.',
    'artemisApp.examSupervision.toiletSign.offline': 'Connection lost. The sign stays as it is and will reload when the connection returns.',
    'artemisApp.examSupervision.toiletSign.error.lockedByOtherRoom': 'Another room holds the lock of the toilets. The sign was reloaded.',
    'artemisApp.examSupervision.toiletSign.error.toiletsClosed': 'The toilets are closed. The sign was reloaded.',
    'artemisApp.examSupervision.toiletSign.error.toiletSignsBusy': 'The toilet signs are being changed right now. Please try again.',
    'artemisApp.examSupervision.toiletSign.error.roomNotInExam': 'A synced room does not belong to this exam.',
    'artemisApp.examSupervision.toiletSign.error.generic': 'The change could not be saved. Please try again.',
};

/** Interpolates the fixture strings the way ngx-translate does, so the room sentence can be asserted as text. */
function translate(key: string, args?: object): string {
    const template = TRANSLATIONS[key];
    if (template === undefined) {
        return key;
    }
    const values = args as Record<string, unknown> | undefined;
    return template.replace(/{{ (\w+) }}/g, (match, name: string) => {
        const value = values?.[name];
        return value === undefined ? match : String(value);
    });
}

/** The rooms of the supervision context; 99 is deliberately absent so the numeric fallback stays possible. */
const ROOMS: ExamSupervisionRoom[] = [
    { id: 7, roomNumber: '5602.EG.001', name: 'Friedrich L. Bauer Hörsaal', building: '5602' },
    { id: 9, roomNumber: '5602.EG.002', name: 'Hans Fischer Hörsaal', building: '5602' },
    { id: 11, roomNumber: '0101.02.179', name: 'Wilhelm-Nusselt-Hörsaal', building: '0101' },
];

/** The context the supervision API returns; it is only used for the room labels. */
const CONTEXT: ExamSupervisionContext = { examId: 2, title: 'Exam', rooms: ROOMS };

/** Builds a group of the given status, typed as the generated model. */
function groupOf(status: ExamToiletSignGroup['status'], roomIds: number[] = [7, 9], lockHolderRoomId?: number): ExamToiletSignGroup {
    return { roomIds, status, lockHolderRoomId };
}

/** Builds a board with the given revision and groups, typed as the generated model. */
function boardOf(revision: number, groups: ExamToiletSignGroup[]): ExamToiletSignBoard {
    return { examId: 2, revision, groups };
}

/** The default board: rooms 7 and 9 free and room 11 free, all in server order. */
const FREE_BOARD = boardOf(5, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]);

/** The route and query values of one test; an explicit `undefined` leaves the parameter out of the map. */
interface RouteOptions {
    courseId?: string;
    examId?: string;
    roomId?: string;
}

/** The defaults of a valid projector URL. */
const DEFAULT_ROUTE: Required<RouteOptions> = { courseId: '1', examId: '2', roomId: '7' };

/** Converts the test values into the param map Angular would hand to the component, dropping absent values. */
function parameterMap(values: RouteOptions) {
    const present = Object.entries(values).filter((entry): entry is [string, string] => entry[1] !== undefined);
    return convertToParamMap(Object.fromEntries(present));
}

describe('ToiletSignWindowComponent', () => {
    let fixture: ComponentFixture<ToiletSignWindowComponent> | undefined;
    let connectionState: BehaviorSubject<ConnectionState>;
    let boardStream: Subject<ExamToiletSignBoard>;
    let toiletApi: { getToiletSigns: Mock; updateToiletSignStatus: Mock };
    let supervisionApi: { getSupervisionContext: Mock };
    let websocket: { connectionState: ReturnType<BehaviorSubject<ConnectionState>['asObservable']>; subscribe: Mock };
    /** Whether the topic subscription torn down with the window was unsubscribed. */
    let topicUnsubscribed: boolean;

    const query = (testId: string) => fixture!.debugElement.query(By.css(`[data-testid="${testId}"]`));
    const text = (testId: string) => query(testId)?.nativeElement.textContent.trim();

    const createComponent = async (options: RouteOptions = {}): Promise<ComponentFixture<ToiletSignWindowComponent>> => {
        const route = {
            snapshot: {
                paramMap: parameterMap({
                    courseId: 'courseId' in options ? options.courseId : DEFAULT_ROUTE.courseId,
                    examId: 'examId' in options ? options.examId : DEFAULT_ROUTE.examId,
                }),
                queryParamMap: parameterMap({ roomId: 'roomId' in options ? options.roomId : DEFAULT_ROUTE.roomId }),
            },
        } as unknown as ActivatedRoute;

        await TestBed.configureTestingModule({
            imports: [ToiletSignWindowComponent],
            providers: [
                { provide: ActivatedRoute, useValue: route },
                { provide: ExamToiletSignApi, useValue: toiletApi },
                { provide: ExamSupervisionApi, useValue: supervisionApi },
                { provide: WebsocketService, useValue: websocket },
            ],
        })
            .overrideComponent(ToiletSignWindowComponent, {
                remove: { imports: [RouterLink, ArtemisTranslatePipe] },
                add: { imports: [MockDirective(RouterLink), MockPipe(ArtemisTranslatePipe, translate)] },
            })
            .overrideComponent(ToiletSignDisplayComponent, {
                remove: { imports: [RouterLink, ArtemisTranslatePipe] },
                add: { imports: [MockDirective(RouterLink), MockPipe(ArtemisTranslatePipe, translate)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ToiletSignWindowComponent);
        fixture.detectChanges();
        return fixture;
    };

    beforeEach(() => {
        connectionState = new BehaviorSubject(new ConnectionState(false, false));
        boardStream = new Subject<ExamToiletSignBoard>();
        topicUnsubscribed = false;
        const topic$ = new Observable<ExamToiletSignBoard>((subscriber) => {
            const subscription = boardStream.subscribe(subscriber);
            return () => {
                topicUnsubscribed = true;
                subscription.unsubscribe();
            };
        });
        toiletApi = { getToiletSigns: vi.fn().mockReturnValue(of(FREE_BOARD)), updateToiletSignStatus: vi.fn().mockReturnValue(of(FREE_BOARD)) };
        supervisionApi = { getSupervisionContext: vi.fn().mockReturnValue(of(CONTEXT)) };
        websocket = { connectionState: connectionState.asObservable(), subscribe: vi.fn().mockReturnValue(topic$) };
    });

    afterEach(() => {
        fixture?.destroy();
        fixture = undefined;
        vi.restoreAllMocks();
    });

    it.each<[string, RouteOptions]>([
        ['a missing room id', { roomId: undefined }],
        ['an invalid course id', { courseId: 'abc' }],
        ['a zero exam id', { examId: '0' }],
        ['an invalid room id', { roomId: 'seven' }],
    ])('should render the invalid-link state for %s without a request', async (_name, options) => {
        await createComponent(options);

        expect(query('toilet-sign-error')).toBeTruthy();
        expect(text('toilet-sign-error')).toContain('This toilet-sign link is incomplete or invalid.');
        expect(query('toilet-sign-retry')).toBeNull();
        expect(query('toilet-sign-back')).toBeTruthy();
        expect(toiletApi.getToiletSigns).not.toHaveBeenCalled();
        expect(supervisionApi.getSupervisionContext).not.toHaveBeenCalled();
        expect(websocket.subscribe).not.toHaveBeenCalled();
    });

    it('should load the board and then the context, both silently, and subscribe to the exam topic once', async () => {
        await createComponent();

        expect(websocket.subscribe).toHaveBeenCalledTimes(1);
        expect(websocket.subscribe).toHaveBeenCalledWith('/topic/exam/2/supervision/toilet-signs');

        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(1);
        const [courseId, examId, options] = toiletApi.getToiletSigns.mock.calls[0];
        expect({ courseId, examId }).toEqual({ courseId: 1, examId: 2 });
        expect(options.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);

        expect(supervisionApi.getSupervisionContext).toHaveBeenCalledTimes(1);
        const [contextCourseId, contextExamId, contextOptions] = supervisionApi.getSupervisionContext.mock.calls[0];
        expect({ courseId: contextCourseId, examId: contextExamId }).toEqual({ courseId: 1, examId: 2 });
        expect(contextOptions.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);

        expect(toiletApi.getToiletSigns.mock.invocationCallOrder[0]).toBeLessThan(supervisionApi.getSupervisionContext.mock.invocationCallOrder[0]);
        expect(text('toilet-sign-word')).toBe('Free');
    });

    it('should render the room-not-found state when the board has no group for the own room', async () => {
        toiletApi.getToiletSigns.mockReturnValue(of(boardOf(5, [groupOf('FREE', [11])])));

        await createComponent();

        expect(text('toilet-sign-error')).toContain('This room is not part of the exam.');
        expect(supervisionApi.getSupervisionContext).not.toHaveBeenCalled();
    });

    it.each<[number, string]>([
        [403, 'You no longer have access. Ask an instructor.'],
        [404, 'This room is not part of the exam.'],
    ])('should render the %i state without a retry', async (status, message) => {
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));

        await createComponent();

        expect(text('toilet-sign-error')).toContain(message);
        expect(query('toilet-sign-retry')).toBeNull();
        expect(query('toilet-sign-back')).toBeTruthy();
    });

    it('should render the exam/course conflict without a retry', async () => {
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));

        await createComponent();

        expect(text('toilet-sign-error')).toContain('This exam does not belong to this course.');
        expect(query('toilet-sign-retry')).toBeNull();
        expect(query('toilet-sign-back')).toBeTruthy();
    });

    it('should offer a retry for a generic load failure', async () => {
        toiletApi.getToiletSigns.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValueOnce(of(FREE_BOARD));

        await createComponent();
        expect(text('toilet-sign-error')).toContain('The toilet sign could not be loaded.');
        const retry = query('toilet-sign-retry');
        expect(retry).toBeTruthy();

        retry.nativeElement.click();
        fixture!.detectChanges();

        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        expect(query('toilet-sign-error')).toBeNull();
        expect(text('toilet-sign-word')).toBe('Free');
    });

    it.each<[number, string]>([
        [403, 'You no longer have access. Ask an instructor.'],
        [404, 'This room is not part of the exam.'],
        [409, 'This exam does not belong to this course.'],
    ])('should render the %i state when the context load fails', async (status, message) => {
        supervisionApi.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));

        await createComponent();

        expect(text('toilet-sign-error')).toContain(message);
        expect(query('toilet-sign-retry')).toBeNull();
        expect(query('toilet-sign-back')).toBeTruthy();
    });

    it('should offer a retry when the context load fails generically', async () => {
        supervisionApi.getSupervisionContext.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValueOnce(of(CONTEXT));

        await createComponent();
        expect(text('toilet-sign-error')).toContain('The toilet sign could not be loaded.');
        const retry = query('toilet-sign-retry');
        expect(retry).toBeTruthy();

        retry.nativeElement.click();
        fixture!.detectChanges();

        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        expect(supervisionApi.getSupervisionContext).toHaveBeenCalledTimes(2);
        expect(query('toilet-sign-error')).toBeNull();
        expect(text('toilet-sign-word')).toBe('Free');
    });

    it('should leave a context-load 401 to the global interceptor without an inline state', async () => {
        supervisionApi.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401 })));

        await createComponent();

        expect(query('toilet-sign-error')).toBeNull();
        expect(query('toilet-sign-loading')).toBeTruthy();
    });

    it('should leave a 401 to the global interceptor without an inline state', async () => {
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401 })));

        await createComponent();

        expect(query('toilet-sign-error')).toBeNull();
        expect(query('toilet-sign-loading')).toBeTruthy();
    });

    it('should apply a higher-revision push and drop a lower one', async () => {
        await createComponent();
        expect(text('toilet-sign-word')).toBe('Free');

        boardStream.next(boardOf(6, [groupOf('OCCUPIED', [7, 9], 7), groupOf('FREE', [11])]));
        fixture!.detectChanges();
        expect(text('toilet-sign-word')).toBe('Occupied');

        boardStream.next(boardOf(4, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]));
        fixture!.detectChanges();
        expect(text('toilet-sign-word')).toBe('Occupied');
    });

    it('should take the board of a newer generation after a restarted server counts from zero again', async () => {
        await createComponent();
        boardStream.next(boardOf(6, [groupOf('OCCUPIED', [7, 9], 7), groupOf('FREE', [11])]));
        fixture!.detectChanges();
        expect(text('toilet-sign-word')).toBe('Occupied');

        toiletApi.getToiletSigns.mockReturnValue(of({ ...boardOf(0, [groupOf('FREE', [7]), groupOf('FREE', [9]), groupOf('FREE', [11])]), generation: 2 }));
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();
        expect(text('toilet-sign-word')).toBe('Free');

        boardStream.next({ ...boardOf(1, [groupOf('OCCUPIED', [7], 7), groupOf('FREE', [9]), groupOf('FREE', [11])]), generation: 2 });
        fixture!.detectChanges();
        expect(text('toilet-sign-word')).toBe('Occupied');
    });

    it('should take a pushed board of a newer generation while connected, as after an expiry', async () => {
        await createComponent();
        boardStream.next(boardOf(6, [groupOf('OCCUPIED', [7, 9], 7), groupOf('FREE', [11])]));
        fixture!.detectChanges();

        boardStream.next({ ...boardOf(1, [groupOf('CLOSED', [7]), groupOf('FREE', [9]), groupOf('FREE', [11])]), generation: 2 });
        fixture!.detectChanges();

        expect(text('toilet-sign-word')).toBe('Closed');
    });

    it('should refetch the board on a new connection without a shown outage', async () => {
        await createComponent();
        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(1);

        connectionState.next(new ConnectionState(true, false));
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(3);
        expect(query('toilet-sign-loading')).toBeNull();
    });

    it('should not refetch for the connection state that is current when the window opens', async () => {
        connectionState.next(new ConnectionState(true, true));

        await createComponent();

        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(1);
    });

    it('should keep a pushed board when the refetch of a reconnect answers with an older one', async () => {
        await createComponent();
        const reload = new Subject<ExamToiletSignBoard>();
        toiletApi.getToiletSigns.mockReturnValue(reload);
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));

        boardStream.next(boardOf(7, [groupOf('OCCUPIED', [7, 9], 9), groupOf('FREE', [11])]));
        reload.next(boardOf(6, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]));
        reload.complete();
        fixture!.detectChanges();

        expect(text('toilet-sign-word')).toBe('Occupied');
    });

    it('should show the room-not-found state when a pushed board no longer lists the room, and leave it when one does', async () => {
        await createComponent();

        boardStream.next(boardOf(6, [groupOf('FREE', [9]), groupOf('FREE', [11])]));
        fixture!.detectChanges();
        expect(query('toilet-sign-word')).toBeNull();
        expect(text('toilet-sign-error')).toContain('This room is not part of the exam.');

        boardStream.next(boardOf(7, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]));
        fixture!.detectChanges();
        expect(text('toilet-sign-word')).toBe('Free');
    });

    it('should load the room labels when a room missing from the first board comes back', async () => {
        toiletApi.getToiletSigns.mockReturnValue(of(boardOf(5, [groupOf('FREE', [11])])));
        await createComponent();
        expect(supervisionApi.getSupervisionContext).not.toHaveBeenCalled();

        boardStream.next(boardOf(6, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]));
        fixture!.detectChanges();

        expect(supervisionApi.getSupervisionContext).toHaveBeenCalledTimes(1);
        expect(text('toilet-sign-word')).toBe('Free');
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="toilet-sign-room-chip"]')).map((chip) => chip.nativeElement.textContent.trim())).toContain('5602.EG.002');
    });

    it('should keep the room-not-found state through a reconnect that answers with an older board', async () => {
        await createComponent();
        boardStream.next(boardOf(6, [groupOf('FREE', [9]), groupOf('FREE', [11])]));
        fixture!.detectChanges();
        const reload = new Subject<ExamToiletSignBoard>();
        toiletApi.getToiletSigns.mockReturnValue(reload);

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();
        expect(text('toilet-sign-error')).toContain('This room is not part of the exam.');

        reload.next(FREE_BOARD);
        reload.complete();
        fixture!.detectChanges();

        expect(text('toilet-sign-error')).toContain('This room is not part of the exam.');
    });

    it('should ignore the failure of a board request that a newer one replaced', async () => {
        const first = new Subject<ExamToiletSignBoard>();
        toiletApi.getToiletSigns.mockReturnValueOnce(first).mockReturnValue(of(FREE_BOARD));
        await createComponent();

        connectionState.next(new ConnectionState(true, false));
        fixture!.detectChanges();
        expect(text('toilet-sign-word')).toBe('Free');

        first.error(new HttpErrorResponse({ status: 503 }));
        fixture!.detectChanges();

        expect(query('toilet-sign-error')).toBeNull();
        expect(text('toilet-sign-word')).toBe('Free');
    });

    it('should keep the shown sign when the board reload after a reconnect fails with a server error', async () => {
        await createComponent();
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(query('toilet-sign-error')).toBeNull();
        expect(text('toilet-sign-word')).toBe('Free');
        expect(query('toilet-sign-stale')).toBeTruthy();
        expect(query('toilet-sign-occupied').nativeElement.disabled).toBe(true);

        toiletApi.getToiletSigns.mockReturnValue(of(boardOf(6, [groupOf('OCCUPIED', [7, 9], 9), groupOf('FREE', [11])])));
        query('toilet-sign-stale-retry').nativeElement.click();
        fixture!.detectChanges();

        expect(query('toilet-sign-stale')).toBeNull();
        expect(text('toilet-sign-word')).toBe('Occupied');
    });

    it('should mark the sign stale when the refetch after a rejected action fails, and keep the action message', async () => {
        await createComponent();
        toiletApi.updateToiletSignStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'lockedByOtherRoom' } })));
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

        query('toilet-sign-occupied').nativeElement.click();
        fixture!.detectChanges();

        expect(query('toilet-sign-action-error')).toBeTruthy();
        expect(query('toilet-sign-stale')).toBeTruthy();
        expect(query('toilet-sign-occupied').nativeElement.disabled).toBe(true);
    });

    it('should show the forbidden state when the refetch after a rejected action is refused', async () => {
        await createComponent();
        toiletApi.updateToiletSignStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'lockedByOtherRoom' } })));
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));

        query('toilet-sign-occupied').nativeElement.click();
        fixture!.detectChanges();

        expect(text('toilet-sign-error')).toContain('You no longer have access. Ask an instructor.');
    });

    it('should keep rejecting older boards after a refused refetch hid the sign', async () => {
        await createComponent();
        boardStream.next(boardOf(7, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]));
        toiletApi.updateToiletSignStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'lockedByOtherRoom' } })));
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
        query('toilet-sign-occupied').nativeElement.click();
        fixture!.detectChanges();
        expect(text('toilet-sign-error')).toContain('This room is not part of the exam.');

        boardStream.next(boardOf(6, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]));
        fixture!.detectChanges();

        expect(text('toilet-sign-error')).toContain('This room is not part of the exam.');
    });

    it('should leave the stale state when a pushed board arrives', async () => {
        await createComponent();
        toiletApi.getToiletSigns.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();
        expect(query('toilet-sign-stale')).toBeTruthy();

        boardStream.next(boardOf(6, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]));
        fixture!.detectChanges();

        expect(query('toilet-sign-stale')).toBeNull();
        expect(query('toilet-sign-occupied').nativeElement.disabled).toBe(false);
    });

    it('should show the sign once the labels that failed on the first load arrive with a later board', async () => {
        supervisionApi.getSupervisionContext.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValue(of(CONTEXT));
        await createComponent();
        expect(text('toilet-sign-error')).toContain('The toilet sign could not be loaded.');

        boardStream.next(boardOf(6, [groupOf('FREE', [7, 9]), groupOf('FREE', [11])]));
        fixture!.detectChanges();

        expect(query('toilet-sign-error')).toBeNull();
        expect(text('toilet-sign-word')).toBe('Free');
    });

    it('should keep the shown sign when only the label request after a reconnect fails, and load the labels with the next board', async () => {
        await createComponent();
        supervisionApi.getSupervisionContext.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();
        expect(query('toilet-sign-error')).toBeNull();
        expect(text('toilet-sign-word')).toBe('Free');

        boardStream.next(boardOf(6, [groupOf('OCCUPIED', [7, 9], 7), groupOf('FREE', [11])]));
        fixture!.detectChanges();

        expect(text('toilet-sign-word')).toBe('Occupied');
    });

    it('should keep the sign readable and disable the controls while offline, and refetch both loads on reconnect', async () => {
        await createComponent();

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();

        expect(text('toilet-sign-offline')).toBe('Connection lost. The sign stays as it is and will reload when the connection returns.');
        expect(query('toilet-sign-free').nativeElement.disabled).toBe(true);

        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        expect(supervisionApi.getSupervisionContext).toHaveBeenCalledTimes(2);
        expect(query('toilet-sign-offline')).toBeNull();
        expect(query('toilet-sign-free').nativeElement.disabled).toBe(false);
    });

    it('should request the chosen status and apply the returned board', async () => {
        const occupied = boardOf(6, [groupOf('OCCUPIED', [7, 9], 7), groupOf('FREE', [11])]);
        toiletApi.updateToiletSignStatus.mockReturnValue(of(occupied));
        await createComponent();

        query('toilet-sign-occupied').nativeElement.click();
        fixture!.detectChanges();

        const [courseId, examId, roomId, body, options] = toiletApi.updateToiletSignStatus.mock.calls[0];
        expect({ courseId, examId, roomId, body }).toEqual({ courseId: 1, examId: 2, roomId: 7, body: { status: 'OCCUPIED' } });
        expect(options.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(text('toilet-sign-word')).toBe('Occupied');
    });

    it('should show the mapped message and refetch the board when an action loses a race', async () => {
        toiletApi.updateToiletSignStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { errorKey: 'lockedByOtherRoom' } })));
        await createComponent();

        query('toilet-sign-occupied').nativeElement.click();
        fixture!.detectChanges();

        expect(text('toilet-sign-action-error')).toBe('Another room holds the lock of the toilets. The sign was reloaded.');
        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(2);
        expect(query('toilet-sign-free').nativeElement.disabled).toBe(false);
    });

    it('should show the forbidden state when an action is rejected for a lost right, without refetching', async () => {
        toiletApi.updateToiletSignStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
        await createComponent();

        query('toilet-sign-occupied').nativeElement.click();
        fixture!.detectChanges();

        expect(text('toilet-sign-error')).toContain('You no longer have access. Ask an instructor.');
        expect(query('toilet-sign-word')).toBeNull();
        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(1);
    });

    it('should leave an action 401 to the global interceptor without an inline state or a refetch', async () => {
        toiletApi.updateToiletSignStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401 })));
        await createComponent();

        query('toilet-sign-occupied').nativeElement.click();
        fixture!.detectChanges();

        expect(query('toilet-sign-error')).toBeNull();
        expect(query('toilet-sign-action-error')).toBeNull();
        expect(text('toilet-sign-word')).toBe('Free');
        expect(query('toilet-sign-free').nativeElement.disabled).toBe(false);
        expect(toiletApi.getToiletSigns).toHaveBeenCalledTimes(1);
    });

    it('should block a second action while the first is pending', async () => {
        const pendingStatus = new Subject<ExamToiletSignBoard>();
        toiletApi.updateToiletSignStatus.mockReturnValue(pendingStatus);
        await createComponent();

        query('toilet-sign-occupied').nativeElement.click();
        fixture!.detectChanges();
        query('toilet-sign-occupied').nativeElement.click();

        expect(toiletApi.updateToiletSignStatus).toHaveBeenCalledTimes(1);
        pendingStatus.complete();
    });

    it('should unsubscribe from the topic on destroy', async () => {
        await createComponent();
        expect(topicUnsubscribed).toBe(false);

        fixture!.destroy();
        fixture = undefined;

        expect(topicUnsubscribed).toBe(true);
    });
});
