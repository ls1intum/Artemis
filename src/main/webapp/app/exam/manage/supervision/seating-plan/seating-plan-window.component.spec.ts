import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, RouterLink, convertToParamMap } from '@angular/router';
import { MockDirective, MockPipe } from 'ng-mocks';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { SeatingPlanDisplayComponent } from 'app/exam/manage/supervision/seating-plan/seating-plan-display.component';
import { SeatingPlanWindowComponent } from 'app/exam/manage/supervision/seating-plan/seating-plan-window.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamSupervisionApi } from 'app/openapi/api/exam-supervision-api';
import type { ExamSupervisionSeatingPlan } from 'app/openapi/model/exam-supervision-seating-plan';

/**
 * The strings the spec asserts on.
 *
 * The templates render through the translate pipe, so the spec replaces it with this small deterministic map
 * instead of relying on the real translation files. A key without an entry is returned unchanged, which keeps the
 * structural assertions independent of the copy.
 */
const TRANSLATIONS: Record<string, string> = {
    'artemisApp.examSupervision.projector.page': 'Page {{ page }} / {{ pages }}',
    'artemisApp.examSupervision.projector.emptyTitle': 'No students in this room',
    'artemisApp.examSupervision.projector.loadError': 'The seating plan could not be loaded.',
    'artemisApp.examSupervision.projector.forbidden': 'You no longer have access. Ask an instructor.',
    'artemisApp.examSupervision.projector.roomNotFound': 'This room is not part of the exam.',
    'artemisApp.examSupervision.projector.invalidLink': 'This projector link is incomplete or invalid.',
    'artemisApp.examSupervision.projector.back': 'Back to projector views',
    'artemisApp.examSupervision.conflict': 'This exam does not belong to this course.',
    'artemisApp.examSupervision.retry': 'Retry',
};

/** Interpolates the fixture strings the way ngx-translate does, so the page counter can be asserted as text. */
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

/** The route and query values of one test; an explicit `undefined` leaves the parameter out of the map. */
interface RouteOptions {
    courseId?: string;
    examId?: string;
    roomId?: string;
    identifier?: string;
    seconds?: string;
}

/** The defaults of a valid projector URL. */
const DEFAULT_ROUTE: Required<RouteOptions> = { courseId: '1', examId: '2', roomId: '7', identifier: 'NAME', seconds: '20' };

/** Creates a plan with complete labels and seats, so only the window behaviour is under test. */
function planOf(count: number): ExamSupervisionSeatingPlan {
    return {
        roomId: 7,
        roomNumber: 'MI HS 1',
        roomName: 'Main hall',
        identifier: 'NAME',
        entries: Array.from({ length: count }, (_, index) => ({ label: `Last ${index}, First ${index}`, seat: `${index + 1}` })),
    };
}

/** Converts the test values into the param map Angular would hand to the component, dropping absent values. */
function parameterMap(values: RouteOptions) {
    const present = Object.entries(values).filter((entry): entry is [string, string] => entry[1] !== undefined);
    return convertToParamMap(Object.fromEntries(present));
}

describe('SeatingPlanWindowComponent', () => {
    let fixture: ComponentFixture<SeatingPlanWindowComponent> | undefined;
    let connectionState: BehaviorSubject<ConnectionState>;
    let api: { getSeatingPlan: Mock; getSupervisionContext: Mock };
    let visibilityState: DocumentVisibilityState;

    const query = (testId: string) => fixture!.debugElement.query(By.css(`[data-testid="${testId}"]`));
    const text = (testId: string) => query(testId)?.nativeElement.textContent.trim();
    const progressValue = () => query('seating-plan-progress')!.componentInstance.value() as number;

    const createComponent = async (options: RouteOptions = {}): Promise<ComponentFixture<SeatingPlanWindowComponent>> => {
        const route = {
            snapshot: {
                paramMap: parameterMap({
                    courseId: 'courseId' in options ? options.courseId : DEFAULT_ROUTE.courseId,
                    examId: 'examId' in options ? options.examId : DEFAULT_ROUTE.examId,
                }),
                queryParamMap: parameterMap({
                    roomId: 'roomId' in options ? options.roomId : DEFAULT_ROUTE.roomId,
                    identifier: 'identifier' in options ? options.identifier : DEFAULT_ROUTE.identifier,
                    seconds: 'seconds' in options ? options.seconds : DEFAULT_ROUTE.seconds,
                }),
            },
        } as unknown as ActivatedRoute;

        await TestBed.configureTestingModule({
            imports: [SeatingPlanWindowComponent],
            providers: [
                { provide: ActivatedRoute, useValue: route },
                { provide: ExamSupervisionApi, useValue: api },
                { provide: WebsocketService, useValue: { connectionState: connectionState.asObservable() } },
            ],
        })
            .overrideComponent(SeatingPlanWindowComponent, {
                remove: { imports: [RouterLink, ArtemisTranslatePipe] },
                add: { imports: [MockDirective(RouterLink), MockPipe(ArtemisTranslatePipe, translate)] },
            })
            .overrideComponent(SeatingPlanDisplayComponent, {
                remove: { imports: [RouterLink, ArtemisTranslatePipe] },
                add: { imports: [MockDirective(RouterLink), MockPipe(ArtemisTranslatePipe, translate)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(SeatingPlanWindowComponent);
        fixture.detectChanges();
        return fixture;
    };

    beforeEach(() => {
        connectionState = new BehaviorSubject(new ConnectionState(false, false));
        api = {
            getSeatingPlan: vi.fn().mockReturnValue(of(planOf(2))),
            getSupervisionContext: vi.fn().mockReturnValue(of({ examId: 2, title: 'Endterm', rooms: [] })),
        };
        visibilityState = 'visible';
        Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => visibilityState });
        vi.useFakeTimers();
        vi.setSystemTime(new Date('2026-12-10T10:00:00.000Z'));
    });

    afterEach(() => {
        fixture?.destroy();
        fixture = undefined;
        vi.restoreAllMocks();
        vi.useRealTimers();
    });

    it.each<[string, RouteOptions]>([
        ['a missing room id', { roomId: undefined }],
        ['an unknown identifier', { identifier: 'MAIL' }],
        ['an invalid course id', { courseId: 'abc' }],
        ['a zero exam id', { examId: '0' }],
    ])('should render the invalid-link state for %s', async (_name, options) => {
        await createComponent(options);

        expect(query('seating-plan-error')).toBeTruthy();
        expect(text('seating-plan-error')).toContain('This projector link is incomplete or invalid.');
        expect(api.getSeatingPlan).not.toHaveBeenCalled();
    });

    it('should request the plan silently with the parsed parameters', async () => {
        await createComponent();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(1);
        const [courseId, examId, roomId, identifier, options] = api.getSeatingPlan.mock.calls[0];
        expect({ courseId, examId, roomId, identifier }).toEqual({ courseId: 1, examId: 2, roomId: 7, identifier: 'NAME' });
        expect(options.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
    });

    it('should show the exam title and keep the plan when the title cannot be loaded', async () => {
        await createComponent();
        expect(fixture!.debugElement.query(By.directive(SeatingPlanDisplayComponent)).componentInstance.examTitle()).toBe('Endterm');
        fixture!.destroy();
        TestBed.resetTestingModule();

        api.getSupervisionContext.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        await createComponent();
        expect(fixture!.debugElement.query(By.directive(SeatingPlanDisplayComponent)).componentInstance.examTitle()).toBeUndefined();
        expect(query('seating-plan-header')).not.toBeNull();
    });

    it('should keep the server order of the entries', async () => {
        api.getSeatingPlan.mockReturnValue(
            of({
                ...planOf(0),
                entries: [
                    { label: 'Zimmer, Zoe', seat: '3' },
                    { label: 'Albers, Anna', seat: '1' },
                    { label: 'Meyer, Max', seat: '2' },
                ],
            }),
        );

        await createComponent();

        const labels = fixture!.debugElement.queryAll(By.css('.seating-plan-identifier')).map((element) => element.nativeElement.textContent.trim());
        expect(labels).toEqual(['Zimmer, Zoe', 'Albers, Anna', 'Meyer, Max']);
    });

    it('should advance exactly one page after twenty seconds', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        expect(text('seating-plan-page')).toBe('Page 1 / 2');

        await vi.advanceTimersByTimeAsync(20_000);
        fixture!.detectChanges();

        expect(text('seating-plan-page')).toBe('Page 2 / 2');
    });

    it('should update the progress every 250 milliseconds', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();

        await vi.advanceTimersByTimeAsync(5_000);
        fixture!.detectChanges();

        expect(progressValue()).toBe(25);
    });

    it('should pause and resume the automatic paging', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();

        query('seating-plan-pause').nativeElement.click();
        fixture!.detectChanges();
        await vi.advanceTimersByTimeAsync(20_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 1 / 2');

        query('seating-plan-pause').nativeElement.click();
        fixture!.detectChanges();
        await vi.advanceTimersByTimeAsync(20_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 2 / 2');
    });

    it('should reset the progress and wrap when the manual controls move the page', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        await vi.advanceTimersByTimeAsync(5_000);
        fixture!.detectChanges();
        expect(progressValue()).toBe(25);

        query('seating-plan-previous').nativeElement.click();
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 2 / 2');
        expect(progressValue()).toBe(0);

        query('seating-plan-next').nativeElement.click();
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 1 / 2');

        query('seating-plan-previous').nativeElement.click();
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 2 / 2');

        query('seating-plan-next').nativeElement.click();
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 1 / 2');
    });

    it('should not count hidden time and should not flip a page when the tab returns', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        await vi.advanceTimersByTimeAsync(5_000);
        fixture!.detectChanges();
        expect(progressValue()).toBe(25);

        visibilityState = 'hidden';
        document.dispatchEvent(new Event('visibilitychange'));
        await vi.advanceTimersByTimeAsync(30_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 1 / 2');

        visibilityState = 'visible';
        document.dispatchEvent(new Event('visibilitychange'));
        await vi.advanceTimersByTimeAsync(15_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 2 / 2');
    });

    it('should keep a manual pause after a visibility change', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        query('seating-plan-pause').nativeElement.click();
        fixture!.detectChanges();

        visibilityState = 'hidden';
        document.dispatchEvent(new Event('visibilitychange'));
        await vi.advanceTimersByTimeAsync(10_000);
        visibilityState = 'visible';
        document.dispatchEvent(new Event('visibilitychange'));
        await vi.advanceTimersByTimeAsync(20_000);
        fixture!.detectChanges();

        expect(query('seating-plan-pause').nativeElement.getAttribute('aria-pressed')).toBe('true');
        expect(text('seating-plan-page')).toBe('Page 1 / 2');
    });

    it('should pause and disable the controls while offline', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();

        expect(query('seating-plan-offline')).toBeTruthy();
        expect(query('seating-plan-pause').nativeElement.getAttribute('aria-pressed')).toBe('true');
        for (const testId of ['seating-plan-previous', 'seating-plan-pause', 'seating-plan-next']) {
            expect(query(testId).nativeElement.disabled).toBe(true);
        }

        await vi.advanceTimersByTimeAsync(20_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 1 / 2');
    });

    it('should refetch on reconnect and stay paused', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();

        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(query('seating-plan-offline')).toBeNull();
        expect(query('seating-plan-pause').nativeElement.getAttribute('aria-pressed')).toBe('true');

        await vi.advanceTimersByTimeAsync(20_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 1 / 2');
    });

    it('should keep the plan on screen while the refetch after a reconnect runs', async () => {
        await createComponent();
        const refetch = new Subject<ExamSupervisionSeatingPlan>();
        api.getSeatingPlan.mockReturnValue(refetch);
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();

        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(query('seating-plan-loading')).toBeNull();
        expect(query('seating-plan-header')).not.toBeNull();
    });

    it('should refresh the plan every 15 seconds while visible and update the shown entries', async () => {
        await createComponent();
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(1);
        api.getSeatingPlan.mockReturnValue(of({ ...planOf(1), roomName: 'New hall', entries: [{ label: 'New, Student', seat: 'A1' }] }));

        await vi.advanceTimersByTimeAsync(14_000);
        fixture!.detectChanges();
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(1);

        await vi.advanceTimersByTimeAsync(1_250);
        fixture!.detectChanges();
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(text('seating-plan-title')).toContain('New hall');
        expect(fixture!.debugElement.query(By.css('.seating-plan-identifier')).nativeElement.textContent.trim()).toBe('New, Student');
        expect(query('seating-plan-loading')).toBeNull();
    });

    it('should refresh an empty room so newly assigned students appear', async () => {
        api.getSeatingPlan.mockReturnValueOnce(of(planOf(0))).mockReturnValue(of(planOf(2)));
        await createComponent();
        expect(query('seating-plan-empty')).toBeTruthy();
        expect(query('seating-plan-back')).toBeNull();

        await vi.advanceTimersByTimeAsync(15_250);
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(query('seating-plan-empty')).toBeNull();
        expect(text('seating-plan-page')).toBe('Page 1 / 1');
    });

    it('should not refresh while hidden and refresh once when the tab becomes visible again', async () => {
        await createComponent();
        visibilityState = 'hidden';
        document.dispatchEvent(new Event('visibilitychange'));

        await vi.advanceTimersByTimeAsync(180_000);
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(1);

        visibilityState = 'visible';
        document.dispatchEvent(new Event('visibilitychange'));
        await vi.advanceTimersByTimeAsync(250);
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);

        await vi.advanceTimersByTimeAsync(1_000);
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
    });

    it('should keep refreshing while offline so a refused access still replaces the plan', async () => {
        await createComponent();
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        api.getSeatingPlan.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));

        await vi.advanceTimersByTimeAsync(15_250);
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(text('seating-plan-error')).toContain('You no longer have access. Ask an instructor.');
        expect(query('seating-plan-row')).toBeNull();
    });

    it('should keep the plan when the refetch after a reconnect fails with a server error', async () => {
        await createComponent();
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        api.getSeatingPlan.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(query('seating-plan-error')).toBeNull();
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]'))).toHaveLength(2);

        api.getSeatingPlan.mockReturnValue(of(planOf(1)));
        await vi.advanceTimersByTimeAsync(15_250);
        fixture!.detectChanges();
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(3);
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]'))).toHaveLength(1);
    });

    it('should ignore a refresh answer that arrives after the refetch of a reconnect', async () => {
        await createComponent();
        const refresh = new Subject<ExamSupervisionSeatingPlan>();
        api.getSeatingPlan.mockReturnValue(refresh);
        await vi.advanceTimersByTimeAsync(15_000);
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        api.getSeatingPlan.mockReturnValue(of(planOf(1)));
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]'))).toHaveLength(1);

        refresh.error(new HttpErrorResponse({ status: 404 }));
        fixture!.detectChanges();

        expect(query('seating-plan-error')).toBeNull();
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]'))).toHaveLength(1);
    });

    it('should not start another refresh while one is still running', async () => {
        await createComponent();
        const refresh = new Subject<ExamSupervisionSeatingPlan>();
        api.getSeatingPlan.mockReturnValue(refresh);

        await vi.advanceTimersByTimeAsync(15_000);
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);

        await vi.advanceTimersByTimeAsync(180_000);
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);

        refresh.next(planOf(1));
        refresh.complete();
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 1 / 1');
    });

    it('should not restart the page countdown when a refresh returns the same plan', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        await vi.advanceTimersByTimeAsync(5_000);
        fixture!.detectChanges();
        expect(progressValue()).toBe(25);

        query('seating-plan-pause').nativeElement.click();
        fixture!.detectChanges();
        await vi.advanceTimersByTimeAsync(10_000);
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(progressValue()).toBe(25);
    });

    it('should keep the countdown running across a refresh that returns the same plan', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        const rows = fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]')).map((row) => row.nativeElement);

        await vi.advanceTimersByTimeAsync(16_000);
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(progressValue()).toBe(80);
        expect(text('seating-plan-page')).toBe('Page 1 / 2');
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]')).map((row) => row.nativeElement)).toEqual(rows);

        await vi.advanceTimersByTimeAsync(4_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 2 / 2');
    });

    it('should swap a changed entry in place and keep the countdown running', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        const rows = fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]')).map((row) => row.nativeElement);
        const changed = planOf(230);
        changed.entries![1] = { label: 'Moved, Student', seat: '99' };
        api.getSeatingPlan.mockReturnValue(of(changed));

        await vi.advanceTimersByTimeAsync(16_000);
        fixture!.detectChanges();

        expect(progressValue()).toBe(80);
        expect(text('seating-plan-page')).toBe('Page 1 / 2');
        const after = fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]'));
        expect(after.map((row) => row.nativeElement)).toEqual(rows);
        expect(after.some((row) => row.nativeElement.textContent.includes('Moved, Student'))).toBe(true);

        await vi.advanceTimersByTimeAsync(4_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 2 / 2');
    });

    it('should keep the plan on screen while a refresh is running', async () => {
        await createComponent();
        const refresh = new Subject<ExamSupervisionSeatingPlan>();
        api.getSeatingPlan.mockReturnValue(refresh);

        await vi.advanceTimersByTimeAsync(15_000);
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(query('seating-plan-loading')).toBeNull();
        expect(query('seating-plan-header')).not.toBeNull();
    });

    it('should keep the plan when a refresh fails with a server error', async () => {
        await createComponent();
        api.getSeatingPlan.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

        await vi.advanceTimersByTimeAsync(15_250);
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(query('seating-plan-error')).toBeNull();
        expect(query('seating-plan-header')).not.toBeNull();

        api.getSeatingPlan.mockReturnValue(of(planOf(1)));
        await vi.advanceTimersByTimeAsync(15_000);
        fixture!.detectChanges();
        expect(api.getSeatingPlan).toHaveBeenCalledTimes(3);
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]'))).toHaveLength(1);
    });

    it('should show the room state when a refresh finds the room removed from the exam', async () => {
        await createComponent();
        api.getSeatingPlan.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));

        await vi.advanceTimersByTimeAsync(15_250);
        fixture!.detectChanges();

        expect(text('seating-plan-error')).toContain('This room is not part of the exam.');
    });

    it('should stop refreshing when the window is closed', async () => {
        await createComponent();
        fixture!.destroy();
        fixture = undefined;

        await vi.advanceTimersByTimeAsync(60_000);

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(1);
    });

    it('should keep the countdown when the refetch after a reconnect returns the same plan', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        await createComponent();
        await vi.advanceTimersByTimeAsync(10_000);
        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        expect(progressValue()).toBe(50);

        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(progressValue()).toBe(50);
    });

    it('should keep checking a room that was missing and show its plan once the room is back', async () => {
        await createComponent();
        api.getSeatingPlan.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
        await vi.advanceTimersByTimeAsync(15_250);
        fixture!.detectChanges();
        expect(text('seating-plan-error')).toContain('This room is not part of the exam.');

        api.getSeatingPlan.mockReturnValue(of(planOf(1)));
        await vi.advanceTimersByTimeAsync(15_000);
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(3);
        expect(query('seating-plan-error')).toBeNull();
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="seating-plan-row"]'))).toHaveLength(1);
    });

    it('should clamp the page to the last page when a refetch returns fewer pages', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(576)));
        await createComponent();
        await vi.advanceTimersByTimeAsync(80_000);
        fixture!.detectChanges();
        expect(text('seating-plan-page')).toBe('Page 5 / 6');

        connectionState.next(new ConnectionState(false, true));
        fixture!.detectChanges();
        api.getSeatingPlan.mockReturnValue(of(planOf(230)));
        connectionState.next(new ConnectionState(true, true));
        fixture!.detectChanges();

        expect(text('seating-plan-page')).toBe('Page 2 / 2');
    });

    it.each<[number, string]>([
        [403, 'You no longer have access. Ask an instructor.'],
        [404, 'This room is not part of the exam.'],
        [409, 'This exam does not belong to this course.'],
    ])('should render the %i state without a retry', async (status, message) => {
        api.getSeatingPlan.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));

        await createComponent();

        expect(text('seating-plan-error')).toContain(message);
        expect(query('seating-plan-retry')).toBeNull();
        expect(query('seating-plan-back')).toBeTruthy();
    });

    it('should offer a retry for a generic failure', async () => {
        api.getSeatingPlan.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValueOnce(of(planOf(2)));

        await createComponent();
        expect(text('seating-plan-error')).toContain('The seating plan could not be loaded.');
        const retry = query('seating-plan-retry');
        expect(retry).toBeTruthy();

        retry.nativeElement.click();
        fixture!.detectChanges();

        expect(api.getSeatingPlan).toHaveBeenCalledTimes(2);
        expect(query('seating-plan-error')).toBeNull();
        expect(text('seating-plan-page')).toBe('Page 1 / 1');
    });

    it('should leave a 401 to the global interceptor without an inline state', async () => {
        api.getSeatingPlan.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401 })));

        await createComponent();

        expect(query('seating-plan-error')).toBeNull();
        expect(query('seating-plan-loading')).toBeTruthy();
    });

    it('should render the empty state for a plan without entries', async () => {
        api.getSeatingPlan.mockReturnValue(of(planOf(0)));

        await createComponent();

        expect(query('seating-plan-empty')).toBeTruthy();
        expect(query('seating-plan-back')).toBeNull();
        expect(query('seating-plan-page')).toBeNull();
    });

    it('should clear the interval and the visibility listener on destroy', async () => {
        const clearIntervalSpy = vi.spyOn(globalThis, 'clearInterval');
        const removeEventListenerSpy = vi.spyOn(document, 'removeEventListener');
        await createComponent();

        fixture!.destroy();
        fixture = undefined;

        expect(clearIntervalSpy).toHaveBeenCalled();
        expect(removeEventListenerSpy).toHaveBeenCalledWith('visibilitychange', expect.any(Function));
    });
});
