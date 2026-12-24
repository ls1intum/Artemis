import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { Observable, Subject, firstValueFrom } from 'rxjs';
import { ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { ExamLiveEvent, ExamLiveEventType, ExamParticipationLiveEventsService, WorkingTimeUpdateEvent } from 'app/exam/overview/services/exam-participation-live-events.service';
import dayjs from 'dayjs/esm';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { provideHttpClient } from '@angular/common/http';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
describe('ExamParticipationLiveEventsService', () => {
    let service: ExamParticipationLiveEventsService;
    let httpMock: HttpTestingController;
    let mockWebsocketService: MockWebsocketService;
    let mockExamParticipationService: ExamParticipationService;
    let mockLocalStorageService: LocalStorageService;
    let currentlyLoadedStudentExamSubject: Subject<any>;

    beforeEach(() => {
        currentlyLoadedStudentExamSubject = new Subject<any>();
        mockExamParticipationService = {
            currentlyLoadedStudentExam: currentlyLoadedStudentExamSubject,
        } as unknown as ExamParticipationService;

        mockLocalStorageService = {
            store: vi.fn(),
            retrieve: vi.fn(),
        } as unknown as LocalStorageService;

        mockWebsocketService = new MockWebsocketService();

        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: WebsocketService, useValue: mockWebsocketService },
                { provide: ExamParticipationService, useValue: mockExamParticipationService },
                { provide: LocalStorageService, useValue: mockLocalStorageService },
            ],
        });

        service = TestBed.inject(ExamParticipationLiveEventsService);
        httpMock = TestBed.inject(HttpTestingController);
        // @ts-ignore
        mockWebsocketService = TestBed.inject(WebsocketService) as MockWebsocketService;

        service['studentExamId'] = 1;
        service['examId'] = 1;
        service['courseId'] = 1;
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    // Every successful connection backfills events, including a first connection that
    // becomes ready after the initial REST snapshot. Disconnections do not fetch.
    it.each([
        [true, true],
        [true, false],
        [false, true],
        [false, false],
    ])(
        'should correctly react to websocket connection state and refetch events for connected=%s, wasEverConnectedBefore=%s',
        async (connected: boolean, wasEverConnectedBefore: boolean) => {
            // @ts-ignore
            const fetchPreviousExamEventsSpy = vi.spyOn(service, 'fetchPreviousExamEvents');

            // Simulate the connection state change (e.g., network drop then recovery)
            mockWebsocketService.setConnectionState(new ConnectionState(connected, wasEverConnectedBefore));

            const mockEvents: ExamLiveEvent[] = [
                {
                    id: 1,
                    createdDate: dayjs(),
                    eventType: ExamLiveEventType.EXAM_WIDE_ANNOUNCEMENT,
                },
            ];

            // The reconnection fetch happens synchronously (no setTimeout delay)
            await new Promise((resolve) => setTimeout(resolve, 0));

            if (connected) {
                // Both first connections and reconnections backfill the disconnected interval.
                expect(fetchPreviousExamEventsSpy).toHaveBeenCalledOnce();
                const req = httpMock.expectOne({ method: 'GET', url: `/api/exam/courses/1/exams/1/student-exams/live-events?studentExamId=1` });
                req.flush(mockEvents);
                expect(service['events']).toEqual(mockEvents);
                expect(service['allEventsSubject'].getValue()).toEqual(mockEvents);
            } else {
                // Disconnections do not trigger a fetch.
                expect(fetchPreviousExamEventsSpy).not.toHaveBeenCalled();
            }
        },
    );

    it('backfills working time updates persisted after the initial snapshot when the first websocket connection is late', async () => {
        vi.useFakeTimers();
        try {
            mockWebsocketService.setConnectionState(new ConnectionState(false, false));
            currentlyLoadedStudentExamSubject.next({ id: 42, started: true, workingTime: 107, exam: { id: 24, startDate: dayjs(), course: { id: 12 } } });
            const systemEvents: ExamLiveEvent[] = [];
            const userEvents: ExamLiveEvent[] = [];
            service.observeNewEventsAsSystem().subscribe((event) => systemEvents.push(event));
            service.observeNewEventsAsUser([], dayjs()).subscribe((event) => userEvents.push(event));

            // The initial snapshot completes while STOMP is still connecting.
            await vi.advanceTimersByTimeAsync(2000);
            const liveEventsURL = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';
            httpMock.expectOne({ method: 'GET', url: liveEventsURL }).flush([]);

            // An instructor changes working time after that snapshot, before the first
            // successful subscription. There is no WebSocket delivery to replay locally.
            await vi.advanceTimersByTimeAsync(1000);
            const persistedEvent = {
                id: 99,
                eventType: ExamLiveEventType.WORKING_TIME_UPDATE,
                createdDate: dayjs().toISOString(),
                oldWorkingTime: 7260,
                newWorkingTime: 107,
                courseWide: true,
            };
            expect(systemEvents).toEqual([]);
            expect(userEvents).toEqual([]);

            mockWebsocketService.setConnectionState(new ConnectionState(true, false));
            httpMock.expectOne({ method: 'GET', url: liveEventsURL }).flush([persistedEvent]);

            expect(systemEvents.map((event) => (event as WorkingTimeUpdateEvent).newWorkingTime)).toEqual([107]);
            expect(userEvents.map((event) => event.id)).toEqual([99]);

            // A duplicate delivery after subscribing must not update the timer or show
            // the dialog a second time.
            mockWebsocketService.emit('/topic/exam-participation/exam/24/events', persistedEvent);
            expect(systemEvents.map((event) => event.id)).toEqual([99]);
            expect(userEvents.map((event) => event.id)).toEqual([99]);
        } finally {
            service.reset();
            vi.useRealTimers();
        }
    });

    it('does not send an extra request for a connection that opens before the delayed initial fetch', async () => {
        vi.useFakeTimers();
        try {
            mockWebsocketService.setConnectionState(new ConnectionState(false, false));
            currentlyLoadedStudentExamSubject.next({ id: 42, exam: { id: 24, course: { id: 12 } } });
            const liveEventsURL = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';

            // The connection opens while the delayed fetch is pending, which runs after the subscriptions exist.
            await vi.advanceTimersByTimeAsync(500);
            mockWebsocketService.setConnectionState(new ConnectionState(true, false));
            httpMock.expectNone({ method: 'GET', url: liveEventsURL });

            await vi.advanceTimersByTimeAsync(1500);
            httpMock.expectOne({ method: 'GET', url: liveEventsURL }).flush([]);

            // After the delayed fetch ran, a later reconnection backfills immediately again.
            mockWebsocketService.setConnectionState(new ConnectionState(true, true));
            httpMock.expectOne({ method: 'GET', url: liveEventsURL }).flush([]);
        } finally {
            service.reset();
            vi.useRealTimers();
        }
    });

    it('backfills again for a connection that opens while the delayed initial fetch is still in flight', async () => {
        vi.useFakeTimers();
        try {
            mockWebsocketService.setConnectionState(new ConnectionState(false, false));
            currentlyLoadedStudentExamSubject.next({ id: 42, exam: { id: 24, course: { id: 12 } } });
            const liveEventsURL = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';

            await vi.advanceTimersByTimeAsync(2000);
            const initialRequest = httpMock.expectOne({ method: 'GET', url: liveEventsURL });

            // The first request was served before the subscriptions existed, so an event persisted after it was
            // handled can only be recovered by a request that starts after the connection. It must not be skipped.
            mockWebsocketService.setConnectionState(new ConnectionState(true, false));
            const connectionRequest = httpMock.expectOne({ method: 'GET', url: liveEventsURL });
            initialRequest.flush([]);
            connectionRequest.flush([]);
        } finally {
            service.reset();
            vi.useRealTimers();
        }
    });

    // Verifies the two-phase initialization when a new student exam loads:
    //   Phase 1 (immediate): WebSocket subscription is set up so no real-time events are missed
    //   Phase 2 (after 2s): REST fetch backfills any events created before the subscription
    // Previously both phases were delayed by 5 seconds, creating a window for event loss.
    it('should not fetch events on a websocket reconnect after the service was reset', () => {
        // @ts-ignore
        const fetchPreviousExamEventsSpy = vi.spyOn(service, 'fetchPreviousExamEvents');
        const emittedEvents: ExamLiveEvent[][] = [];
        service.observeAllEvents([]).subscribe((events) => emittedEvents.push(events));

        service.reset();
        mockWebsocketService.setConnectionState(new ConnectionState(true, true));

        expect(fetchPreviousExamEventsSpy).not.toHaveBeenCalled();
        httpMock.expectNone({ method: 'GET' });
        expect(emittedEvents.at(-1)).toEqual([]);
    });

    it('should subscribe to websocket immediately and fetch events after delay on student exam change', async () => {
        // @ts-ignore
        const unsubscribeFromExamLiveEventsSpy = vi.spyOn(service, 'unsubscribeFromExamLiveEvents');
        const unsubscribeSpy = vi.fn();
        const websocketStreamSubject = new Subject<any>();
        const websocketSubscribeSpy = vi.spyOn(mockWebsocketService, 'subscribe').mockReturnValue(
            new Observable((observer) => {
                const innerSub = websocketStreamSubject.subscribe(observer);
                return () => {
                    unsubscribeSpy();
                    innerSub.unsubscribe();
                };
            }),
        );

        // @ts-ignore: accessing private method for testing
        const fetchPreviousExamEventsSpy = vi.spyOn(service, 'fetchPreviousExamEvents').mockReturnValue(undefined);

        // @ts-ignore: accessing private method for testing
        const replayEventsSpy = vi.spyOn(service, 'replayEvents');

        // Mock localStorage to return acknowledgement data for student exam 2
        const retrieveSpy = vi.spyOn(mockLocalStorageService, 'retrieve').mockReturnValue(
            JSON.stringify({
                2: {
                    lastChange: 1,
                    acknowledgedEvents: {
                        1: {
                            user: 1,
                            system: 1,
                        },
                    },
                },
            }),
        );

        // Set up existing subscriptions that should be cleaned up when a new student exam loads
        service['currentWebsocketReceiveSubscriptions'] = [{ unsubscribe: vi.fn() } as any, { unsubscribe: vi.fn() } as any];
        service['currentWebsocketChannels'] = ['123', '456'];

        // Emit a new student exam — this triggers the full initialization flow
        currentlyLoadedStudentExamSubject.next({ id: 2, exam: { id: 2, course: { id: 2 } } });

        // Verify state was reset: events array cleared and old subscriptions torn down
        expect(service['events']).toEqual([]);
        expect(unsubscribeFromExamLiveEventsSpy).toHaveBeenCalledOnce();

        // Verify the service captured the new student exam's identifiers
        expect(service['studentExamId']).toBe(2);
        expect(service['examId']).toBe(2);
        expect(service['courseId']).toBe(2);

        // Verify acknowledgement status was loaded from localStorage
        // (called 2x total: once in constructor for clearOldAcknowledgement, once for the new student exam)
        expect(retrieveSpy).toHaveBeenCalledTimes(2);
        expect(service['lastAcknowledgedEventStatus']).toEqual({
            lastChange: 1,
            acknowledgedEvents: {
                1: {
                    user: 1,
                    system: 1,
                },
            },
        });

        // CRITICAL ASSERTION: WebSocket subscription should happen IMMEDIATELY (not after a delay)
        // This is the fix for issues #12423/#12428/#12435 — previously this was delayed by 5s
        expect(websocketSubscribeSpy).toHaveBeenCalledTimes(2); // one per topic (student-specific + exam-wide)
        expect(service['currentWebsocketReceiveSubscriptions']).toHaveLength(2);
        expect(service['currentWebsocketChannels']).toHaveLength(2);

        // The historical REST fetch should NOT have fired yet — it uses a 2s delay
        // to spread server load when many students start the exam simultaneously
        expect(fetchPreviousExamEventsSpy).not.toHaveBeenCalled();

        // After 2 seconds, the historical fetch fires to backfill events
        await new Promise((resolve) => setTimeout(resolve, 2000));
        expect(fetchPreviousExamEventsSpy).toHaveBeenCalledOnce();

        // Simulate a WebSocket event arriving after subscription is active
        const mockEvent: any = {
            id: 123,
            eventType: ExamLiveEventType.EXAM_WIDE_ANNOUNCEMENT,
            text: 'Test',
            createdDate: '2021-08-02T12:00:00.000Z',
        };

        websocketStreamSubject.next(mockEvent);

        // The event should be in the in-memory store
        expect(service['events']).toEqual([mockEvent]);

        // Verify the event is delivered through all three observer channels
        const userEvents = firstValueFrom(service.observeNewEventsAsUser([], dayjs()));
        const systemEvents = firstValueFrom(service.observeNewEventsAsSystem());
        const allEvents = firstValueFrom(service.observeAllEvents());

        // Flush microtask-deferred replayEvents() in observeNewEventsAs*
        await new Promise((resolve) => setTimeout(resolve, 0));
        await expect(userEvents).resolves.toEqual(mockEvent);
        await expect(systemEvents).resolves.toEqual(mockEvent);
        await expect(allEvents).resolves.toEqual([mockEvent]);

        // replayEvents was called 2x: once each by observeNewEventsAsUser and observeNewEventsAsSystem
        expect(replayEventsSpy).toHaveBeenCalledTimes(2);
    });

    // Regression test: previously fetchPreviousExamEvents() overwrote the entire events array
    // with the HTTP response (this.events = fetchedEvents), which silently discarded any events
    // that had already arrived via WebSocket. This caused intermittent event loss: if an instructor
    // sent an announcement and it arrived via WebSocket before the REST fetch completed, the fetch
    // response would erase it. This test verifies that events from both sources are merged.
    it('should merge fetched events with existing websocket events instead of overwriting', async () => {
        const websocketStreamSubject = new Subject<any>();
        vi.spyOn(mockWebsocketService, 'subscribe').mockReturnValue(websocketStreamSubject.asObservable());

        // Loading a new student exam triggers: immediate WS subscription + 2s delayed REST fetch
        currentlyLoadedStudentExamSubject.next({ id: 3, exam: { id: 3, course: { id: 3 } } });

        // A WebSocket event arrives immediately (before the 2s REST fetch fires).
        // This simulates an instructor sending a working time update right as the student loads.
        const wsEvent: any = {
            id: 42,
            eventType: ExamLiveEventType.WORKING_TIME_UPDATE,
            createdDate: '2021-08-02T12:00:00.000Z',
            oldWorkingTime: 3600,
            newWorkingTime: 7200,
            courseWide: true,
        };
        websocketStreamSubject.next(wsEvent);
        expect(service['events']).toHaveLength(1);
        expect(service['events'][0].id).toBe(42);

        // After 2 seconds, the REST fetch fires
        await new Promise((resolve) => setTimeout(resolve, 2000));
        const req = httpMock.expectOne({ method: 'GET', url: `/api/exam/courses/3/exams/3/student-exams/live-events?studentExamId=3` });

        // The server returns the same event (42) that we already got via WebSocket,
        // plus an older event (10) from before our subscription was active
        const fetchedEvents = [
            { id: 10, createdDate: '2021-08-02T11:00:00.000Z', eventType: ExamLiveEventType.EXAM_WIDE_ANNOUNCEMENT, text: 'Older event' },
            { id: 42, createdDate: '2021-08-02T12:00:00.000Z', eventType: ExamLiveEventType.WORKING_TIME_UPDATE },
        ];
        req.flush(fetchedEvents);

        // Both events must be present. Event 42 (from WebSocket) was preserved,
        // and event 10 (only in REST response) was merged in. No overwrite happened.
        expect(service['events']).toHaveLength(2);
        const eventIds = service['events'].map((e: any) => e.id);
        expect(eventIds).toContain(42);
        expect(eventIds).toContain(10);
    });

    it('converts the dates of fetched events and skips events of an unknown type', async () => {
        vi.spyOn(mockWebsocketService, 'subscribe').mockReturnValue(new Subject<any>().asObservable());
        currentlyLoadedStudentExamSubject.next({ id: 5, exam: { id: 5, course: { id: 5 } } });
        await new Promise((resolve) => setTimeout(resolve, 2000));
        const req = httpMock.expectOne({ method: 'GET', url: '/api/exam/courses/5/exams/5/student-exams/live-events?studentExamId=5' });
        req.flush([
            {
                id: 1,
                createdDate: '2021-08-02T12:00:00.000Z',
                eventType: ExamLiveEventType.WORKING_TIME_UPDATE,
                oldWorkingTime: 60,
                newWorkingTime: 120,
                courseWide: false,
                newStartDate: '2021-08-02T13:00:00.000Z',
            },
            { id: 2, createdDate: '2021-08-02T11:00:00.000Z', eventType: ExamLiveEventType.EXAM_WIDE_ANNOUNCEMENT, text: 'Hello' },
            { id: 3, createdDate: '2021-08-02T10:00:00.000Z', eventType: 'somethingNew' },
        ]);

        const events = service['events'];
        expect(events.map((event) => event.id)).toEqual([1, 2]);
        expect(dayjs.isDayjs(events[0].createdDate)).toBe(true);
        const workingTimeEvent = events[0] as WorkingTimeUpdateEvent;
        expect(workingTimeEvent.newStartDate?.toISOString()).toBe('2021-08-02T13:00:00.000Z');
        expect(workingTimeEvent.newEndDate).toBeUndefined();
        expect(workingTimeEvent).toMatchObject({ oldWorkingTime: 60, newWorkingTime: 120, courseWide: false });
        expect(events[1]).toMatchObject({ text: 'Hello' });
    });

    // Regression test for the race condition where a WebSocket event arrives while an HTTP
    // request is in flight. The HTTP response does NOT contain the WS event (it was created
    // after the server processed the GET request). Previously, the HTTP response would overwrite
    // this.events, erasing the WS event. With the merge fix, both events are retained.
    it('should not lose websocket events when fetch response arrives later', async () => {
        const websocketStreamSubject = new Subject<any>();
        vi.spyOn(mockWebsocketService, 'subscribe').mockReturnValue(websocketStreamSubject.asObservable());

        currentlyLoadedStudentExamSubject.next({ id: 4, exam: { id: 4, course: { id: 4 } } });

        // Advance to trigger the delayed REST fetch
        await new Promise((resolve) => setTimeout(resolve, 2000));
        const req = httpMock.expectOne({ method: 'GET', url: `/api/exam/courses/4/exams/4/student-exams/live-events?studentExamId=4` });

        // While the HTTP request is in flight (sent but response not yet received),
        // a new announcement arrives via WebSocket. This is the critical race condition.
        const wsEvent: any = {
            id: 99,
            eventType: ExamLiveEventType.EXAM_WIDE_ANNOUNCEMENT,
            text: 'Late-breaking announcement',
            createdDate: '2021-08-02T13:00:00.000Z',
        };
        websocketStreamSubject.next(wsEvent);
        expect(service['events']).toHaveLength(1);

        // Now the HTTP response arrives. It does NOT contain event 99 because the server
        // processed the GET request before the announcement was created. It only has event 5.
        req.flush([{ id: 5, createdDate: '2021-08-02T10:00:00.000Z', eventType: ExamLiveEventType.EXAM_WIDE_ANNOUNCEMENT, text: 'Old event' }]);

        // Both events must be present: event 99 from WebSocket and event 5 from REST.
        // Previously, the REST response would have overwritten events, losing event 99.
        expect(service['events']).toHaveLength(2);
        const eventIds = service['events'].map((e: any) => e.id);
        expect(eventIds).toContain(99);
        expect(eventIds).toContain(5);
    });

    // Regression test for issue #13071: a WORKING_TIME_UPDATE event carries the exam's new start and end
    // dates as ISO strings over the wire. They must be converted to dayjs objects so the pre-start countdown
    // and the start-based content visibility can recompute from real dates rather than strings.
    it('should convert the start and end dates of a working time update event to dayjs (issue #13071)', () => {
        service['events'] = [];
        const wsEvent = {
            id: 7,
            eventType: ExamLiveEventType.WORKING_TIME_UPDATE,
            createdDate: '2021-08-02T12:00:00.000Z',
            oldWorkingTime: 3600,
            newWorkingTime: 3600,
            courseWide: true,
            newStartDate: '2021-08-02T12:05:00.000Z',
            newEndDate: '2021-08-02T13:05:00.000Z',
        } as unknown as ExamLiveEvent;

        service['receiveExamLiveEvent'](wsEvent);

        const stored = service['events'][0] as WorkingTimeUpdateEvent;
        expect(dayjs.isDayjs(stored.newStartDate)).toBe(true);
        expect(dayjs.isDayjs(stored.newEndDate)).toBe(true);
        expect(stored.newStartDate!.toISOString()).toBe('2021-08-02T12:05:00.000Z');
        expect(stored.newEndDate!.toISOString()).toBe('2021-08-02T13:05:00.000Z');
    });

    // Regression test for issue #13071: when the start is postponed, a problem statement update created between the old
    // and the new start must stay hidden from the user. The user observer reads the start date per emission, so passing
    // a getter (as the button/overlay do with their examStartDate signal) reflects the postponement.
    it('should hide a problem statement update created before the current (postponed) start (issue #13071)', async () => {
        service['events'] = [];
        let currentStartDate = dayjs('2021-08-02T12:00:00.000Z');
        const received: ExamLiveEvent[] = [];
        service.observeNewEventsAsUser([ExamLiveEventType.PROBLEM_STATEMENT_UPDATE], () => currentStartDate).subscribe((event) => received.push(event));

        // Instructor postpones the start; the getter now returns the later start date.
        currentStartDate = dayjs('2021-08-02T13:00:00.000Z');

        // A problem statement update created between the old and the new start must not surface.
        const beforeNewStart = { id: 1, eventType: ExamLiveEventType.PROBLEM_STATEMENT_UPDATE, createdDate: '2021-08-02T12:30:00.000Z' } as unknown as ExamLiveEvent;
        // A problem statement update created after the new start must surface.
        const afterNewStart = { id: 2, eventType: ExamLiveEventType.PROBLEM_STATEMENT_UPDATE, createdDate: '2021-08-02T13:30:00.000Z' } as unknown as ExamLiveEvent;
        service['receiveExamLiveEvent'](beforeNewStart);
        service['receiveExamLiveEvent'](afterNewStart);
        await new Promise((resolve) => setTimeout(resolve, 0));

        expect(received.map((event) => event.id)).not.toContain(1);
        expect(received.map((event) => event.id)).toContain(2);
    });

    it.each([
        { scenario: 'never started', started: false, prompt: false },
        { scenario: 'already submitted', submitted: true, prompt: false },
        { scenario: 'already ended on the server', ended: true, prompt: false },
        { scenario: 'individual real exam time elapsed', workingMinutes: 55, prompt: false },
        { scenario: 'personal extension beyond the regular end', prompt: true },
        { scenario: 'ongoing practice exam attempt', examMode: ExamMode.PRACTICE, workingMinutes: 20, prompt: true },
        { scenario: 'expired practice exam attempt', examMode: ExamMode.PRACTICE, workingMinutes: 5, prompt: false },
        { scenario: 'expired supervised attempt', examMode: ExamMode.PRACTICE_WITH_SUPERVISED_SESSION, startedMinutesAgo: 40, workingMinutes: 55, prompt: false },
        { scenario: 'practice attempt after a supervised session', examMode: ExamMode.PRACTICE_WITH_SUPERVISED_SESSION, workingMinutes: 20, prompt: true },
    ])('keeps working time changes in history and prompts only while relevant: $scenario', (scenario) => {
        const startDate = dayjs().subtract(1, 'hour');
        const studentExam = {
            id: 42,
            started: scenario.started ?? true,
            submitted: scenario.submitted,
            ended: scenario.ended,
            workingTime: (scenario.workingMinutes ?? 90) * 60,
            startedDate: dayjs().subtract(scenario.startedMinutesAgo ?? 10, 'minutes'),
            exam: { id: 24, course: { id: 12 }, startDate, endDate: startDate.add(30, 'minutes'), workingTime: 1800, examMode: scenario.examMode ?? ExamMode.REAL },
        };
        currentlyLoadedStudentExamSubject.next(studentExam);
        const userEvents = vi.fn();
        const systemEvents = vi.fn();
        const history = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(userEvents);
        service.observeNewEventsAsSystem().subscribe(systemEvents);
        service.observeAllEvents().subscribe(history);
        const update = {
            id: 51,
            eventType: ExamLiveEventType.WORKING_TIME_UPDATE,
            createdDate: dayjs().subtract(2, 'minutes'),
            oldWorkingTime: 1800,
            newWorkingTime: studentExam.workingTime,
        };
        // A cold browser replays the persisted change without an acknowledgment in local storage.
        service['fetchPreviousExamEvents']();
        httpMock.expectOne('/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42').flush([update]);
        expect(userEvents).toHaveBeenCalledTimes(scenario.prompt ? 1 : 0);
        expect(systemEvents).toHaveBeenCalledWith(update);
        expect(history).toHaveBeenLastCalledWith([update]);
    });

    it.each(['websocket', 'reconnect', 'retry', 'schedule'])('prompts only for a new extension that restores an expired attempt (%s)', (channel) => {
        const now = dayjs();
        vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockReturnValue(now);
        const startDate = now.subtract(40, 'minutes');
        const exam = { id: 24, course: { id: 12 }, startDate };
        currentlyLoadedStudentExamSubject.next({ id: 42, exam, started: true, ended: true, workingTime: 1800 });
        const userEvents = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(userEvents);
        const update = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, createdDate: now.subtract(1, 'second'), oldWorkingTime: 1800, newWorkingTime: 5400 };
        const previous = { ...update, id: 51, createdDate: startDate, oldWorkingTime: 1200, newWorkingTime: 1800 };
        const url = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';
        // The initial delayed fetch already finished.
        clearTimeout(service['fetchEventsTimeoutHandle']);
        service['fetchEventsTimeoutHandle'] = undefined;
        if (channel === 'websocket') {
            mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', update);
        } else {
            service['fetchPreviousExamEvents']();
        }
        expect(userEvents).not.toHaveBeenCalled();
        if (channel === 'retry') {
            // A superseded success cannot authorize the extension. The newer request must confirm it.
            const olderRequest = httpMock.expectOne(url);
            service['fetchPreviousExamEvents']();
            olderRequest.flush([update, previous]);
            httpMock.expectOne(url).flush(null, { status: 503, statusText: 'Service Unavailable' });
        }
        const scheduleOnly = { ...update, id: 53, oldWorkingTime: 5400, newWorkingTime: 5400 };
        httpMock.expectOne(url).flush(channel === 'schedule' ? [scheduleOnly, update, previous] : [update, previous], {
            headers: { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': startDate.add(5400, 'seconds').toISOString() },
        });
        expect(userEvents.mock.calls.map(([event]) => event.id)).toEqual([52]);

        // Opening the dialog replays the same events to a new subscriber. The old change stays in history.
        const overlayEvents = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(overlayEvents);
        service['replayEvents']();
        expect(overlayEvents.mock.calls.map(([event]) => event.id)).toEqual([52]);
    });

    it.each([
        { acknowledged: false, legacy: false },
        { acknowledged: true, legacy: false },
        { acknowledged: false, legacy: true },
        { acknowledged: true, legacy: true },
    ])('keeps superseded changes in history on reload (acknowledged: $acknowledged, legacy: $legacy)', ({ acknowledged, legacy }) => {
        const now = dayjs();
        const startDate = now.subtract(10, 'minutes');
        const reduction = { id: 51, createdDate: startDate.add(2, 'minutes'), eventType: ExamLiveEventType.WORKING_TIME_UPDATE, oldWorkingTime: 5400, newWorkingTime: 60 };
        const earlierExtension = { ...reduction, id: 50, createdDate: startDate, oldWorkingTime: 1800, newWorkingTime: 5400 };
        const extension = { ...reduction, id: 52, createdDate: now.subtract(1, 'minute'), oldWorkingTime: 60, newWorkingTime: 5400 };
        if (acknowledged) {
            vi.mocked(mockLocalStorageService.retrieve).mockReturnValue(
                JSON.stringify({ 42: { lastChange: now.unix(), acknowledgedEvents: { 52: { user: now.unix(), system: 0 } } } }),
            );
        }
        const attempt = { id: 42, started: true, ended: false, workingTime: 5400, exam: { id: 24, course: { id: 12 }, startDate } };
        // Reloading after the extension returns an active attempt with the full 90 minutes.
        currentlyLoadedStudentExamSubject.next(attempt);
        const prompts = vi.fn();
        const history = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(prompts);
        service.observeAllEvents().subscribe(history);
        clearTimeout(service['fetchEventsTimeoutHandle']);
        service['fetchEventsTimeoutHandle'] = undefined;
        // A request from before the reload can return the earlier 90-minute grant first.
        service['fetchPreviousExamEvents']();
        const url = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';
        const stale = httpMock.expectOne(url);
        currentlyLoadedStudentExamSubject.next(attempt);
        const headers: Record<string, string> = legacy ? {} : { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': startDate.add(5400, 'seconds').toISOString() };
        stale.flush([earlierExtension], { headers });
        expect(prompts).not.toHaveBeenCalled();
        httpMock.expectOne(url).flush([extension, reduction, earlierExtension], { headers });
        expect(history.mock.lastCall?.[0].map((event: ExamLiveEvent) => event.id)).toEqual([52, 51, 50]);
        expect(prompts.mock.calls.map(([event]) => event.id)).toEqual(acknowledged ? [] : [52]);

        // The cover and exam bar subscribe separately. Keep the current grant available until the student acknowledges it.
        currentlyLoadedStudentExamSubject.next(attempt);
        const examBarPrompts = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(examBarPrompts);
        if (acknowledged) {
            httpMock.expectNone(url);
        } else {
            httpMock.expectOne(url).flush([extension, reduction, earlierExtension], { headers });
        }
        service['replayEvents']();
        expect(examBarPrompts.mock.calls.map(([event]) => event.id)).toEqual(acknowledged ? [] : [52]);
        service.reset();
    });

    it.each([1800, 5400])('reconciles an in-flight extension with a newer socket duration of %i seconds', (duration) => {
        const now = dayjs();
        vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockReturnValue(now);
        const startDate = now.subtract(40, 'minutes');
        currentlyLoadedStudentExamSubject.next({ id: 42, exam: { id: 24, course: { id: 12 }, startDate }, started: true, ended: true, workingTime: 1800 });
        const timerEvents = vi.fn();
        service.observeNewEventsAsSystem([ExamLiveEventType.WORKING_TIME_UPDATE]).subscribe(timerEvents);
        const history = vi.fn();
        service.observeAllEvents().subscribe(history);
        const prompts = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(prompts);
        const extension = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, createdDate: now, oldWorkingTime: 1800, newWorkingTime: 5400 };
        service['fetchPreviousExamEvents']();
        const request = httpMock.expectOne('/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42');
        mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', { ...extension, id: 53, oldWorkingTime: 5400, newWorkingTime: duration });
        request.flush([extension], { headers: { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': startDate.add(5400, 'seconds').toISOString() } });
        expect(timerEvents.mock.calls.map(([event]) => event.id)).toEqual([53]);
        expect(history.mock.lastCall?.[0].map((event: ExamLiveEvent) => event.id)).toEqual(duration === 5400 ? [52] : [53, 52]);
        expect(prompts.mock.calls.map(([event]) => event.id)).toEqual(duration === 5400 ? [52] : []);
    });

    it('confirms history overtaken by a start response before the socket delivers the update', async () => {
        vi.useFakeTimers();
        try {
            const start = dayjs();
            const attempt = { id: 42, workingTime: 1800, exam: { id: 24, examMode: ExamMode.PRACTICE, startDate: start.subtract(1, 'hour'), course: { id: 12 } } };
            const url = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';
            const headers = { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': start.add(5400, 'seconds').toISOString() };
            const extension = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, oldWorkingTime: 1800, newWorkingTime: 5400, createdDate: start };
            currentlyLoadedStudentExamSubject.next(attempt);
            await vi.advanceTimersByTimeAsync(2000);
            const first = httpMock.expectOne(url);
            currentlyLoadedStudentExamSubject.next({ ...attempt, started: true, startedDate: start });
            const timer = vi.fn();
            service.observeNewEventsAsSystem([ExamLiveEventType.WORKING_TIME_UPDATE]).subscribe(timer);
            first.flush([extension], { headers });
            mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', extension);
            httpMock.expectOne(url).flush([extension], { headers });
            expect(timer).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ id: 52, newWorkingTime: 5400 }));
        } finally {
            service.reset();
            vi.useRealTimers();
        }
    });

    it.each(['confirmed', 'revoked', 'no deadline', 'legacy server'])('checks an unconsumed practice extension when the delayed start response arrives (%s)', async (result) => {
        vi.useFakeTimers();
        try {
            const start = dayjs();
            const attempt = { id: 42, workingTime: 1800, exam: { id: 24, examMode: ExamMode.PRACTICE, startDate: start.subtract(1, 'hour'), course: { id: 12 } } };
            const url = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';
            const attemptHeaders = { 'X-Artemis-Student-Exam-Id': '42' };
            currentlyLoadedStudentExamSubject.next(attempt);
            await vi.advanceTimersByTimeAsync(2000);
            httpMock.expectOne(url).flush([], { headers: attemptHeaders });

            // The cover has no timer subscriber. The instructor extends the attempt while the 30-minute start response is in flight.
            const extension = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, oldWorkingTime: 1800, newWorkingTime: 5400, createdDate: start };
            mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', extension);
            currentlyLoadedStudentExamSubject.next({ ...attempt, started: true, startedDate: start });

            const timer = vi.fn();
            service.observeNewEventsAsSystem([ExamLiveEventType.WORKING_TIME_UPDATE]).subscribe(timer);
            await vi.advanceTimersByTimeAsync(0);
            expect(timer).not.toHaveBeenCalled();
            const deadline = result === 'confirmed' ? 5400 : 1800;
            const headers = result === 'no deadline' ? attemptHeaders : { ...attemptHeaders, 'X-Artemis-Individual-End': start.add(deadline, 'seconds').toISOString() };
            httpMock.expectOne(url).flush([extension], { headers: result === 'legacy server' ? {} : headers });
            if (result === 'confirmed') {
                expect(timer).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ id: 52, newWorkingTime: 5400 }));
            } else {
                expect(timer).not.toHaveBeenCalled();
            }
        } finally {
            service.reset();
            vi.useRealTimers();
        }
    });

    it('prefers a newer server snapshot of the same attempt to an earlier live extension', () => {
        const now = dayjs();
        const clock = vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockReturnValue(now);
        const startDate = now.subtract(40, 'minutes');
        const attempt = { id: 42, exam: { id: 24, course: { id: 12 }, startDate }, started: true, ended: true, workingTime: 1800 };
        currentlyLoadedStudentExamSubject.next(attempt);
        const update = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, createdDate: now.subtract(1, 'second'), oldWorkingTime: 1800, newWorkingTime: 5400 };
        // The timer republishes a copy synchronously when it consumes a working time change.
        service.observeNewEventsAsSystem().subscribe(() => currentlyLoadedStudentExamSubject.next({ ...attempt, workingTime: 5400 }));
        const liveEvents = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(liveEvents);
        clock.mockReturnValue(now.add(2, 'seconds'));
        mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', update);
        const url = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';
        const headers = { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': startDate.add(5400, 'seconds').toISOString() };
        // The socket delivery shares the pending initial history request.
        httpMock.expectNone(url);
        service['fetchPreviousExamEvents']();
        httpMock.expectOne(url).flush([update], { headers });
        expect(liveEvents).toHaveBeenCalledWith(update);

        // A later reload reports that working time has since been reduced. Reopening history must use that snapshot.
        clock.mockReturnValue(now.add(3, 'seconds'));
        service['fetchPreviousExamEvents']();
        const olderHistory = httpMock.expectOne(url);
        currentlyLoadedStudentExamSubject.next({ ...attempt });
        olderHistory.flush([update], { headers });
        const replayedEvents = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(replayedEvents);
        service['replayEvents']();
        expect(replayedEvents).not.toHaveBeenCalled();

        // A delayed delivery can also arrive for the first time after the newer snapshot.
        mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', { ...update, id: 53 });
        service['fetchPreviousExamEvents']();
        httpMock.expectOne(url).flush([{ ...update, id: 53 }], { headers: { ...headers, 'X-Artemis-Individual-End': startDate.add(1800, 'seconds').toISOString() } });
        expect(replayedEvents).not.toHaveBeenCalled();
    });

    it('discards history belonging to another attempt of the same practice exam', () => {
        const startDate = dayjs().subtract(5, 'minutes');
        currentlyLoadedStudentExamSubject.next({
            id: 42,
            started: true,
            startedDate: startDate,
            workingTime: 3600,
            exam: { id: 24, course: { id: 12 }, examMode: ExamMode.PRACTICE },
        });
        const timer = vi.fn();
        const history = vi.fn();
        service.observeNewEventsAsSystem([ExamLiveEventType.WORKING_TIME_UPDATE]).subscribe(timer);
        service.observeAllEvents().subscribe(history);

        service['fetchPreviousExamEvents']();
        const request = httpMock.expectOne('/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42');
        const otherUpdate = { id: 91, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, createdDate: dayjs(), oldWorkingTime: 1800, newWorkingTime: 5400 };
        request.flush([otherUpdate], { headers: { 'X-Artemis-Student-Exam-Id': '43', 'X-Artemis-Individual-End': startDate.add(90, 'minutes').toISOString() } });

        expect(timer).not.toHaveBeenCalled();
        expect(history).toHaveBeenLastCalledWith([]);
    });

    it('does not replay working time prompts from an active local snapshot after submission in another session', () => {
        const start = dayjs().subtract(5, 'minutes');
        currentlyLoadedStudentExamSubject.next({ id: 42, started: true, workingTime: 5400, exam: { id: 24, startDate: start, course: { id: 12 } } });
        const prompt = vi.fn();
        const history = vi.fn();
        service.observeNewEventsAsUser([], start).subscribe(prompt);
        service.observeAllEvents().subscribe(history);
        const update = { id: 51, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, createdDate: start, oldWorkingTime: 1800, newWorkingTime: 5400 };
        service['fetchPreviousExamEvents']();
        httpMock.expectOne('/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42').flush([update], { headers: { 'X-Artemis-Student-Exam-Id': '42' } });
        expect(history).toHaveBeenLastCalledWith([update]);
        expect(prompt).not.toHaveBeenCalled();
    });

    it('keeps a pre-start working time change in history when writing begins', () => {
        const start = dayjs();
        const clock = vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockReturnValue(start.subtract(1, 'minute'));
        currentlyLoadedStudentExamSubject.next({ id: 42, started: true, workingTime: 5400, exam: { id: 24, startDate: start, course: { id: 12 } } });
        const prompt = vi.fn();
        const history = vi.fn();
        service.observeNewEventsAsUser([], start).subscribe(prompt);
        service.observeAllEvents().subscribe(history);
        const update = { id: 51, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, createdDate: start.subtract(2, 'minutes'), oldWorkingTime: 1800, newWorkingTime: 5400 };
        mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', update);
        expect(history).toHaveBeenLastCalledWith([update]);
        expect(prompt).not.toHaveBeenCalled();
        clock.mockReturnValue(start);
        service['replayEvents']();
        expect(prompt).not.toHaveBeenCalled();
        const reopenedHistory = vi.fn();
        service.observeAllEvents().subscribe(reopenedHistory);
        expect(reopenedHistory).toHaveBeenCalledExactlyOnceWith([update]);
    });

    it('uses the fresh state after starting or submitting the same student exam', () => {
        const startDate = dayjs();
        const attempt = { id: 42, workingTime: 1800, exam: { id: 24, startDate, course: { id: 12 } } };
        currentlyLoadedStudentExamSubject.next({ ...attempt, started: false });
        const userEvents = vi.fn();
        service.observeNewEventsAsUser([], startDate).subscribe(userEvents);
        const sendUpdate = (id: number) =>
            mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', {
                id,
                eventType: ExamLiveEventType.WORKING_TIME_UPDATE,
                createdDate: startDate,
                oldWorkingTime: 1200,
                newWorkingTime: 1800,
            });
        sendUpdate(1);
        currentlyLoadedStudentExamSubject.next({ ...attempt, started: true });
        sendUpdate(2);
        currentlyLoadedStudentExamSubject.next({ ...attempt, started: true, submitted: true });
        sendUpdate(3);
        expect(userEvents.mock.calls.map(([event]) => event.id)).toEqual([2]);
    });

    // Regression test for issue #13071: a schedule-only working time update (working time unchanged) is sent purely to
    // drive the pre-start countdown. It must reach the system observer but must NOT surface as a user-facing "working
    // time changed" dialog or a no-op history entry.
    it('should surface a schedule-only working time update to the system observer but not to the user (issue #13071)', async () => {
        service['events'] = [];
        const scheduleOnly = {
            id: 1,
            eventType: ExamLiveEventType.WORKING_TIME_UPDATE,
            createdDate: '2021-08-02T12:00:00.000Z',
            oldWorkingTime: 3600,
            newWorkingTime: 3600,
            courseWide: true,
            newStartDate: '2021-08-02T12:05:00.000Z',
            newEndDate: '2021-08-02T13:05:00.000Z',
        } as unknown as ExamLiveEvent;

        const userEvents: ExamLiveEvent[] = [];
        const systemEvents: ExamLiveEvent[] = [];
        const allEvents: ExamLiveEvent[][] = [];
        service.observeNewEventsAsUser([], dayjs()).subscribe((event) => userEvents.push(event));
        service.observeNewEventsAsSystem().subscribe((event) => systemEvents.push(event));
        service.observeAllEvents().subscribe((events) => allEvents.push(events));

        service['receiveExamLiveEvent'](scheduleOnly);

        // Flush the microtask-deferred replayEvents() in the observeNewEventsAs* observers.
        await new Promise((resolve) => setTimeout(resolve, 0));

        expect(systemEvents.map((event) => event.id)).toContain(1);
        expect(userEvents.map((event) => event.id)).not.toContain(1);
        expect(allEvents.at(-1)?.map((event) => event.id) ?? []).not.toContain(1);
    });

    it('acknowledgeEvent should set the correct timestamp and store it', () => {
        // Mock initial status
        service['lastAcknowledgedEventStatus'] = {
            lastChange: 1,
            acknowledgedEvents: {},
        };

        const nowUnix = dayjs().unix();
        const mockEvent: ExamLiveEvent = {
            id: 1,
            createdDate: dayjs(),
            eventType: ExamLiveEventType.EXAM_WIDE_ANNOUNCEMENT,
        };

        service.acknowledgeEvent(mockEvent, true);
        expect(service['lastAcknowledgedEventStatus']!.acknowledgedEvents['1'].user).toBeGreaterThanOrEqual(nowUnix);
        expect(mockLocalStorageService.store).toHaveBeenCalledWith(expect.any(String), expect.any(String));
    });
    it.each(['contradicted history', 'superseded history', 'delayed socket'])('keeps the latest server timer on replay of %s', (source) => {
        const now = dayjs();
        vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockReturnValue(now);
        const startDate = now.subtract(40, 'minutes');
        const attempt = { id: 42, started: true, ended: true, workingTime: 1800, exam: { id: 24, startDate, course: { id: 12 } } };
        currentlyLoadedStudentExamSubject.next(attempt);
        const url = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';
        const timerUpdates = vi.fn();
        service.observeNewEventsAsSystem([ExamLiveEventType.WORKING_TIME_UPDATE]).subscribe(timerUpdates);
        const oldExtension = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, oldWorkingTime: 1800, newWorkingTime: 5400, createdDate: startDate.add(10, 'minutes') };
        service['fetchPreviousExamEvents']();
        const request = httpMock.expectOne(url);
        if (source === 'superseded history') {
            currentlyLoadedStudentExamSubject.next({ ...attempt });
        } else if (source === 'delayed socket') {
            mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', oldExtension);
        }
        const authoritativeDuration = source === 'superseded history' ? 5400 : 1800;
        request.flush([oldExtension], {
            headers: { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': startDate.add(authoritativeDuration, 'seconds').toISOString() },
        });
        // A late timer subscriber must not promote the history-only event either.
        const reopenedTimer = vi.fn();
        service.observeNewEventsAsSystem([ExamLiveEventType.WORKING_TIME_UPDATE]).subscribe(reopenedTimer);
        service['replayEvents']();
        expect(timerUpdates).not.toHaveBeenCalled();
        expect(reopenedTimer).not.toHaveBeenCalled();
        expect(service['events'].map((event) => event.id)).toEqual([52]);
        service.reset();
    });

    it('recovers a pre-start schedule from history when the attempt has no deadline yet', () => {
        const startDate = dayjs().add(1, 'hour');
        currentlyLoadedStudentExamSubject.next({ id: 42, started: false, workingTime: 1800, exam: { id: 24, startDate, course: { id: 12 } } });
        const timer = vi.fn();
        service.observeNewEventsAsSystem([ExamLiveEventType.WORKING_TIME_UPDATE]).subscribe(timer);
        const schedule = {
            id: 52,
            eventType: ExamLiveEventType.WORKING_TIME_UPDATE,
            oldWorkingTime: 1800,
            newWorkingTime: 1800,
            newStartDate: startDate.add(10, 'minutes'),
            createdDate: dayjs(),
        };
        service['fetchPreviousExamEvents']();
        httpMock.expectOne('/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42').flush([schedule], { headers: { 'X-Artemis-Student-Exam-Id': '42' } });
        expect(timer).toHaveBeenCalledExactlyOnceWith(schedule);
        service.reset();
    });
    it('keeps changes during early practice check-in in history after the exam opens', () => {
        const opens = dayjs();
        const checkedIn = opens.subtract(3, 'minutes');
        const earlyChangeTime = opens.subtract(2, 'minutes');
        const clock = vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockReturnValue(earlyChangeTime);
        const exam = { id: 24, course: { id: 12 }, startDate: opens, examMode: ExamMode.PRACTICE };
        currentlyLoadedStudentExamSubject.next({ id: 42, exam, started: true, startedDate: checkedIn, workingTime: 1800 });
        const socket = '/topic/exam-participation/studentExam/42/events';
        const early = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, oldWorkingTime: 1800, newWorkingTime: 2700, createdDate: earlyChangeTime };
        const coverPrompts = vi.fn();
        const timer = vi.fn();
        service.observeNewEventsAsUser([], opens).subscribe(coverPrompts);
        service.observeNewEventsAsSystem([ExamLiveEventType.WORKING_TIME_UPDATE]).subscribe(timer);
        mockWebsocketService.emit(socket, early);
        expect(timer).toHaveBeenCalledWith(early);
        expect.soft(coverPrompts).not.toHaveBeenCalled();

        clock.mockReturnValue(opens.add(1, 'second'));
        const runningPrompts = vi.fn();
        service.observeNewEventsAsUser([], opens).subscribe(runningPrompts);
        service['fetchPreviousExamEvents']();
        httpMock.expectOne('/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42').flush([early], {
            headers: { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': checkedIn.add(2700, 'seconds').toISOString() },
        });
        expect.soft(runningPrompts).not.toHaveBeenCalled();
        const duringWriting = { ...early, id: 53, oldWorkingTime: 2700, newWorkingTime: 3600, createdDate: opens.add(1, 'second') };
        mockWebsocketService.emit(socket, duringWriting);
        expect(runningPrompts).toHaveBeenCalledWith(duringWriting);
        expect(service['events'].map((event) => event.id)).toEqual([53, 52]);
        service.reset();
    });

    it('clears the previous attempt history immediately on a direct attempt switch', () => {
        const exam = { id: 24, course: { id: 12 }, startDate: dayjs(), examMode: ExamMode.PRACTICE };
        currentlyLoadedStudentExamSubject.next({ id: 42, exam });
        const history = vi.fn();
        service.observeAllEvents().subscribe(history);
        const event = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, oldWorkingTime: 1800, newWorkingTime: 2700, createdDate: dayjs() };
        mockWebsocketService.emit('/topic/exam-participation/studentExam/42/events', event);
        expect(history).toHaveBeenLastCalledWith([event]);
        currentlyLoadedStudentExamSubject.next({ id: 43, exam });
        expect.soft(history).toHaveBeenLastCalledWith([]);
        const newSubscriber = vi.fn();
        service.observeAllEvents().subscribe(newSubscriber);
        expect(newSubscriber).toHaveBeenCalledExactlyOnceWith([]);
        service.reset();
    });
    it.each(['snapshot', 'acknowledged event', 'newer socket', 'reloaded attempt', 'legacy server'])('reconciles conflicting conduction timing against %s', (source) => {
        const startDate = dayjs().subtract(5, 'minutes');
        const attempt = { id: 42, started: true, workingTime: 1800, exam: { id: 24, startDate, course: { id: 12 } } };
        const snapshotDeadline = startDate.add(1800, 'seconds');
        const url = '/api/exam/courses/12/exams/24/student-exams/live-events?studentExamId=42';
        currentlyLoadedStudentExamSubject.next(attempt);
        const earlier = { id: 52, eventType: ExamLiveEventType.WORKING_TIME_UPDATE, oldWorkingTime: 1800, newWorkingTime: 2700, createdDate: dayjs(), courseWide: false };
        const socket = '/topic/exam-participation/studentExam/42/events';
        mockWebsocketService.emit(socket, earlier);
        service.acknowledgeEvent(earlier, false);
        const applyConfirmed = vi.fn();
        service.reconcileWorkingTime(42, snapshotDeadline, applyConfirmed);
        const request = httpMock.expectOne(url);
        if (source === 'newer socket') {
            mockWebsocketService.emit(socket, { ...earlier, id: 53, newWorkingTime: 3600 });
        } else if (source === 'reloaded attempt') {
            currentlyLoadedStudentExamSubject.next({ ...attempt });
        }
        const deadline = source === 'acknowledged event' ? startDate.add(2700, 'seconds') : snapshotDeadline;
        request.flush([earlier], { headers: source === 'legacy server' ? {} : { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': deadline.toISOString() } });
        if (source === 'reloaded attempt') {
            httpMock.expectOne(url).flush([earlier], { headers: { 'X-Artemis-Student-Exam-Id': '42', 'X-Artemis-Individual-End': snapshotDeadline.toISOString() } });
        }
        if (source === 'acknowledged event') {
            expect(applyConfirmed).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ id: 52, newWorkingTime: 2700 }));
        } else if (source === 'snapshot') {
            expect(applyConfirmed).toHaveBeenCalledExactlyOnceWith();
        } else {
            expect(applyConfirmed).not.toHaveBeenCalled();
        }
        service.reset();
    });
});
