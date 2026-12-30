import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { NEVER, Subject, of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxPolicySuggestionApi } from 'app/openapi/api/sandbox-policy-suggestion-api';
import { SandboxPolicySuggestionLoop } from 'app/openapi/model/sandbox-policy-suggestion-loop';
import {
    DEFAULT_ROUNDS,
    LOOP_POLL_INTERVAL,
    LOOP_POLL_REQUEST_TIMEOUT,
    SandboxPolicySuggestionLoopComponent,
} from 'app/sandbox/manage/policy-suggestion/sandbox-policy-suggestion-loop.component';

const PREFIX = 'artemisApp.sandbox.suggestion.loop';
const EXERCISE_ID = 42;
const STARTED_AT = '2026-12-15T10:00:00Z';

/** The options of a request whose failure the component shows itself. */
const OWN_ERRORS = expect.objectContaining({ context: expect.any(HttpContext) });

const running = (extra: Partial<SandboxPolicySuggestionLoop> = {}): SandboxPolicySuggestionLoop => ({
    state: 'RUNNING',
    step: 'SUGGESTING',
    round: 1,
    maxRounds: 3,
    startedAt: STARTED_AT,
    startedBy: 'instructor1',
    rounds: [{ round: 1 }],
    ...extra,
});

const SAVED_ROUND = { round: 1, baseCommitHash: 'a'.repeat(40), blockedAccesses: 2, testsWithAccess: 1, changedPolicies: 1, savedCommitHash: 'b'.repeat(40) };

const refused = (status: number, body: object = {}) => throwError(() => new HttpErrorResponse({ status, error: body }));

/** The protected members the template calls. */
type Handlers = {
    load(): void;
    start(): void;
    stop(): void;
};

describe('SandboxPolicySuggestionLoopComponent', () => {
    let fixture: ComponentFixture<SandboxPolicySuggestionLoopComponent>;
    let comp: SandboxPolicySuggestionLoopComponent;
    let handlers: Handlers;
    let progressed: ReturnType<typeof vi.fn<() => void>>;
    let suggestionApi: {
        getPolicySuggestionLoop: ReturnType<typeof vi.fn>;
        startPolicySuggestionLoop: ReturnType<typeof vi.fn>;
        stopPolicySuggestionLoop: ReturnType<typeof vi.fn>;
    };

    beforeEach(() => {
        vi.useFakeTimers();
        suggestionApi = {
            // The server answers without content while the exercise has no application.
            getPolicySuggestionLoop: vi.fn().mockReturnValue(of(null)),
            startPolicySuggestionLoop: vi.fn().mockReturnValue(of(running())),
            stopPolicySuggestionLoop: vi.fn().mockReturnValue(of(running({ stopRequested: true }))),
        };
        TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: SandboxPolicySuggestionApi, useValue: suggestionApi },
            ],
        });
        fixture = TestBed.createComponent(SandboxPolicySuggestionLoopComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        progressed = vi.fn<() => void>();
        comp.progressed.subscribe(progressed);
        fixture.componentRef.setInput('exerciseId', EXERCISE_ID);
        fixture.componentRef.setInput('startAllowed', true);
    });

    afterEach(() => {
        fixture.destroy();
        vi.useRealTimers();
    });

    function open(): void {
        fixture.componentRef.setInput('active', true);
        fixture.detectChanges();
    }

    function element(testId: string): HTMLElement | null {
        return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(`[data-testid="${testId}"]`);
    }

    function startButton(): HTMLButtonElement {
        return element('sandbox-loop-start') as HTMLButtonElement;
    }

    function confirm(): void {
        comp.confirmed.set(true);
        fixture.detectChanges();
    }

    function advance(): void {
        vi.advanceTimersByTime(LOOP_POLL_INTERVAL);
        fixture.detectChanges();
    }

    it('reads nothing while the dialog is closed and offers an application once it is open', () => {
        fixture.detectChanges();
        expect(suggestionApi.getPolicySuggestionLoop).not.toHaveBeenCalled();

        open();

        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledExactlyOnceWith(EXERCISE_ID, OWN_ERRORS);
        expect(element('sandbox-loop')).toBeNull();
        expect(element('sandbox-loop-offer')).not.toBeNull();
        expect(element('sandbox-loop-warning')?.textContent).toContain(`${PREFIX}.offer.warningTitle`);
        expect(comp.maxRounds()).toBe(DEFAULT_ROUNDS);
        expect(comp.running()).toBe(false);
    });

    it('starts only after the instructor confirmed that every round sends the solution and saves without a review', () => {
        open();
        expect(startButton().disabled).toBe(true);
        handlers.start();
        expect(suggestionApi.startPolicySuggestionLoop).not.toHaveBeenCalled();

        confirm();
        comp.maxRounds.set(5);
        fixture.detectChanges();
        startButton().click();
        fixture.detectChanges();

        expect(suggestionApi.startPolicySuggestionLoop).toHaveBeenCalledExactlyOnceWith(EXERCISE_ID, 5, OWN_ERRORS);
        expect(comp.running()).toBe(true);
        // The dialog reads the suggestion the application started.
        expect(progressed).toHaveBeenCalledOnce();
        expect(element('sandbox-loop-running')?.textContent).toContain(`${PREFIX}.step.SUGGESTING`);
        // The confirmation is asked again for the next application.
        expect(comp.confirmed()).toBe(false);
        expect(element('sandbox-loop-offer')).toBeNull();
    });

    it('offers no start while the dialog does not allow one', () => {
        fixture.componentRef.setInput('startAllowed', false);
        open();
        confirm();

        expect(startButton().disabled).toBe(true);
        expect(element('sandbox-loop-not-now')).not.toBeNull();
    });

    it('shows that the blocked accesses of a round were not counted when its solution build ran no tests', () => {
        const { blockedAccesses: _, ...uncounted } = SAVED_ROUND;
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ step: 'WAITING_FOR_BUILDS', rounds: [uncounted] })));
        open();

        expect(element('sandbox-loop-round-blocked-unknown')?.textContent).toContain(`${PREFIX}.blockedUnknown`);
        // No count is shown, so the round does not claim that no access was blocked.
        expect(element('sandbox-loop-round')?.textContent).not.toMatch(/loop\.blocked\.(one|other)/);
    });

    it('asks how far a running application is until it ends, and reports each saved change and the end', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        open();
        expect(comp.running()).toBe(true);

        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ step: 'WAITING_FOR_BUILDS', rounds: [SAVED_ROUND] })));
        advance();
        expect(progressed).toHaveBeenCalledOnce();
        expect(element('sandbox-loop-round')?.textContent).toContain(`${PREFIX}.saved`);

        // A poll that shows nothing new reports nothing.
        advance();
        expect(progressed).toHaveBeenCalledOnce();

        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ state: 'FINISHED', step: undefined, outcome: 'NO_BLOCKED_ACCESS', rounds: [SAVED_ROUND] })));
        advance();

        expect(progressed).toHaveBeenCalledTimes(2);
        expect(comp.running()).toBe(false);
        expect(element('sandbox-loop-ended')?.textContent).toContain(`${PREFIX}.outcome.NO_BLOCKED_ACCESS`);
        // It no longer asks, and offers another application.
        advance();
        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(4);
        expect(element('sandbox-loop-offer')).not.toBeNull();
    });

    it('calls the round after the last allowed save a final check, because it saves nothing', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ round: 4, rounds: [SAVED_ROUND, { round: 4 }] })));
        open();

        expect(element('sandbox-loop-running')?.textContent).toContain(`${PREFIX}.finalCheck`);
        const rounds = (fixture.nativeElement as HTMLElement).querySelectorAll('[data-testid="sandbox-loop-round"]');
        expect(rounds[0].textContent).toContain(`${PREFIX}.round`);
        expect(rounds[1].textContent).toContain(`${PREFIX}.checkRound`);
    });

    it('shows why the suggestion of a failed application failed', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ state: 'FAILED', step: undefined, outcome: 'SUGGESTION_FAILED', failure: 'INVALID_ANSWER' })));
        open();

        const ended = element('sandbox-loop-ended')?.textContent;
        expect(ended).toContain(`${PREFIX}.ended.FAILED`);
        expect(ended).toContain(`${PREFIX}.outcome.SUGGESTION_FAILED`);
        expect(ended).toContain('artemisApp.sandbox.suggestion.failed.INVALID_ANSWER');
    });

    it('warns when an application finished with blocked accesses left that nothing can allow', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ state: 'FINISHED', step: undefined, outcome: 'NOTHING_TO_ALLOW', rounds: [{ round: 1 }] })));
        open();

        expect(comp.endSeverity()).toBe('warn');
        expect(element('sandbox-loop-ended')?.textContent).toContain(`${PREFIX}.outcome.NOTHING_TO_ALLOW`);
    });

    it('reports success when an application finished without blocked accesses', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ state: 'FINISHED', step: undefined, outcome: 'NO_BLOCKED_ACCESS', rounds: [{ round: 1 }] })));
        open();

        expect(comp.endSeverity()).toBe('success');
    });

    it('asks for a review when an application stopped at a suggestion with warnings', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ state: 'STOPPED', step: undefined, outcome: 'REVIEW_NEEDED', rounds: [{ round: 1 }] })));
        open();

        const ended = element('sandbox-loop-ended')?.textContent;
        expect(comp.endSeverity()).toBe('warn');
        expect(ended).toContain(`${PREFIX}.ended.STOPPED`);
        expect(ended).toContain(`${PREFIX}.outcome.REVIEW_NEEDED`);
    });

    it('stops a running application before its next step', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        open();

        (element('sandbox-loop-stop') as HTMLButtonElement).click();
        fixture.detectChanges();

        expect(suggestionApi.stopPolicySuggestionLoop).toHaveBeenCalledExactlyOnceWith(EXERCISE_ID, STARTED_AT, OWN_ERRORS);
        expect(element('sandbox-loop-running')?.textContent).toContain(`${PREFIX}.stopping`);
        expect(element('sandbox-loop-stop')).toBeNull();
        // It still runs until it stopped, so the component keeps asking.
        expect(comp.running()).toBe(true);
        advance();
        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(2);
    });

    it('keeps asking after a refused stop, because the application continues', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        suggestionApi.stopPolicySuggestionLoop.mockReturnValue(refused(500));
        open();

        handlers.stop();
        fixture.detectChanges();

        expect(element('sandbox-loop-failure')?.textContent).toContain(`${PREFIX}.stopFailed`);
        advance();
        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(2);
    });

    it('shows the application another instructor started meanwhile when the server refuses a second one', () => {
        suggestionApi.startPolicySuggestionLoop.mockReturnValue(refused(409, { message: 'error.sandboxSuggestionLoopRunning' }));
        open();
        confirm();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ startedBy: 'instructor2' })));

        handlers.start();
        fixture.detectChanges();

        expect(element('sandbox-loop-failure')?.textContent).toContain('error.sandboxSuggestionLoopRunning');
        expect(comp.running()).toBe(true);
        expect(comp.loop()?.startedBy).toBe('instructor2');
    });

    it.each([0, 502, 504])('reads the application instead of reporting a failure when a start gets no answer of the server (%s)', (status) => {
        suggestionApi.startPolicySuggestionLoop.mockReturnValue(refused(status));
        open();
        confirm();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));

        handlers.start();
        fixture.detectChanges();

        expect(comp.failure()).toBeUndefined();
        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(2);
        expect(comp.running()).toBe(true);
    });

    it('shows a refused start with the explanation of the server', () => {
        suggestionApi.startPolicySuggestionLoop.mockReturnValue(refused(503, { message: 'error.sandboxSuggestionLoopBusy' }));
        open();
        confirm();

        handlers.start();
        fixture.detectChanges();

        expect(element('sandbox-loop-failure')?.textContent).toContain('error.sandboxSuggestionLoopBusy');
        expect(comp.running()).toBe(false);
        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledOnce();
    });

    it('offers Retry after several failed polls and reads the application again', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        open();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(refused(500));

        advance();
        advance();
        expect(element('sandbox-loop-load-failed')).toBeNull();
        advance();
        expect(element('sandbox-loop-load-failed')).not.toBeNull();
        advance();
        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(4);

        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        (element('sandbox-loop-reload') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(element('sandbox-loop-load-failed')).toBeNull();
        expect(element('sandbox-loop-running')).not.toBeNull();
    });

    it('asks again when a question how far the application is gets no answer', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        open();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(NEVER);

        vi.advanceTimersByTime(LOOP_POLL_INTERVAL + LOOP_POLL_REQUEST_TIMEOUT);
        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(2);
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ step: 'WAITING_FOR_BUILDS' })));
        advance();

        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(3);
        expect(element('sandbox-loop-running')?.textContent).toContain(`${PREFIX}.step.WAITING_FOR_BUILDS`);
    });

    it('tells the dialog once about an application that saved or ended before the dialog read it, and not again for the same state', () => {
        const ended = running({ state: 'FINISHED', step: undefined, outcome: 'NO_BLOCKED_ACCESS', rounds: [SAVED_ROUND] });
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(ended));
        open();
        expect(progressed).toHaveBeenCalledOnce();

        fixture.componentRef.setInput('active', false);
        fixture.detectChanges();
        open();
        expect(progressed).toHaveBeenCalledOnce();

        // Another instructor's application took its place meanwhile.
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ startedAt: '2026-12-15T11:00:00Z', startedBy: 'instructor2' })));
        handlers.load();
        fixture.detectChanges();
        expect(progressed).toHaveBeenCalledTimes(2);
    });

    it('does not tell the dialog about a running application that saved nothing yet when it reads it first', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        open();

        expect(progressed).not.toHaveBeenCalled();
    });

    it('offers Retry when reading the application gets no answer', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(NEVER);
        open();

        vi.advanceTimersByTime(LOOP_POLL_REQUEST_TIMEOUT);
        fixture.detectChanges();

        expect(element('sandbox-loop-load-failed')).not.toBeNull();
    });

    it('reads the application when a start gets no answer at all', () => {
        suggestionApi.startPolicySuggestionLoop.mockReturnValue(NEVER);
        open();
        confirm();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));

        handlers.start();
        expect(comp.busy()).toBe(true);
        vi.advanceTimersByTime(LOOP_POLL_REQUEST_TIMEOUT);
        fixture.detectChanges();

        expect(comp.busy()).toBe(false);
        expect(comp.failure()).toBeUndefined();
        expect(comp.running()).toBe(true);
    });

    it('asks for a new confirmation after an application whose start got no answer has ended', () => {
        suggestionApi.startPolicySuggestionLoop.mockReturnValue(NEVER);
        open();
        confirm();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));

        handlers.start();
        expect(comp.confirmed()).toBe(false);
        vi.advanceTimersByTime(LOOP_POLL_REQUEST_TIMEOUT);
        fixture.detectChanges();
        expect(comp.running()).toBe(true);

        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ state: 'FINISHED', step: undefined, outcome: 'NO_BLOCKED_ACCESS', rounds: [SAVED_ROUND] })));
        advance();

        expect(comp.running()).toBe(false);
        expect(comp.confirmed()).toBe(false);
        expect(comp.canStart()).toBe(false);
        expect(startButton().disabled).toBe(true);
    });

    it('says that a stop without an answer is not confirmed, and clears that once the application shows it stops', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        suggestionApi.stopPolicySuggestionLoop.mockReturnValue(NEVER);
        open();

        handlers.stop();
        vi.advanceTimersByTime(LOOP_POLL_REQUEST_TIMEOUT);
        fixture.detectChanges();

        expect(comp.busy()).toBe(false);
        expect(element('sandbox-loop-failure')?.textContent).toContain(`${PREFIX}.stopUnconfirmed`);
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running({ stopRequested: true })));
        advance();
        expect(element('sandbox-loop-failure')).toBeNull();
        expect(element('sandbox-loop-running')?.textContent).toContain(`${PREFIX}.stopping`);
    });

    it('lets the answer to a start that was superseded change neither the buttons nor the confirmation', () => {
        const late = new Subject<SandboxPolicySuggestionLoop>();
        suggestionApi.startPolicySuggestionLoop.mockReturnValue(late);
        open();
        confirm();
        handlers.start();

        // The dialog is closed and opened again; the instructor confirms again for a new start.
        fixture.componentRef.setInput('active', false);
        fixture.detectChanges();
        open();
        confirm();
        suggestionApi.startPolicySuggestionLoop.mockReturnValue(NEVER);
        handlers.start();
        expect(comp.busy()).toBe(true);
        // A start consumes the confirmation when it is sent; the instructor confirms again while it waits for its answer.
        expect(comp.confirmed()).toBe(false);
        comp.confirmed.set(true);
        late.next(running());
        fixture.detectChanges();

        expect(comp.busy()).toBe(true);
        expect(comp.confirmed()).toBe(true);
        expect(progressed).not.toHaveBeenCalled();
    });

    it('reads the application again when the dialog asks it to', () => {
        open();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));

        comp.reload();
        fixture.detectChanges();

        expect(comp.running()).toBe(true);
        expect(element('sandbox-loop-stop')).not.toBeNull();
    });

    it('stops asking when the dialog closes and ignores an answer that arrives afterwards', () => {
        const answer = new Subject<SandboxPolicySuggestionLoop>();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(answer);
        open();

        fixture.componentRef.setInput('active', false);
        fixture.detectChanges();
        answer.next(running());
        fixture.detectChanges();

        expect(comp.loop()).toBeUndefined();
        expect(comp.running()).toBe(false);
        advance();
        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledOnce();
    });

    it('reads the application of another exercise when the dialog shows it', () => {
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(running()));
        open();
        suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(null));

        fixture.componentRef.setInput('exerciseId', 7);
        fixture.detectChanges();

        expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenLastCalledWith(7, OWN_ERRORS);
        expect(comp.loop()).toBeUndefined();
        expect(comp.running()).toBe(false);
    });
});
