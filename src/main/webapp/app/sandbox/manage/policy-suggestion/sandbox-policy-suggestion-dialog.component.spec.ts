import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { NEVER, Observable, Subject, of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { SandboxApi } from 'app/openapi/api/sandbox-api';
import { SandboxPolicySuggestionApi } from 'app/openapi/api/sandbox-policy-suggestion-api';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { SandboxPolicySuggestion } from 'app/openapi/model/sandbox-policy-suggestion';
import { SandboxReviewDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-review-dialog.component';
import {
    POLL_INTERVAL,
    POLL_REQUEST_TIMEOUT,
    REQUEST_TIMEOUT,
    SAVE_REQUEST_TIMEOUT,
    SandboxPolicySuggestionDialogComponent,
} from 'app/sandbox/manage/policy-suggestion/sandbox-policy-suggestion-dialog.component';
import { LOOP_POLL_INTERVAL, SandboxPolicySuggestionLoopComponent } from 'app/sandbox/manage/policy-suggestion/sandbox-policy-suggestion-loop.component';
import { SandboxPolicySuggestionLoop } from 'app/openapi/model/sandbox-policy-suggestion-loop';

const PREFIX = 'artemisApp.sandbox.suggestion';
const HASH = 'a'.repeat(40);
const EXERCISE_ID = 42;

/** The options of a request whose failure the dialog shows itself. */
const OWN_ERRORS = expect.objectContaining({ context: expect.any(HttpContext) });

const CHANGE: SandboxPolicyChange = {
    baseCommitHash: HASH,
    policies: [
        {
            previousPolicyPath: 'test/SecurityPolicy.yaml',
            document: { policyPath: 'test/SecurityPolicy.yaml', testClasses: ['de.example.SortingTest'] },
            assignedTests: ['de.example.SortingTest#sorts'],
        },
        { document: { policyPath: 'test/SecurityPolicy2.yaml', testClasses: ['de.example.SortingTest'] }, assignedTests: ['de.example.SortingTest#readsInput'] },
    ],
    removedPolicyPaths: [],
};

const running = (state: SandboxPolicySuggestion['state'] = 'COLLECTING'): SandboxPolicySuggestion => ({ state, startedAt: '2026-12-08T10:00:00Z' });

const succeeded = (extra: Partial<SandboxPolicySuggestion> = {}): SandboxPolicySuggestion => ({
    state: 'SUCCEEDED',
    startedAt: '2026-12-08T10:00:00Z',
    baseCommitHash: HASH,
    builds: [
        { build: 'TEMPLATE', available: true, commitHash: 'b'.repeat(40), testCases: 3, failedTestCases: 3 },
        {
            build: 'SOLUTION',
            available: true,
            commitHash: 'c'.repeat(40),
            testCases: 3,
            failedTestCases: 2,
            violations: [
                { test: 'de.example.SortingTest#readsInput', category: 'FILE', action: 'read', resource: 'data/input.txt', caller: 'de.example.Sorter.load' },
                { test: 'de.example.SortingTest#exits', category: 'OTHER', action: 'terminate the JVM' },
            ],
        },
    ],
    tests: [
        {
            test: 'de.example.SortingTest#readsInput',
            policyPaths: ['test/SecurityPolicy2.yaml'],
            accesses: [
                { category: 'FILE', resource: 'data/input.txt', actions: ['read'], reason: 'The solution reads the numbers from this file.' },
                { category: 'THREAD', resource: 'java.lang.Thread', actions: ['create'], maxThreads: 2, reason: 'Sorting runs in two threads.' },
            ],
        },
        { test: 'de.example.SortingTest#sorts', policyPaths: ['test/SecurityPolicy.yaml'] },
    ],
    findings: [{ test: 'de.example.SortingTest#exits', access: 'terminate the JVM', verdict: 'CANNOT_BE_ALLOWED', explanation: 'Remove the call of System.exit.' }],
    change: CHANGE,
    assignmentChanges: [
        { entry: 'de.example.SortingTest#readsInput', policyPath: 'test/SecurityPolicy2.yaml', assigned: true },
        { entry: 'de.example.SortingTest', policyPath: 'test/SecurityPolicy.yaml', assigned: false },
    ],
    ...extra,
});

const PREVIEW: SandboxPolicyPreview = {
    verdict: 'COMPATIBLE',
    frameworkVersion: '2.2.1',
    files: [
        { path: 'test/SecurityPolicy.yaml', previousPath: 'test/SecurityPolicy.yaml', before: 'a: 1\n', after: 'a: 2\n' },
        { path: 'test/SecurityPolicy2.yaml', after: 'b: 1\n' },
        { path: 'test/de/example/SortingTest.java', previousPath: 'test/de/example/SortingTest.java', before: 'class A {}\n', after: 'class B {}\n' },
    ],
};

const refused = (status: number, body: object = {}) => throwError(() => new HttpErrorResponse({ status, error: body }));

/** The change as the review sends it. */
const SENT: SandboxPolicyChange = { ...CHANGE, commitMessage: 'Allow reading the input' };
const PROCESSING_FAILED = { message: 'error.sandboxProcessingFailed' };

/** The protected members the template calls. */
type Handlers = {
    load(): void;
    start(): void;
    review(): void;
    save(commitMessage: string): void;
    resumeProcessing(): void;
};

describe('SandboxPolicySuggestionDialogComponent', () => {
    let fixture: ComponentFixture<SandboxPolicySuggestionDialogComponent>;
    let comp: SandboxPolicySuggestionDialogComponent;
    let handlers: Handlers;
    let suggestionApi: {
        getPolicySuggestion: ReturnType<typeof vi.fn>;
        startPolicySuggestion: ReturnType<typeof vi.fn>;
        previewSuggestedPolicies: ReturnType<typeof vi.fn>;
        saveSuggestedPolicies: ReturnType<typeof vi.fn>;
        getPolicySuggestionLoop: ReturnType<typeof vi.fn>;
        startPolicySuggestionLoop: ReturnType<typeof vi.fn>;
        stopPolicySuggestionLoop: ReturnType<typeof vi.fn>;
    };

    let sandboxApi: { resumeProcessing: ReturnType<typeof vi.fn> };

    function configure(): void {
        TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: SandboxPolicySuggestionApi, useValue: suggestionApi },
                { provide: SandboxApi, useValue: sandboxApi },
            ],
        });
    }

    function create(): void {
        fixture = TestBed.createComponent(SandboxPolicySuggestionDialogComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        fixture.componentRef.setInput('exerciseId', EXERCISE_ID);
    }

    beforeEach(() => {
        vi.useFakeTimers();
        suggestionApi = {
            // The server answers without content while no suggestion was made.
            getPolicySuggestion: vi.fn().mockReturnValue(of(null)),
            startPolicySuggestion: vi.fn().mockReturnValue(of(running())),
            // The change of a suggestion goes through its own preview and save, which refuse it once the tests repository changed.
            previewSuggestedPolicies: vi.fn().mockReturnValue(of(PREVIEW)),
            saveSuggestedPolicies: vi.fn().mockReturnValue(of({ commitHash: 'd'.repeat(40) })),
            // The exercise has no automatic application of suggestions unless a test says so.
            getPolicySuggestionLoop: vi.fn().mockReturnValue(of(null)),
            startPolicySuggestionLoop: vi.fn(),
            stopPolicySuggestionLoop: vi.fn(),
        };
        sandboxApi = { resumeProcessing: vi.fn().mockReturnValue(of({})) };
        configure();
        create();
    });

    afterEach(() => {
        fixture.destroy();
        vi.useRealTimers();
    });

    function open(): void {
        comp.visible.set(true);
        fixture.detectChanges();
    }

    function openWith(suggestion: SandboxPolicySuggestion): void {
        suggestionApi.getPolicySuggestion.mockReturnValue(of(suggestion));
        open();
    }

    function root(): Document {
        return (fixture.nativeElement as HTMLElement).ownerDocument;
    }

    function element(testId: string): HTMLElement | null {
        return root().querySelector<HTMLElement>(`[data-testid="${testId}"]`);
    }

    function button(testId: string): HTMLButtonElement {
        return element(testId) as HTMLButtonElement;
    }

    /** Reviews the suggestion that is shown and saves its change. */
    function reviewAndSave(): void {
        handlers.review();
        handlers.save('Allow reading the input');
        fixture.detectChanges();
    }

    it('sends nothing until the instructor starts the suggestion, and says that the solution is sent', () => {
        open();

        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledExactlyOnceWith(EXERCISE_ID, OWN_ERRORS);
        const options = suggestionApi.getPolicySuggestion.mock.calls[0][1] as { context: HttpContext };
        expect(options.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(comp.view()).toBe('intro');
        expect(element('sandbox-suggestion-sends')?.textContent).toContain(`${PREFIX}.intro.sendsTitle`);
        // The body says what is sent and that long parts are shortened, not only the heading.
        expect(element('sandbox-suggestion-sends')?.textContent).toMatch(new RegExp(`${PREFIX.replaceAll('.', '\\.')}\\.intro\\.sends(?!Title)`));
        expect(element('sandbox-suggestion-sends-again')).toBeNull();
        expect(suggestionApi.startPolicySuggestion).not.toHaveBeenCalled();

        button('sandbox-suggestion-start').click();
        fixture.detectChanges();

        expect(suggestionApi.startPolicySuggestion).toHaveBeenCalledExactlyOnceWith(EXERCISE_ID, OWN_ERRORS);
        expect(comp.view()).toBe('running');
        expect(element('sandbox-suggestion-running')?.textContent).toContain(`${PREFIX}.running.COLLECTING`);
        expect(element('sandbox-suggestion-start')).toBeNull();
        expect(element('sandbox-suggestion-sends-again')).toBeNull();
    });

    it('says what another suggestion reads and sends, as the intro does, wherever one can be started', () => {
        // The instructor may never have seen the first dialog, because someone else made the suggestion that is shown.
        // Each text on its own: a key that another one contains, like intro.reads in intro.readsTitle, must appear as itself.
        const escaped = PREFIX.replaceAll('.', '\\.');
        const disclosure = [`${escaped}\\.sendsAgain`, `${escaped}\\.intro\\.readsTitle`, `${escaped}\\.intro\\.reads(?!Title)`, `${escaped}\\.intro\\.sends(?!Title)`].map(
            (pattern) => new RegExp(pattern),
        );
        openWith(succeeded());
        for (const text of disclosure) {
            expect(element('sandbox-suggestion-sends-again')?.textContent).toMatch(text);
        }

        comp.visible.set(false);
        fixture.detectChanges();
        openWith({ state: 'FAILED', failure: 'MODEL_FAILED' });
        for (const text of disclosure) {
            expect(element('sandbox-suggestion-sends-again')?.textContent).toMatch(text);
        }
    });

    it('asks how far a running suggestion is until it has ended', () => {
        openWith(running('COLLECTING'));
        expect(comp.view()).toBe('running');

        suggestionApi.getPolicySuggestion.mockReturnValue(of(running('ASKING_MODEL')));
        vi.advanceTimersByTime(POLL_INTERVAL);
        fixture.detectChanges();
        expect(element('sandbox-suggestion-running')?.textContent).toContain(`${PREFIX}.running.ASKING_MODEL`);

        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded()));
        vi.advanceTimersByTime(POLL_INTERVAL);
        fixture.detectChanges();
        expect(comp.view()).toBe('succeeded');
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(3);

        vi.advanceTimersByTime(10 * POLL_INTERVAL);
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(3);
    });

    it('stops asking once the dialog is closed, and reads the suggestion again when it is opened', () => {
        openWith(running());

        comp.visible.set(false);
        fixture.detectChanges();
        vi.advanceTimersByTime(10 * POLL_INTERVAL);
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledOnce();

        openWith(succeeded());
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
        expect(comp.view()).toBe('succeeded');
    });

    it('ignores an answer that arrives after the dialog was closed', () => {
        const pending = new Subject<SandboxPolicySuggestion>();
        suggestionApi.getPolicySuggestion.mockReturnValue(pending);
        open();
        expect(comp.view()).toBe('loading');

        comp.visible.set(false);
        fixture.detectChanges();
        pending.next(running());

        expect(comp.suggestion()).toBeUndefined();
        vi.advanceTimersByTime(10 * POLL_INTERVAL);
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledOnce();
    });

    it('keeps asking after a failed request, and offers to retry once several have failed', () => {
        openWith(running());
        suggestionApi.getPolicySuggestion.mockReturnValue(refused(503));

        vi.advanceTimersByTime(2 * POLL_INTERVAL);
        fixture.detectChanges();
        expect(comp.view()).toBe('running');

        vi.advanceTimersByTime(POLL_INTERVAL);
        fixture.detectChanges();
        expect(comp.view()).toBe('loadFailed');
        vi.advanceTimersByTime(10 * POLL_INTERVAL);
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(4);

        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded()));
        button('sandbox-suggestion-reload').click();
        fixture.detectChanges();
        expect(comp.view()).toBe('succeeded');
    });

    it('offers to retry if the suggestion cannot be loaded', () => {
        suggestionApi.getPolicySuggestion.mockReturnValue(refused(500));
        open();

        expect(comp.view()).toBe('loadFailed');
        expect(element('sandbox-suggestion-load-failed')?.textContent).toContain(`${PREFIX}.loadFailed`);
        expect(element('sandbox-suggestion-start')).toBeNull();
    });

    it('lists the warnings of a suggestion above what each test needs', () => {
        openWith(succeeded({ warnings: ['de.example.SortingTest: The command "bash" starts a shell.', 'de.example.SortingTest: The package "sun.misc" belongs to the JDK.'] }));

        const warnings = element('sandbox-suggestion-warnings');
        expect(warnings?.textContent).toContain(`${PREFIX}.warnings`);
        expect(Array.from(warnings?.querySelectorAll('li') ?? []).map((item) => item.textContent?.trim())).toEqual([
            'de.example.SortingTest: The command "bash" starts a shell.',
            'de.example.SortingTest: The package "sun.misc" belongs to the JDK.',
        ]);
        expect(warnings?.compareDocumentPosition(element('sandbox-suggestion-tests')!)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
    });

    it('shows no warning for a suggestion without warnings', () => {
        openWith(succeeded());

        expect(element('sandbox-suggestion-tests')).not.toBeNull();
        expect(element('sandbox-suggestion-warnings')).toBeNull();
    });

    it('lists what each test needs with the reason, what stays blocked and the builds that were read', () => {
        openWith(succeeded({ inputTruncated: true }));

        const tests = Array.from(root().querySelectorAll('[data-testid="sandbox-suggestion-test"]'));
        // A test that needs no access keeps the restrictive default and is not listed.
        expect(tests).toHaveLength(1);
        expect(tests[0].textContent).toContain('de.example.SortingTest.readsInput');
        expect(tests[0].textContent).toContain('data/input.txt');
        expect(tests[0].textContent).toContain('The solution reads the numbers from this file.');
        expect(tests[0].textContent).toContain(`${PREFIX}.category.THREAD`);
        const tags = Array.from(tests[0].querySelectorAll('tumaet-ui-tag')).map((tag) => tag.textContent?.trim());
        expect(tags).toEqual([
            'test/SecurityPolicy2.yaml',
            'artemisApp.sandbox.editor.resources.granted.read',
            'artemisApp.sandbox.editor.resources.granted.create',
            `${PREFIX}.tests.maxThreads.other`,
        ]);

        const findings = element('sandbox-suggestion-findings');
        expect(findings?.textContent).toContain('de.example.SortingTest.exits');
        expect(findings?.textContent).toContain(`${PREFIX}.findings.verdict.CANNOT_BE_ALLOWED`);
        expect(findings?.textContent).toContain('Remove the call of System.exit.');

        const builds = Array.from(root().querySelectorAll('[data-testid="sandbox-suggestion-build"]'));
        expect(builds).toHaveLength(2);
        expect(builds[1].textContent).toContain('de.example.SortingTest.readsInput');
        expect(builds[1].textContent).toContain('terminate the JVM');
        expect(comp.blockedAccesses()).toBe(2);

        expect(element('sandbox-suggestion-truncated')).not.toBeNull();
        expect(element('sandbox-suggestion-no-solution-build')).toBeNull();
        expect(element('sandbox-suggestion-outdated')).toBeNull();
        expect(element('sandbox-suggestion-no-change')).toBeNull();
        expect(button('sandbox-suggestion-review').disabled).toBe(false);
    });

    it('says that nothing is to be saved if the policies already allow everything, and that the solution was not built', () => {
        openWith(
            succeeded({
                change: undefined,
                assignmentChanges: [],
                tests: [],
                findings: [],
                builds: [
                    { build: 'TEMPLATE', available: true, testCases: 1, failedTestCases: 0 },
                    { build: 'SOLUTION', available: false },
                ],
            }),
        );

        expect(element('sandbox-suggestion-no-change')).not.toBeNull();
        expect(element('sandbox-suggestion-no-change')?.textContent).toContain(`${PREFIX}.noChange`);
        expect(element('sandbox-suggestion-no-change')?.textContent).not.toContain(`${PREFIX}.noChangeBlocked`);
        expect(element('sandbox-suggestion-no-accesses')).not.toBeNull();
        expect(element('sandbox-suggestion-findings')).toBeNull();
        expect(element('sandbox-suggestion-no-solution-build')?.textContent).toContain(`${PREFIX}.builds.solutionMissing`);
        const builds = Array.from(root().querySelectorAll('[data-testid="sandbox-suggestion-build"]'));
        expect(builds[0].textContent).toContain(`${PREFIX}.builds.result`);
        expect(builds[1].textContent).toContain(`${PREFIX}.builds.none`);
        expect(element('sandbox-suggestion-review')).toBeNull();
        expect(comp.canReview()).toBe(false);
    });

    it('warns that nothing is to be saved while accesses that cannot be allowed stay blocked', () => {
        openWith(succeeded({ change: undefined, assignmentChanges: [], tests: [] }));

        const noChange = element('sandbox-suggestion-no-change');
        expect(noChange?.textContent).toContain(`${PREFIX}.noChangeBlocked`);
        expect(element('sandbox-suggestion-findings')).not.toBeNull();
    });

    it('names a build that failed before the tests ran, because it shows no blocked access', () => {
        openWith(
            succeeded({
                builds: [
                    { build: 'TEMPLATE', available: true, buildFailed: true, commitHash: 'b'.repeat(40), testCases: 0, failedTestCases: 0 },
                    { build: 'SOLUTION', available: true, buildFailed: true, commitHash: 'c'.repeat(40), testCases: 0, failedTestCases: 0 },
                ],
            }),
        );

        const builds = Array.from(root().querySelectorAll('[data-testid="sandbox-suggestion-build"]'));
        expect(builds[0].textContent).toContain(`${PREFIX}.builds.failed`);
        expect(builds[1].textContent).toContain(`${PREFIX}.builds.failed`);
        expect(builds[1].textContent).not.toContain(`${PREFIX}.builds.result`);
        expect(comp.solutionBuildProblem()).toBe('solutionFailed');
        expect(element('sandbox-suggestion-no-solution-build')?.textContent).toContain(`${PREFIX}.builds.solutionFailed`);
        // The suggestion can still be saved: it rests on the code.
        expect(button('sandbox-suggestion-review').disabled).toBe(false);
    });

    it('says that a build that did not fail but has no test results counts no blocked access', () => {
        openWith(
            succeeded({
                builds: [
                    { build: 'TEMPLATE', available: true, buildFailed: false, commitHash: 'b'.repeat(40), testCases: 0, failedTestCases: 0, blockedAccesses: 0 },
                    { build: 'SOLUTION', available: true, buildFailed: false, commitHash: 'c'.repeat(40), testCases: 0, failedTestCases: 0, blockedAccesses: 0 },
                ],
            }),
        );

        expect(comp.testsRan()).toBe(false);
        expect(element('sandbox-suggestion-blocked-count')).toBeNull();
        expect(element('sandbox-suggestion-no-test-results')).not.toBeNull();
        const builds = Array.from(root().querySelectorAll('[data-testid="sandbox-suggestion-build"]'));
        expect(builds[1].textContent).toContain(`${PREFIX}.builds.noTests`);
        expect(builds[1].textContent).not.toContain(`${PREFIX}.builds.result`);
        expect(comp.solutionBuildProblem()).toBe('solutionNoTests');
        expect(element('sandbox-suggestion-no-solution-build')?.textContent).toContain(`${PREFIX}.builds.solutionNoTests`);
    });

    it('cancels a preview that is under way once the review is closed, and gives up on one without an answer', () => {
        const preview = new Subject<SandboxPolicyPreview>();
        suggestionApi.previewSuggestedPolicies.mockReturnValue(preview);
        openWith(succeeded());
        handlers.review();
        expect(preview.observed).toBe(true);

        // The instructor goes back before the preview arrived.
        (comp as unknown as { closeReview(): void }).closeReview();
        expect(preview.observed).toBe(false);

        suggestionApi.previewSuggestedPolicies.mockReturnValue(NEVER);
        handlers.review();
        vi.advanceTimersByTime(REQUEST_TIMEOUT);
        fixture.detectChanges();
        expect(comp.reviewOpen()).toBe(false);
        expect(comp.failure()).toBe(`${PREFIX}.previewFailed`);
    });

    it('shows the diff of the suggested change in the review and saves it with the commit message', () => {
        openWith(succeeded());

        button('sandbox-suggestion-review').click();
        fixture.detectChanges();

        expect(suggestionApi.previewSuggestedPolicies).toHaveBeenCalledExactlyOnceWith(EXERCISE_ID, CHANGE, OWN_ERRORS);
        expect(comp.reviewOpen()).toBe(true);
        expect(comp.reviewPreview()).toEqual(PREVIEW);
        expect(Array.from(comp.reviewDescriptions().entries())).toEqual([
            ['test/SecurityPolicy.yaml', 'Security Policy'],
            ['test/SecurityPolicy2.yaml', 'Security Policy 2 · artemisApp.sandbox.editor.review.newFile'],
            ['test/de/example/SortingTest.java', 'artemisApp.sandbox.editor.review.testAnnotations'],
        ]);
        expect(comp.reviewAssignments()).toEqual([
            { sign: '+', entry: 'de.example.SortingTest#readsInput', file: 'test/SecurityPolicy2.yaml' },
            { sign: '−', entry: 'de.example.SortingTest', file: 'test/SecurityPolicy.yaml' },
        ]);
        expect(comp.reviewSummary()).toBe(`${PREFIX}.review.summary.other · artemisApp.sandbox.editor.review.basedOn`);
        expect(element('sandbox-review-explanation')?.textContent).toContain(`${PREFIX}.review.explanation`);
        expect(element('sandbox-review-back')?.textContent).toContain(`${PREFIX}.review.back`);
        expect(root().querySelectorAll('[data-testid="sandbox-review-file"]')).toHaveLength(3);
        const review = fixture.debugElement.query(By.directive(SandboxReviewDialogComponent)).componentInstance as SandboxReviewDialogComponent;
        expect(review.message()).toBe(`${PREFIX}.commitMessage`);
        expect(review.canSave()).toBe(true);

        // The instructor changes the commit message in the review and saves with its button.
        review.message.set('Allow reading the input');
        fixture.detectChanges();
        button('sandbox-review-save').click();
        fixture.detectChanges();

        expect(suggestionApi.saveSuggestedPolicies).toHaveBeenCalledExactlyOnceWith(EXERCISE_ID, { ...CHANGE, commitMessage: 'Allow reading the input' }, OWN_ERRORS);
        // The suggestion keeps the change as the server built it.
        expect(comp.suggestion()?.change?.commitMessage).toBeUndefined();
        expect(comp.reviewOpen()).toBe(false);
        expect(comp.saved()).toBe('ddddddd');
        expect(element('sandbox-suggestion-saved')?.textContent).toContain(`${PREFIX}.saved.text`);
        // A saved change is not saved again.
        expect(button('sandbox-suggestion-review').disabled).toBe(true);
        handlers.save('Again');
        expect(suggestionApi.saveSuggestedPolicies).toHaveBeenCalledOnce();
    });

    it('does not offer to save a suggestion that was made for an older commit of the tests repository', () => {
        openWith(succeeded({ outdated: true }));

        expect(element('sandbox-suggestion-outdated')).not.toBeNull();
        expect(button('sandbox-suggestion-review').disabled).toBe(true);
        handlers.review();
        expect(suggestionApi.previewSuggestedPolicies).not.toHaveBeenCalled();

        suggestionApi.startPolicySuggestion.mockReturnValue(of(succeeded()));
        button('sandbox-suggestion-again').click();
        fixture.detectChanges();
        expect(element('sandbox-suggestion-outdated')).toBeNull();
        expect(button('sandbox-suggestion-review').disabled).toBe(false);
    });

    it('marks the suggestion as outdated if the save is refused because the tests repository changed', () => {
        suggestionApi.saveSuggestedPolicies.mockReturnValue(refused(409, { message: 'error.sandboxPolicyChanged' }));
        openWith(succeeded());
        handlers.review();

        handlers.save('Allow reading the input');
        fixture.detectChanges();

        expect(comp.reviewOpen()).toBe(false);
        expect(comp.suggestion()?.outdated).toBe(true);
        expect(comp.saved()).toBeUndefined();
        expect(comp.failure()).toBeUndefined();
        expect(element('sandbox-suggestion-outdated')).not.toBeNull();
    });

    it('keeps the suggestion savable if another save of the exercise is running', () => {
        suggestionApi.saveSuggestedPolicies.mockReturnValueOnce(refused(409, { message: 'error.exerciseSaveRunning' }));
        openWith(succeeded());
        handlers.review();

        handlers.save('Allow reading the input');
        fixture.detectChanges();

        expect(comp.suggestion()?.outdated).toBeFalsy();
        expect(comp.failure()).toBe('error.exerciseSaveRunning');
        expect(element('sandbox-suggestion-outdated')).toBeNull();
        expect(comp.canReview()).toBe(true);
    });

    it('shows why the server refused the preview or the save', () => {
        suggestionApi.previewSuggestedPolicies.mockReturnValue(refused(400, { message: 'error.sandboxPolicyUnused', params: { path: 'test/SecurityPolicy2.yaml' } }));
        openWith(succeeded());

        handlers.review();
        fixture.detectChanges();
        expect(comp.reviewOpen()).toBe(false);
        expect(element('sandbox-suggestion-failure')?.textContent).toContain('error.sandboxPolicyUnused');

        suggestionApi.previewSuggestedPolicies.mockReturnValue(of(PREVIEW));
        suggestionApi.saveSuggestedPolicies.mockReturnValue(refused(400, { title: 'The policy has no test.' }));
        handlers.review();
        expect(comp.failure()).toBeUndefined();
        handlers.save('Allow reading the input');
        fixture.detectChanges();
        expect(element('sandbox-suggestion-failure')?.textContent).toContain('The policy has no test.');
        // The dialog reads the suggestion again, which can be reviewed and saved once more.
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
        expect(comp.canReview()).toBe(true);
        suggestionApi.saveSuggestedPolicies.mockReturnValue(of({ commitHash: 'e'.repeat(40) }));
        reviewAndSave();
        expect(suggestionApi.saveSuggestedPolicies).toHaveBeenLastCalledWith(EXERCISE_ID, SENT, OWN_ERRORS);
        expect(comp.saved()).toBe('eeeeeee');
    });

    it('reads the suggestion again after a save without an answer, which shows it as outdated once the commit arrived', () => {
        suggestionApi.saveSuggestedPolicies.mockReturnValue(NEVER);
        openWith(succeeded());
        handlers.review();
        handlers.save('Allow reading the input');
        expect(comp.saving()).toBe(true);
        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded({ outdated: true })));

        vi.advanceTimersByTime(SAVE_REQUEST_TIMEOUT);
        fixture.detectChanges();

        expect(comp.saving()).toBe(false);
        expect(comp.failure()).toBe(`${PREFIX}.saveFailed`);
        expect(comp.suggestion()?.outdated).toBe(true);
        expect(element('sandbox-suggestion-outdated')).not.toBeNull();
        expect(comp.canReview()).toBe(false);
    });

    it('starts the builds of a saved change whose builds did not start, without saving it again', () => {
        suggestionApi.saveSuggestedPolicies.mockReturnValue(refused(500, PROCESSING_FAILED));
        openWith(succeeded());
        reviewAndSave();

        expect(comp.unprocessed()).toBe(true);
        expect(comp.saved()).toBe('');
        expect(comp.canStart()).toBe(false);
        expect(element('sandbox-suggestion-unprocessed')).not.toBeNull();

        sandboxApi.resumeProcessing.mockReturnValueOnce(refused(500));
        button('sandbox-suggestion-resume-processing').click();
        fixture.detectChanges();
        expect(comp.unprocessed()).toBe(true);
        expect(comp.failure()).toBe(`${PREFIX}.saveFailed`);

        button('sandbox-suggestion-resume-processing').click();
        fixture.detectChanges();

        expect(sandboxApi.resumeProcessing).toHaveBeenCalledTimes(2);
        expect(sandboxApi.resumeProcessing).toHaveBeenLastCalledWith(EXERCISE_ID, OWN_ERRORS);
        expect(suggestionApi.saveSuggestedPolicies).toHaveBeenCalledOnce();
        expect(comp.unprocessed()).toBe(false);
        expect(element('sandbox-suggestion-unprocessed')).toBeNull();
        expect(comp.canStart()).toBe(true);
    });

    it('counts a change as saved if only reading the new commit failed', () => {
        suggestionApi.saveSuggestedPolicies.mockReturnValue(refused(500, { message: 'error.sandboxPolicySavedButNotRead' }));
        openWith(succeeded());
        handlers.review();

        handlers.save('Allow reading the input');
        fixture.detectChanges();

        expect(comp.saved()).toBe('');
        expect(element('sandbox-suggestion-saved')?.textContent).toContain(`${PREFIX}.saved.textUnknown`);
        expect(comp.failure()).toBeUndefined();
    });

    it('does not offer the review while another suggestion is started, and closes the review over a suggestion that is replaced', () => {
        const started = new Subject<SandboxPolicySuggestion>();
        suggestionApi.startPolicySuggestion.mockReturnValue(started);
        openWith(succeeded());

        button('sandbox-suggestion-again').click();
        fixture.detectChanges();
        // The answer to the start replaces the suggestion, so its change is not reviewed any more.
        expect(button('sandbox-suggestion-review').disabled).toBe(true);
        handlers.review();
        expect(suggestionApi.previewSuggestedPolicies).not.toHaveBeenCalled();
        expect(comp.reviewOpen()).toBe(false);

        started.next(succeeded({ startedAt: '2026-12-08T11:00:00Z' }));
        fixture.detectChanges();
        handlers.review();
        expect(comp.reviewOpen()).toBe(true);
        // Someone else started a suggestion meanwhile, which the dialog shows after it was read again.
        suggestionApi.getPolicySuggestion.mockReturnValue(of(running()));
        handlers.load();
        expect(comp.reviewOpen()).toBe(false);
        expect(comp.reviewAssignments()).toEqual([]);
    });

    it('saves only the change that the review shows', () => {
        openWith(succeeded());
        handlers.review();
        const other: SandboxPolicyChange = { baseCommitHash: HASH, policies: [], removedPolicyPaths: ['test/SecurityPolicy.yaml'] };

        // Another suggestion took the place of the reviewed one without the review being closed.
        comp.suggestion.set(succeeded({ change: other }));
        handlers.save('Allow reading the input');

        expect(suggestionApi.saveSuggestedPolicies).not.toHaveBeenCalled();
        expect(comp.reviewOpen()).toBe(false);
    });

    it.each([
        ['succeeds', (saving: Subject<object>) => saving.next({ commitHash: 'd'.repeat(40) })],
        ['fails', (saving: Subject<object>) => saving.error(new HttpErrorResponse({ status: 500 }))],
    ])('tells the page when a save settles after the dialog was closed, so that it reads the policies again (save %s)', (_, settle) => {
        const saving = new Subject<object>();
        suggestionApi.saveSuggestedPolicies.mockReturnValue(saving);
        let settled = 0;
        comp.saveSettled.subscribe(() => settled++);
        openWith(succeeded());
        reviewAndSave();
        // The page reads the policies when the dialog closes, which can be before the save committed.
        comp.visible.set(false);
        fixture.detectChanges();
        expect(settled).toBe(0);

        settle(saving);

        expect(settled).toBe(1);
    });

    it('shows the result of a save only for the suggestion that was saved', () => {
        const saving = new Subject<object>();
        suggestionApi.saveSuggestedPolicies.mockReturnValue(saving);
        openWith(succeeded());
        reviewAndSave();
        // The dialog is closed and opened again while the save is under way, and shows the suggestion someone else started meanwhile.
        comp.visible.set(false);
        fixture.detectChanges();
        openWith(succeeded({ startedAt: '2026-12-08T11:00:00Z' }));

        saving.next({ commitHash: 'd'.repeat(40) });
        fixture.detectChanges();

        expect(comp.saving()).toBe(false);
        expect(comp.saved()).toBeUndefined();
        expect(comp.canReview()).toBe(true);
    });

    it('keeps the confirmation of a save with its suggestion while the dialog reads the suggestion again', () => {
        const saving = new Subject<object>();
        suggestionApi.saveSuggestedPolicies.mockReturnValue(saving);
        openWith(succeeded());
        reviewAndSave();
        comp.visible.set(false);
        fixture.detectChanges();
        // The dialog is opened again and reads the suggestion; the answer to the save arrives first.
        const read = new Subject<SandboxPolicySuggestion>();
        suggestionApi.getPolicySuggestion.mockReturnValue(read);
        open();
        saving.next({ commitHash: 'd'.repeat(40) });

        // Someone else started another suggestion meanwhile: it is not the one that was saved, so it can be reviewed.
        read.next(succeeded({ startedAt: '2026-12-08T11:00:00Z' }));
        fixture.detectChanges();
        expect(comp.saved()).toBeUndefined();
        expect(element('sandbox-suggestion-saved')).toBeNull();
        expect(button('sandbox-suggestion-review').disabled).toBe(false);

        // The saved suggestion itself keeps its confirmation when it is read again, instead of only being shown as outdated.
        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded({ outdated: true })));
        handlers.load();
        fixture.detectChanges();
        expect(comp.saved()).toBe('ddddddd');
        expect(element('sandbox-suggestion-saved')).not.toBeNull();
        expect(element('sandbox-suggestion-outdated')).toBeNull();
        expect(button('sandbox-suggestion-review').disabled).toBe(true);
    });

    it('does not send a second save while one is under way', () => {
        const pending = new Subject<object>();
        suggestionApi.saveSuggestedPolicies.mockReturnValue(pending);
        openWith(succeeded());
        handlers.review();

        handlers.save('First');
        handlers.save('Second');

        expect(comp.saving()).toBe(true);
        expect(suggestionApi.saveSuggestedPolicies).toHaveBeenCalledOnce();
    });

    it('ignores the preview of a review that was closed meanwhile', () => {
        const pending = new Subject<SandboxPolicyPreview>();
        suggestionApi.previewSuggestedPolicies.mockReturnValue(pending);
        openWith(succeeded());
        handlers.review();

        comp.reviewOpen.set(false);
        pending.next(PREVIEW);

        expect(comp.reviewPreview()).toBeUndefined();
    });

    it('says why no suggestion could be made and offers to try again', () => {
        openWith({ state: 'FAILED', failure: 'INVALID_ANSWER', problems: ['The test de.example.Unknown does not exist.'] });

        expect(comp.view()).toBe('failed');
        expect(element('sandbox-suggestion-failed')?.textContent).toContain(`${PREFIX}.failed.INVALID_ANSWER`);
        expect(element('sandbox-suggestion-problems')?.textContent).toContain('The test de.example.Unknown does not exist.');

        suggestionApi.startPolicySuggestion.mockReturnValue(of(succeeded()));
        button('sandbox-suggestion-start').click();
        fixture.detectChanges();

        expect(comp.view()).toBe('succeeded');
        expect(element('sandbox-suggestion-failed')).toBeNull();
    });

    it('shows the suggestion someone else started meanwhile instead of starting a second one', () => {
        open();
        suggestionApi.startPolicySuggestion.mockReturnValue(refused(409, { message: 'error.sandboxSuggestionRunning' }));
        suggestionApi.getPolicySuggestion.mockReturnValue(of(running('ASKING_MODEL')));

        handlers.start();
        fixture.detectChanges();

        expect(comp.failure()).toBeUndefined();
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
        expect(element('sandbox-suggestion-running')?.textContent).toContain(`${PREFIX}.running.ASKING_MODEL`);
    });

    it('says why a start failed if the server reports an error and the suggestion it reads is still the one before', () => {
        openWith(succeeded());
        suggestionApi.startPolicySuggestion.mockReturnValue(refused(500));
        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded()));

        handlers.start();
        fixture.detectChanges();

        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
        expect(comp.view()).toBe('succeeded');
        expect(comp.failure()).toBe(`${PREFIX}.startFailed`);
    });

    it('shows the suggestion that a start began although the server reported an error after it', () => {
        openWith(succeeded());
        suggestionApi.startPolicySuggestion.mockReturnValue(refused(500));
        suggestionApi.getPolicySuggestion.mockReturnValue(of({ state: 'COLLECTING', startedAt: '2026-12-08T10:05:00Z' }));

        handlers.start();
        fixture.detectChanges();

        expect(comp.view()).toBe('running');
        expect(comp.failure()).toBeUndefined();
    });

    it('reads the suggestion of a start whose answer did not arrive in time, instead of waiting for it', () => {
        openWith(succeeded());
        suggestionApi.startPolicySuggestion.mockReturnValue(NEVER);
        suggestionApi.getPolicySuggestion.mockReturnValue(of({ state: 'COLLECTING', startedAt: '2026-12-08T10:05:00Z' }));

        handlers.start();
        expect(comp.starting()).toBe(true);
        vi.advanceTimersByTime(REQUEST_TIMEOUT);
        fixture.detectChanges();

        expect(comp.starting()).toBe(false);
        expect(suggestionApi.startPolicySuggestion).toHaveBeenCalledOnce();
        expect(comp.view()).toBe('running');
    });

    it('offers to retry a read of the suggestion that did not get an answer in time', () => {
        suggestionApi.getPolicySuggestion.mockReturnValue(NEVER);
        comp.visible.set(true);
        fixture.detectChanges();
        expect(comp.view()).toBe('loading');

        vi.advanceTimersByTime(REQUEST_TIMEOUT);
        fixture.detectChanges();

        expect(comp.view()).toBe('loadFailed');
    });

    it('reads the suggestion if the answer of a start got lost, so that it is not started a second time', () => {
        openWith(succeeded());
        // The server may have started the suggestion; its answer never arrived.
        suggestionApi.startPolicySuggestion.mockReturnValue(refused(0));
        suggestionApi.getPolicySuggestion.mockReturnValue(of({ state: 'COLLECTING', startedAt: '2026-12-08T10:05:00Z' }));

        handlers.start();
        fixture.detectChanges();

        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
        expect(comp.view()).toBe('running');
        expect(comp.failure()).toBeUndefined();
        // The dialog waits for the suggestion of the server instead of offering to start another one.
        expect(element('sandbox-suggestion-again')).toBeNull();
        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded()));
        vi.advanceTimersByTime(POLL_INTERVAL);
        fixture.detectChanges();
        expect(comp.view()).toBe('succeeded');
        expect(suggestionApi.startPolicySuggestion).toHaveBeenCalledOnce();
    });

    it('shows the suggestion of a start whose answer got lost once the server has it, and starts no second one meanwhile', () => {
        openWith(succeeded());
        // The connection fails while the server is still starting the suggestion, so reading it brings the one from before.
        suggestionApi.startPolicySuggestion.mockReturnValue(refused(0));
        handlers.start();
        fixture.detectChanges();
        expect(comp.view()).toBe('succeeded');
        expect(button('sandbox-suggestion-again').disabled).toBe(false);

        // The instructor starts again meanwhile; the server refuses that, because the suggestion of the first start is running.
        suggestionApi.startPolicySuggestion.mockReturnValue(refused(409, { message: 'error.sandboxSuggestionRunning' }));
        suggestionApi.getPolicySuggestion.mockReturnValue(of(running()));
        handlers.start();
        fixture.detectChanges();

        expect(comp.view()).toBe('running');
        expect(comp.failure()).toBeUndefined();
        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded({ startedAt: '2026-12-08T11:00:00Z' })));
        vi.advanceTimersByTime(POLL_INTERVAL);
        fixture.detectChanges();
        // The suggestion of the first start is shown, and the model was asked once.
        expect(comp.suggestion()?.startedAt).toBe('2026-12-08T11:00:00Z');
        expect(suggestionApi.startPolicySuggestion).toHaveBeenCalledTimes(2);
    });

    it('shows why the server did not start a suggestion, and starts only one at a time', () => {
        open();
        const pending = new Subject<SandboxPolicySuggestion>();
        suggestionApi.startPolicySuggestion.mockReturnValue(pending);

        handlers.start();
        handlers.start();
        expect(suggestionApi.startPolicySuggestion).toHaveBeenCalledOnce();
        expect(comp.starting()).toBe(true);

        pending.error(new HttpErrorResponse({ status: 503, error: { message: 'error.sandboxSuggestionBusy' } }));
        fixture.detectChanges();

        expect(comp.starting()).toBe(false);
        expect(comp.view()).toBe('intro');
        expect(element('sandbox-suggestion-failure')?.textContent).toContain('error.sandboxSuggestionBusy');

        suggestionApi.startPolicySuggestion.mockReturnValue(refused(500));
        handlers.start();
        expect(comp.failure()).toBe(`${PREFIX}.startFailed`);
    });

    it('does not show the answer of a start if the dialog was closed meanwhile', () => {
        open();
        const pending = new Subject<SandboxPolicySuggestion>();
        suggestionApi.startPolicySuggestion.mockReturnValue(pending as Observable<SandboxPolicySuggestion>);
        handlers.start();

        comp.visible.set(false);
        fixture.detectChanges();
        pending.next(running());

        expect(comp.starting()).toBe(false);
        expect(comp.suggestion()).toBeUndefined();
        vi.advanceTimersByTime(10 * POLL_INTERVAL);
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledOnce();
    });

    it('reads the suggestion again if the answer of a start arrives after the dialog was closed and opened again', () => {
        openWith(succeeded());
        const pending = new Subject<SandboxPolicySuggestion>();
        suggestionApi.startPolicySuggestion.mockReturnValue(pending as Observable<SandboxPolicySuggestion>);
        handlers.start();
        comp.visible.set(false);
        fixture.detectChanges();
        // The dialog reads the suggestion before the server made the new one, so it shows the previous one.
        open();
        expect(comp.view()).toBe('succeeded');

        suggestionApi.getPolicySuggestion.mockReturnValue(of(running('ASKING_MODEL')));
        pending.next(running());
        fixture.detectChanges();

        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(3);
        expect(element('sandbox-suggestion-running')?.textContent).toContain(`${PREFIX}.running.ASKING_MODEL`);
        expect(element('sandbox-suggestion-review')).toBeNull();
    });

    it('shows the suggestion someone else started if the refusal of a start arrives after the dialog was closed and opened again', () => {
        openWith(succeeded());
        const pending = new Subject<SandboxPolicySuggestion>();
        suggestionApi.startPolicySuggestion.mockReturnValue(pending as Observable<SandboxPolicySuggestion>);
        handlers.start();
        comp.visible.set(false);
        fixture.detectChanges();
        open();

        suggestionApi.getPolicySuggestion.mockReturnValue(of(running('ASKING_MODEL')));
        pending.error(new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxSuggestionRunning' } }));
        fixture.detectChanges();

        expect(comp.failure()).toBeUndefined();
        expect(element('sandbox-suggestion-running')?.textContent).toContain(`${PREFIX}.running.ASKING_MODEL`);

        // A closed dialog stays idle, and another failure of a start that is not the latest request is not shown.
        const calls = suggestionApi.getPolicySuggestion.mock.calls.length;
        const closed = new Subject<SandboxPolicySuggestion>();
        suggestionApi.startPolicySuggestion.mockReturnValue(closed as Observable<SandboxPolicySuggestion>);
        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded()));
        handlers.load();
        handlers.start();
        comp.visible.set(false);
        fixture.detectChanges();
        closed.error(new HttpErrorResponse({ status: 409 }));
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(calls + 1);
    });

    it('keeps a suggestion outdated whose change was refused, also if an older answer of the server says otherwise', () => {
        const saving = new Subject<object>();
        suggestionApi.saveSuggestedPolicies.mockReturnValue(saving);
        openWith(succeeded());
        reviewAndSave();
        // The dialog is opened again while the save is under way. The server answers its read before someone pushes to the tests repository, but the
        // refusal of the save arrives first.
        comp.visible.set(false);
        fixture.detectChanges();
        const read = new Subject<SandboxPolicySuggestion>();
        suggestionApi.getPolicySuggestion.mockReturnValue(read);
        open();
        saving.error(new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxRepositoryChanged' } }));
        expect(comp.suggestion()?.outdated).toBe(true);

        read.next(succeeded());
        fixture.detectChanges();

        expect(comp.suggestion()?.outdated).toBe(true);
        expect(element('sandbox-suggestion-outdated')).not.toBeNull();
        expect(button('sandbox-suggestion-review').disabled).toBe(true);
        // Another suggestion is shown as the server reports it.
        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded({ startedAt: '2026-12-08T11:00:00Z' })));
        handlers.load();
        fixture.detectChanges();
        expect(comp.suggestion()?.outdated).toBeUndefined();
        expect(button('sandbox-suggestion-review').disabled).toBe(false);
    });

    it('shows nothing of an exercise once it belongs to another one, also if an answer for the exercise from before arrives', () => {
        openWith(succeeded());
        const started = new Subject<SandboxPolicySuggestion>();
        suggestionApi.startPolicySuggestion.mockReturnValue(started as Observable<SandboxPolicySuggestion>);
        handlers.start();
        // The page shows another exercise while the dialog stays open. That exercise has no suggestion.
        suggestionApi.getPolicySuggestion.mockReturnValue(of(null));
        fixture.componentRef.setInput('exerciseId', EXERCISE_ID + 1);
        fixture.detectChanges();
        expect(suggestionApi.getPolicySuggestion).toHaveBeenLastCalledWith(EXERCISE_ID + 1, OWN_ERRORS);
        expect(comp.view()).toBe('intro');
        const reads = suggestionApi.getPolicySuggestion.mock.calls.length;

        started.next(running());
        fixture.detectChanges();
        expect(comp.view()).toBe('intro');
        expect(comp.starting()).toBe(false);

        // Nor does the refusal of a start for the exercise from before make the dialog read anything.
        const refusedStart = new Subject<SandboxPolicySuggestion>();
        suggestionApi.startPolicySuggestion.mockReturnValue(refusedStart as Observable<SandboxPolicySuggestion>);
        handlers.start();
        fixture.componentRef.setInput('exerciseId', EXERCISE_ID);
        fixture.detectChanges();
        const readsAfterChange = suggestionApi.getPolicySuggestion.mock.calls.length;
        expect(readsAfterChange).toBe(reads + 1);
        refusedStart.error(new HttpErrorResponse({ status: 409 }));
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(readsAfterChange);
        vi.advanceTimersByTime(10 * POLL_INTERVAL);
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(readsAfterChange);
    });

    it('closes the review of an exercise once the dialog belongs to another one, also if that one cannot be read', () => {
        const preview = new Subject<SandboxPolicyPreview>();
        suggestionApi.previewSuggestedPolicies.mockReturnValue(preview);
        openWith(succeeded());
        handlers.review();
        expect(comp.reviewOpen()).toBe(true);

        suggestionApi.getPolicySuggestion.mockReturnValue(refused(500));
        fixture.componentRef.setInput('exerciseId', EXERCISE_ID + 1);
        fixture.detectChanges();
        // The preview of the exercise from before arrives afterwards and is shown nowhere.
        preview.next(PREVIEW);
        fixture.detectChanges();

        expect(comp.view()).toBe('loadFailed');
        expect(comp.reviewOpen()).toBe(false);
        expect(comp.reviewPreview()).toBeUndefined();
        expect(comp.reviewAssignments()).toEqual([]);
        expect(root().querySelectorAll('[data-testid="sandbox-review-file"]')).toHaveLength(0);
    });

    it('counts every access Ares blocked in a build, also those the build does not list', () => {
        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');
        openWith(
            succeeded({
                builds: [
                    {
                        build: 'TEMPLATE',
                        available: true,
                        testCases: 150,
                        failedTestCases: 150,
                        blockedAccesses: 120,
                        violations: [{ test: 'T#a', category: 'FILE', action: 'read' }],
                    },
                    // A suggestion that was made before the builds counted their blocked accesses names none, so the listed ones count.
                    { build: 'SOLUTION', available: true, testCases: 3, failedTestCases: 1, violations: [{ test: 'T#b', category: 'FILE', action: 'read' }] },
                ],
            }),
        );

        expect(comp.blockedAccesses()).toBe(121);
        expect(element('sandbox-suggestion-builds')?.textContent).toContain(`${PREFIX}.builds.blocked.other`);
        // The summary shows the total, not the number of listed accesses.
        expect(instant).toHaveBeenCalledWith(`${PREFIX}.builds.blocked.other`, { count: 121 });
        expect(element('sandbox-suggestion-no-test-results')).toBeNull();
    });

    it('says that there are no test results to count instead of counting none', () => {
        openWith(
            succeeded({
                builds: [
                    { build: 'TEMPLATE', available: false },
                    { build: 'SOLUTION', available: true, buildFailed: true, commitHash: HASH },
                ],
            }),
        );

        expect(element('sandbox-suggestion-blocked-count')).toBeNull();
        expect(element('sandbox-suggestion-no-test-results')?.textContent).toContain(`${PREFIX}.builds.noTestResults`);
    });

    it('counts no blocked access of builds that ran their tests', () => {
        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');
        openWith(succeeded({ builds: [{ build: 'SOLUTION', available: true, testCases: 3, failedTestCases: 0, commitHash: HASH }] }));

        expect(element('sandbox-suggestion-blocked-count')?.textContent).toContain(`${PREFIX}.builds.blocked.other`);
        expect(instant).toHaveBeenCalledWith(`${PREFIX}.builds.blocked.other`, { count: 0 });
    });

    it.each([502, 504])('reads the suggestion instead of reporting a failure when a gateway answers a start with %s', (status) => {
        suggestionApi.startPolicySuggestion.mockReturnValue(refused(status));
        open();
        suggestionApi.getPolicySuggestion.mockReturnValue(of(running('ASKING_MODEL')));

        button('sandbox-suggestion-start').click();
        fixture.detectChanges();

        expect(comp.failure()).toBeUndefined();
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
        expect(comp.view()).toBe('running');
    });

    it('asks again when a question how far the suggestion is gets no answer', () => {
        openWith(running('COLLECTING'));
        suggestionApi.getPolicySuggestion.mockReturnValue(NEVER);

        vi.advanceTimersByTime(POLL_INTERVAL + POLL_REQUEST_TIMEOUT);
        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
        suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded()));
        vi.advanceTimersByTime(POLL_INTERVAL);
        fixture.detectChanges();

        expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(3);
        expect(comp.view()).toBe('succeeded');
    });
    describe('automatic application', () => {
        const runningLoop = (extra: Partial<SandboxPolicySuggestionLoop> = {}): SandboxPolicySuggestionLoop => ({
            state: 'RUNNING',
            step: 'WAITING_FOR_BUILDS',
            round: 1,
            maxRounds: 3,
            startedAt: '2026-12-15T10:00:00Z',
            startedBy: 'instructor2',
            rounds: [{ round: 1, baseCommitHash: HASH, changedPolicies: 2 }],
            ...extra,
        });

        it('neither starts nor saves a suggestion while an application runs, and reads the suggestion again once it saved a change', () => {
            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop()));
            // The suggestion the dialog shows is the one of the application.
            openWith(succeeded({ startedAt: '2026-12-15T10:00:05Z' }));

            expect(comp.loopRunning()).toBe(true);
            expect(button('sandbox-suggestion-again').disabled).toBe(true);
            expect(button('sandbox-suggestion-review').disabled).toBe(true);
            expect(element('sandbox-loop-running')).not.toBeNull();
            expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledOnce();

            suggestionApi.getPolicySuggestionLoop.mockReturnValue(
                of(runningLoop({ state: 'FINISHED', step: undefined, outcome: 'NO_BLOCKED_ACCESS', rounds: [{ round: 1, savedCommitHash: 'e'.repeat(40) }] })),
            );
            vi.advanceTimersByTime(LOOP_POLL_INTERVAL);
            fixture.detectChanges();

            expect(comp.loopRunning()).toBe(false);
            expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
            expect(button('sandbox-suggestion-again').disabled).toBe(false);
        });

        it('explains an outdated suggestion by the rounds of a running application instead of offering to suggest again', () => {
            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop()));
            openWith(succeeded({ startedAt: '2026-12-15T10:00:05Z', outdated: true }));

            expect(element('sandbox-suggestion-outdated')?.textContent).toContain(`${PREFIX}.outdatedWhileLoopRuns`);
            expect(button('sandbox-suggestion-again').disabled).toBe(true);
        });

        it('says that a running application asks the language model again when it did not answer', () => {
            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop({ step: 'SUGGESTING', round: 2 })));
            openWith({ state: 'FAILED', startedAt: '2026-12-15T10:00:05Z', failure: 'MODEL_FAILED' });

            expect(element('sandbox-suggestion-failed')?.textContent).toContain(`${PREFIX}.failed.modelFailedWhileLoopRuns`);
            expect(element('sandbox-suggestion-failed')?.textContent).not.toContain(`${PREFIX}.failed.MODEL_FAILED`);
            expect(button('sandbox-suggestion-start').disabled).toBe(true);
        });

        it('keeps following the suggestions of an application that asks the language model again in the same round', () => {
            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop({ step: 'SUGGESTING', rounds: [{ round: 1 }] })));
            openWith({ state: 'FAILED', startedAt: '2026-12-15T10:00:05Z', failure: 'MODEL_FAILED' });
            expect(comp.view()).toBe('failed');

            // The application asks again after a while; its state, which the dialog follows, stays the same meanwhile.
            const again = { ...running('ASKING_MODEL'), startedAt: '2026-12-15T10:02:10Z' };
            suggestionApi.getPolicySuggestion.mockReturnValue(of(again));
            vi.advanceTimersByTime(POLL_INTERVAL);
            fixture.detectChanges();

            expect(comp.view()).toBe('running');
            expect(comp.suggestion()?.startedAt).toBe('2026-12-15T10:02:10Z');

            // Once the dialog is closed, it no longer asks.
            const calls = suggestionApi.getPolicySuggestion.mock.calls.length;
            suggestionApi.getPolicySuggestion.mockReturnValue(of({ state: 'FAILED', startedAt: '2026-12-15T10:02:10Z', failure: 'MODEL_FAILED' }));
            comp.visible.set(false);
            fixture.detectChanges();
            vi.advanceTimersByTime(POLL_INTERVAL * 3);
            expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(calls);
        });

        it('stops asking for the suggestion of a running application once several requests failed, and offers Retry', () => {
            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop({ step: 'SUGGESTING', rounds: [{ round: 1 }] })));
            openWith({ ...running('ASKING_MODEL'), startedAt: '2026-12-15T10:02:10Z' });
            suggestionApi.getPolicySuggestion.mockReturnValue(refused(503));

            vi.advanceTimersByTime(3 * POLL_INTERVAL);
            fixture.detectChanges();
            expect(comp.view()).toBe('loadFailed');
            const calls = suggestionApi.getPolicySuggestion.mock.calls.length;

            // The application still runs, but the dialog does not start asking again on its own.
            vi.advanceTimersByTime(10 * POLL_INTERVAL);
            fixture.detectChanges();
            expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(calls);
            expect(element('sandbox-suggestion-reload')).not.toBeNull();
        });

        it('asks for the suggestion of an application that was just started until it is there', () => {
            open();
            expect(comp.view()).toBe('intro');
            suggestionApi.startPolicySuggestionLoop.mockReturnValue(of(runningLoop({ step: 'SUGGESTING', rounds: [{ round: 1 }] })));
            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop({ step: 'SUGGESTING', rounds: [{ round: 1 }] })));
            const loop = fixture.debugElement.query(By.directive(SandboxPolicySuggestionLoopComponent)).componentInstance as SandboxPolicySuggestionLoopComponent;
            loop.confirmed.set(true);
            (loop as unknown as { start(): void }).start();
            fixture.detectChanges();
            // The application has not started its suggestion yet.
            expect(comp.view()).toBe('intro');

            suggestionApi.getPolicySuggestion.mockReturnValue(of(running('COLLECTING')));
            vi.advanceTimersByTime(POLL_INTERVAL);
            fixture.detectChanges();

            expect(comp.view()).toBe('running');
        });

        it('follows the suggestion of a later round while the server still shows the succeeded one of the previous round', () => {
            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop({ step: 'SUGGESTING', startedAt: '2026-12-15T10:00:00Z', rounds: [{ round: 1 }, { round: 2 }] })));
            // The suggestion of round 1 started after the application, and round 2 has not replaced it yet.
            openWith(succeeded({ startedAt: '2026-12-15T10:00:05Z' }));
            expect(comp.view()).toBe('succeeded');

            const ofRoundTwo = { ...running('ASKING_MODEL'), startedAt: '2026-12-15T10:20:00Z' };
            suggestionApi.getPolicySuggestion.mockReturnValue(of(ofRoundTwo));
            vi.advanceTimersByTime(POLL_INTERVAL);
            fixture.detectChanges();

            expect(comp.view()).toBe('running');
        });

        it('follows the suggestion of an application that started after the suggestion the dialog shows', () => {
            // A suggestion of before stays stored until the application starts its own.
            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop({ step: 'SUGGESTING', startedAt: '2026-12-15T10:00:00Z', rounds: [{ round: 1 }] })));
            openWith(succeeded({ startedAt: '2026-12-08T10:00:00Z' }));
            expect(comp.view()).toBe('succeeded');

            const ofTheLoop = { ...running('ASKING_MODEL'), startedAt: '2026-12-15T10:00:05Z' };
            suggestionApi.getPolicySuggestion.mockReturnValue(of(ofTheLoop));
            vi.advanceTimersByTime(POLL_INTERVAL);
            fixture.detectChanges();

            expect(comp.view()).toBe('running');
            expect(comp.suggestion()?.startedAt).toBe('2026-12-15T10:00:05Z');
        });

        it('offers an application only where a suggestion can be started', () => {
            openWith(running());
            expect(comp.loopStartAllowed()).toBe(false);

            suggestionApi.getPolicySuggestion.mockReturnValue(of(succeeded()));
            vi.advanceTimersByTime(POLL_INTERVAL);
            fixture.detectChanges();
            expect(comp.loopStartAllowed()).toBe(true);
            expect(element('sandbox-loop-offer')).not.toBeNull();
        });

        it('says why the server refuses a suggestion while an application that another instructor started runs', () => {
            suggestionApi.startPolicySuggestion.mockReturnValue(refused(409, { message: 'error.sandboxSuggestionLoopRunning' }));
            open();

            button('sandbox-suggestion-start').click();
            fixture.detectChanges();

            expect(element('sandbox-suggestion-failure')?.textContent).toContain('error.sandboxSuggestionLoopRunning');
            expect(suggestionApi.getPolicySuggestion).toHaveBeenCalledTimes(2);
            // The dialog reads the application too, so that it shows it and offers Stop.
            expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(2);
        });

        it('shows the application that another instructor started if the refusal of a start arrives after the dialog was opened again', () => {
            open();
            const pending = new Subject<SandboxPolicySuggestion>();
            suggestionApi.startPolicySuggestion.mockReturnValue(pending as Observable<SandboxPolicySuggestion>);
            handlers.start();
            comp.visible.set(false);
            fixture.detectChanges();
            open();
            const loopReads = suggestionApi.getPolicySuggestionLoop.mock.calls.length;

            suggestionApi.getPolicySuggestionLoop.mockReturnValue(of(runningLoop()));
            pending.error(new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxSuggestionLoopRunning' } }));
            fixture.detectChanges();

            // The application is read, so that the dialog shows it and offers Stop, but the refusal of the request from before is not shown.
            expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(loopReads + 1);
            expect(comp.loopRunning()).toBe(true);
            expect(comp.failure()).toBeUndefined();
        });

        it('keeps a reviewed change that the server refuses to save while an application runs, without calling it outdated', () => {
            suggestionApi.saveSuggestedPolicies.mockReturnValue(refused(409, { message: 'error.sandboxSuggestionLoopRunning' }));
            openWith(succeeded());
            handlers.review();
            handlers.save('Allow reading the input');
            fixture.detectChanges();

            expect(element('sandbox-suggestion-failure')?.textContent).toContain('error.sandboxSuggestionLoopRunning');
            expect(comp.suggestion()?.outdated).toBeFalsy();
            expect(suggestionApi.getPolicySuggestionLoop).toHaveBeenCalledTimes(2);
        });
    });
});
