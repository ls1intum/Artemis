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
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamSupervisionApi } from 'app/openapi/api/exam-supervision-api';
import type { ExamSupervisionContext } from 'app/openapi/model/exam-supervision-context';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';

/** A room with students and a second one the tests can switch to. */
const ROOM: ExamSupervisionRoom = { id: 7, roomNumber: 'MI HS 1', name: 'Main hall', building: 'MI', studentCount: 230 };
const OTHER_ROOM: ExamSupervisionRoom = { id: 9, roomNumber: 'MI HS 2', name: 'Second hall', building: 'MI', studentCount: 12 };
const STORAGE_KEY = 'examSupervision.room.4';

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
    let storage: StorageStub;
    let connectionState: BehaviorSubject<ConnectionState>;
    let navigationUtil: { routeInNewTab: Mock; routeInWindow: Mock };
    /** The route params the page reads; changed per test before the component is created. */
    let routeParams: Record<string, string>;

    const page = () => fixture!.debugElement.query(By.directive(ProjectorViewsComponent)).componentInstance as ProjectorViewsComponent;
    const select = () => fixture!.debugElement.query(By.directive(TumAetUiSelectComponent)).componentInstance as TumAetUiSelectComponent;
    const card = () => fixture!.debugElement.query(By.directive(SeatingPlanCardComponent))?.componentInstance as SeatingPlanCardComponent | undefined;
    const query = (testId: string) => fixture!.debugElement.query(By.css(`[data-testid="${testId}"]`));

    const createPage = (): void => {
        fixture = TestBed.createComponent(ProjectorViewsHostComponent);
        fixture.detectChanges();
    };

    beforeEach(async () => {
        routeParams = { courseId: '3', examId: '4' };
        api = { getSupervisionContext: vi.fn().mockReturnValue(of(contextOf([ROOM, OTHER_ROOM]))) };
        connectionState = new BehaviorSubject(new ConnectionState(false, false));
        navigationUtil = { routeInNewTab: vi.fn(), routeInWindow: vi.fn() };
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
                { provide: LocalStorageService, useValue: storage },
                { provide: WebsocketService, useValue: { connectionState: connectionState.asObservable() } },
                { provide: ArtemisNavigationUtilService, useValue: navigationUtil },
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
