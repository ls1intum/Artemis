import { beforeEach, describe, expect, it, vi } from 'vitest';
import { WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpContext, HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { Subject, of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { AccountService } from 'app/core/auth/account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { SandboxApi } from 'app/openapi/api/sandbox-api';
import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { SandboxConfiguration } from 'app/openapi/model/sandbox-configuration';
import { PolicyReadOnlyReason } from 'app/openapi/model/policy-read-only-reason';
import { SandboxPolicies } from 'app/openapi/model/sandbox-policies';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';
import { SandboxPolicyDocument } from 'app/openapi/model/sandbox-policy-document';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { SandboxPolicySaveResult } from 'app/openapi/model/sandbox-policy-save-result';
import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { SandboxPolicyEditorComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.component';
import { LoadedPolicies, toLoadedPolicies } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { EditorPolicy, withAssignment, withRows } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

const DOCUMENT: SandboxPolicyDocument = {
    policyPath: 'test/SecurityPolicy.yaml',
    languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ',
    supervisedPackage: 'de.example',
    testClasses: ['de.example.SortingTest'],
    files: [{ path: 'data/input.txt', read: true, overwrite: false, create: false, execute: false, delete: false }],
};

const HASH = 'a'.repeat(40);

/** The options of a request whose failure the editor shows itself. */
const OWN_ERRORS = expect.objectContaining({ context: expect.any(HttpContext) });

const loaded = (hash = HASH, extra: SandboxPolicies['policies'] = []): SandboxPolicies => ({
    baseCommitHash: hash,
    lastCommit: { hash, authorName: 'Instructor', date: '2026-11-15T10:00:00Z' },
    policies: [
        { policyPath: 'test/SecurityPolicy.yaml', content: 'thisPolicyFileCompliesToThePolicyVersion: 1\n', document: DOCUMENT, assignedTests: ['de.example.SortingTest'] },
        ...extra,
    ],
    newPolicyTemplate: { policyPath: '', supervisedPackage: 'de.derived', testClasses: [] },
});

const configured = (version = '3.4.1'): SandboxConfiguration => ({ status: 'CONFIGURED', frameworkVersion: version });

const PREVIEW: SandboxPolicyPreview = {
    verdict: 'COMPATIBLE',
    frameworkVersion: '2.2.1',
    files: [{ path: 'test/SecurityPolicy.yaml', previousPath: 'test/SecurityPolicy.yaml', before: 'a: 1\n', after: 'a: 2\n' }],
};

/** The protected members the template calls. */
type Handlers = {
    onPolicyChange(policy: EditorPolicy): void;
    addPolicy(): void;
    askDeletePolicy(policy: EditorPolicy): void;
    deletePolicy(): void;
    discard(): void;
    openReview(): void;
    saveReviewed(commitMessage: string): void;
    reload(): void;
    renderYamlUnsaved(): void;
    requestScan(on: boolean): void;
    switchScanning(): void;
    cancelScan(): void;
    retryLoad(): void;
    resumeProcessing(): void;
    requestStructure(): void;
    dismissBanner(): void;
};

describe('SandboxPolicyEditorComponent', () => {
    let fixture: ComponentFixture<SandboxPolicyEditorComponent>;
    let comp: SandboxPolicyEditorComponent;
    let handlers: Handlers;
    let api: {
        getPolicies: ReturnType<typeof vi.fn>;
        getTestStructure: ReturnType<typeof vi.fn>;
        previewPolicies: ReturnType<typeof vi.fn>;
        savePolicies: ReturnType<typeof vi.fn>;
    };
    let sandboxApi: { resumeProcessing: ReturnType<typeof vi.fn> };
    let editor: boolean;
    let suggestionOffered: boolean;

    beforeEach(() => {
        editor = true;
        suggestionOffered = false;
        api = {
            getPolicies: vi.fn().mockReturnValue(of(loaded())),
            getTestStructure: vi.fn().mockReturnValue(of({ testClasses: [] })),
            previewPolicies: vi.fn().mockReturnValue(of(PREVIEW)),
            savePolicies: vi.fn(),
        };
        sandboxApi = { resumeProcessing: vi.fn() };
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideRouter([]),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: SandboxPolicyApi, useValue: api },
                { provide: SandboxApi, useValue: sandboxApi },
                { provide: AccountService, useValue: { isAtLeastEditorForExercise: () => editor } },
                { provide: ProfileService, useValue: { isModuleFeatureActive: () => suggestionOffered } },
            ],
        });
    });

    function exercise(): ProgrammingExercise {
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.id = 42;
        programmingExercise.course = { id: 7 } as Course;
        return programmingExercise;
    }

    function create(configuration: SandboxConfiguration | undefined = configured()): void {
        fixture = TestBed.createComponent(SandboxPolicyEditorComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        fixture.componentRef.setInput('programmingExercise', exercise());
        fixture.componentRef.setInput('configuration', configuration);
        fixture.detectChanges();
    }

    function element(testId: string): HTMLElement | null {
        return (fixture.nativeElement as HTMLElement).querySelector(`[data-testid="${testId}"]`);
    }

    function entries(): HTMLElement[] {
        return Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[data-testid="sandbox-policies-entry"]'));
    }

    /** Reviews the unsaved changes and saves them with the proposed commit message. */
    function save(): void {
        handlers.openReview();
        handlers.saveReviewed(comp.commitMessage());
    }

    function sent(): SandboxPolicyChange {
        return api.savePolicies.mock.calls.at(-1)![1] as SandboxPolicyChange;
    }

    /** Changes the first policy: one more package and one more test. */
    function editFirstPolicy(): void {
        const policy = comp.policies()[0];
        const assigned = withAssignment(policy, ['de.example.SortingTest', 'de.example.StressTest'], []);
        handlers.onPolicyChange({ ...assigned, working: withRows(assigned.working!, 'packages', [{ packageName: 'org.apache.commons' }]) });
    }

    /** Names new policies like the English translation, "Policy <number>". */
    function nameNewPolicies(): void {
        const translate = TestBed.inject(TranslateService);
        vi.spyOn(translate, 'instant').mockImplementation((key: string | string[], params?: object) =>
            key === 'artemisApp.sandbox.editor.policy.defaultName' ? `Policy ${(params as { number: number }).number}` : String(key),
        );
    }

    /** The server answers a save with the policies as the commit saved them. */
    function answerSaves(configuration = configured()): void {
        api.savePolicies.mockImplementation((_exerciseId: number, change: SandboxPolicyChange) =>
            of<SandboxPolicySaveResult>({
                policies: {
                    baseCommitHash: 'b'.repeat(40),
                    lastCommit: { hash: 'b'.repeat(40) },
                    policies: (change.policies ?? []).map((entry) => ({ policyPath: entry.document?.policyPath, document: entry.document, assignedTests: entry.assignedTests })),
                },
                configuration,
            }),
        );
    }

    it('loads the policies of the exercise and shows the first one', () => {
        create();
        fixture.detectChanges();

        expect(api.getPolicies).toHaveBeenCalledWith(42, OWN_ERRORS);
        expect(comp.policies().map((policy) => policy.name)).toEqual(['Security Policy']);
        expect(comp.shortBaseCommit()).toBe('aaaaaaa');
        expect(element('sandbox-policy-file')?.textContent).toContain('SecurityPolicy.yaml');
        expect(entries()).toHaveLength(1);
        expect(entries()[0].getAttribute('aria-current')).toBe('true');
        // Without changes there is nothing to save or discard.
        expect(element('sandbox-policies-save-bar')).toBeNull();
        expect(comp.editingDisabled()).toBe(false);
    });

    it('shows the loading state, then a failed load with a retry', () => {
        const answer = new Subject<SandboxPolicies>();
        api.getPolicies.mockReturnValue(answer);
        create();
        fixture.detectChanges();
        expect(element('sandbox-policies-loading')).not.toBeNull();
        expect(comp.editingDisabled()).toBe(true);

        answer.error(new HttpErrorResponse({ status: 500 }));
        fixture.detectChanges();
        expect(comp.loadFailed()).toBe(true);
        expect(element('sandbox-policies-load-error')).not.toBeNull();

        api.getPolicies.mockReturnValue(of(loaded()));
        element('sandbox-policies-retry')!.click();
        fixture.detectChanges();
        expect(comp.loadFailed()).toBe(false);
        expect(comp.policies()).toHaveLength(1);
    });

    it('keeps the shown policies mounted and locked while a reload fails and its Retry runs, so an open dialog keeps its input', () => {
        create();
        fixture.detectChanges();
        const panel = fixture.debugElement.query(By.css('jhi-sandbox-policy-panel'));
        expect(panel).not.toBeNull();

        api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        handlers.retryLoad();
        fixture.detectChanges();

        expect(element('sandbox-policies-load-error')).not.toBeNull();
        // The same panel instance, so a dialog it opened stays with its input.
        expect(fixture.debugElement.query(By.css('jhi-sandbox-policy-panel'))?.componentInstance).toBe(panel.componentInstance);
        expect(comp.editingDisabled()).toBe(true);

        api.getPolicies.mockReturnValue(of(loaded()));
        element('sandbox-policies-retry')!.click();
        fixture.detectChanges();
        expect(element('sandbox-policies-load-error')).toBeNull();
        expect(comp.editingDisabled()).toBe(false);
    });

    it('applies only the answer of the latest load', () => {
        const first = new Subject<SandboxPolicies>();
        const second = new Subject<SandboxPolicies>();
        api.getPolicies.mockReturnValueOnce(first).mockReturnValueOnce(second);
        create();
        handlers.retryLoad();

        second.next(loaded('c'.repeat(40)));
        first.next(loaded('d'.repeat(40)));
        first.error(new HttpErrorResponse({ status: 500 }));

        expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
        expect(comp.loadFailed()).toBe(false);
    });

    it('reads the policies again when the card settles on another configuration, unless there are unsaved changes', () => {
        create();
        expect(api.getPolicies).toHaveBeenCalledOnce();

        fixture.componentRef.setInput('configuration', configured('3.3.0'));
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledTimes(2);

        editFirstPolicy();
        fixture.componentRef.setInput('configuration', configured('3.4.1'));
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledTimes(2);
        expect(comp.totalChanges()).toBeGreaterThan(0);

        // Once the unsaved changes are discarded, the change of the card that was not read is, so the next changes start from it.
        api.getPolicies.mockReturnValue(of(loaded('d'.repeat(40))));
        handlers.discard();
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledTimes(3);
        expect(comp.loaded()?.baseCommitHash).toBe('d'.repeat(40));
    });

    it('pauses editing while the policies are read again, whose answer replaces them', () => {
        create();
        const reading = new Subject<SandboxPolicies>();
        api.getPolicies.mockReturnValue(reading);

        fixture.componentRef.setInput('configuration', configured('3.3.0'));
        fixture.detectChanges();
        expect(comp.loading()).toBe(true);
        expect(comp.editingDisabled()).toBe(true);

        reading.next(loaded('c'.repeat(40)));
        expect(comp.editingDisabled()).toBe(false);
    });

    it('saves the changed policies and the deleted ones in one commit and shows what the commit saved', () => {
        api.getPolicies.mockReturnValue(
            of(loaded(HASH, [{ policyPath: 'test/Second.yaml', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] }])),
        );
        create();
        nameNewPolicies();
        const savedConfiguration = configured('3.3.0');
        answerSaves(savedConfiguration);
        const configurations: SandboxConfiguration[] = [];
        const saving: boolean[] = [];
        comp.configurationChange.subscribe((configuration) => configurations.push(configuration));
        comp.savingChange.subscribe((value) => saving.push(value));

        handlers.askDeletePolicy(comp.policies()[1]);
        expect(comp.deleteWarning()).toEqual({ key: 'artemisApp.sandbox.editor.deletePolicy.saved', params: { file: 'Second.yaml', count: 1 } });
        handlers.deletePolicy();
        editFirstPolicy();
        handlers.addPolicy();
        const added = comp.policies()[1];
        handlers.onPolicyChange(withAssignment(added, ['de.example.MergeTest'], []));

        expect(comp.problems()).toEqual([]);
        // The new policy starts with the two resource accesses of the first one, and the deleted policy releases its test class.
        expect(comp.changeParts()).toEqual({ restrictions: 3, testCases: 3, testClasses: 0, added: 1, deleted: 1, renamed: 0, total: 8 });
        save();

        const change = sent();
        expect(api.savePolicies.mock.calls[0][0]).toBe(42);
        expect(change.baseCommitHash).toBe(HASH);
        expect(change.commitMessage).toBe('artemisApp.sandbox.editor.commitMessage.other');
        expect(change.policies).toHaveLength(2);
        expect(change.policies![0].previousPolicyPath).toBe('test/SecurityPolicy.yaml');
        expect(change.policies![0].document?.policyPath).toBe('test/SecurityPolicy.yaml');
        expect(change.policies![0].document?.packages).toEqual([{ packageName: 'org.apache.commons' }]);
        expect(change.policies![0].assignedTests).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
        // A new policy goes next to the committed ones and copies the supervised code of the first one.
        expect(change.policies![1].previousPolicyPath).toBeUndefined();
        expect(change.policies![1].document?.policyPath).toBe('test/Policy2.yaml');
        expect(change.policies![1].document?.supervisedPackage).toBe('de.example');
        expect(change.removedPolicyPaths).toEqual(['test/Second.yaml']);

        expect(saving).toEqual([true, false]);
        expect(configurations).toEqual([savedConfiguration]);
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
        expect(comp.totalChanges()).toBe(0);
        expect(comp.deletedPolicies()).toEqual([]);
        expect(comp.policies().map((policy) => policy.file?.policyPath)).toEqual(['test/SecurityPolicy.yaml', 'test/Policy2.yaml']);

        // The card settles on the configuration of the save, whose policies the editor shows already.
        fixture.componentRef.setInput('configuration', savedConfiguration);
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledOnce();
    });

    it('shows the save bar with the unsaved changes and saves from it', () => {
        create();
        answerSaves();
        editFirstPolicy();
        fixture.detectChanges();

        expect(element('sandbox-policies-save-bar')).not.toBeNull();
        expect(comp.changeText()).toBe('artemisApp.sandbox.editor.saveBar.restrictions.one · artemisApp.sandbox.editor.saveBar.testCases.one');
        expect(comp.commitMessage()).toBe('artemisApp.sandbox.editor.commitMessage.other');
        element('sandbox-policies-save')!.click();
        fixture.detectChanges();
        // The review shows the diff of every file the save writes before anything is saved.
        expect(comp.reviewOpen()).toBe(true);
        expect(api.previewPolicies).toHaveBeenCalledOnce();
        expect(api.savePolicies).not.toHaveBeenCalled();
        const document = (fixture.nativeElement as HTMLElement).ownerDocument;
        expect(document.querySelector('[data-testid="sandbox-review-file"]')?.textContent).toContain('test/SecurityPolicy.yaml');
        document.querySelector<HTMLButtonElement>('[data-testid="sandbox-review-save"]')!.click();
        fixture.detectChanges();

        expect(api.savePolicies).toHaveBeenCalledOnce();
        expect(comp.reviewOpen()).toBe(false);
        expect(element('sandbox-banner-saved')).not.toBeNull();
        // Changing a policy again ends the message about the last save.
        editFirstPolicy();
        expect(comp.banner()).toBeUndefined();
    });

    it('sends a timeout it does not edit back digit for digit with an unrelated change, also beyond the exact numbers of JavaScript', () => {
        // The server sends timeouts as text: as a JSON number, 9223372036854775807 would be read as 9223372036854776000, which no long can hold.
        const timeouts = ['9007199254740993', '9223372036854775807'];
        api.getPolicies.mockReturnValue(of({ ...loaded(), policies: [{ ...loaded().policies![0], document: { ...DOCUMENT, timeouts } }] }));
        create();
        answerSaves();

        editFirstPolicy();
        save();

        expect(sent().policies![0].document?.packages).toEqual([{ packageName: 'org.apache.commons' }]);
        expect(sent().policies![0].document?.timeouts).toEqual(timeouts);
        expect(JSON.parse(JSON.stringify(sent())).policies[0].document.timeouts).toEqual(timeouts);
    });

    it('names what keeps the changes from being saved and does not save them', () => {
        create();
        handlers.addPolicy();
        const added = comp.policies()[1];

        // A new policy that no test uses would apply to nothing.
        expect(comp.problems()).toEqual(['artemisApp.sandbox.editor.problem.noTests']);
        handlers.onPolicyChange({ ...withAssignment(added, ['de.example.MergeTest'], []), name: ' ' });
        expect(comp.problems()).toEqual(['artemisApp.sandbox.editor.problem.nameRequired']);
        // Two policies that would be saved to the same file.
        handlers.onPolicyChange({ ...comp.policies()[1], name: 'Security Policy' });
        expect(comp.problems()).toEqual(['artemisApp.sandbox.editor.problem.sameFile']);

        save();
        expect(api.savePolicies).not.toHaveBeenCalled();
    });

    it('does not delete a policy whose confirmation was confirmed after the editor locked, e.g. for a reload', () => {
        create();
        const count = comp.policies().length;
        handlers.askDeletePolicy(comp.policies()[0]);
        fixture.componentRef.setInput('locked', true);

        handlers.deletePolicy();

        expect(comp.policies()).toHaveLength(count);
        expect(comp.deletedPolicies()).toEqual([]);
    });

    it('refuses to save a new policy to the file of a deleted one, which the save would write and delete at once', () => {
        create();
        handlers.askDeletePolicy(comp.policies()[0]);
        handlers.deletePolicy();
        handlers.addPolicy();
        handlers.onPolicyChange({ ...withAssignment(comp.policies()[0], ['de.example.SortingTest'], []), name: 'Security Policy' });

        // The new policy goes next to the deleted one, which still occupies its file until the save.
        expect(comp.paths().get(comp.policies()[0].id)).toBe('test/SecurityPolicy.yaml');
        expect(comp.problems()).toEqual(['artemisApp.sandbox.editor.problem.sameFile']);
    });

    it('shows the policy chosen in the list and marks the policies with unsaved changes', () => {
        api.getPolicies.mockReturnValue(
            of(loaded(HASH, [{ policyPath: 'test/StressPolicy.yaml', document: { ...DOCUMENT, policyPath: 'test/StressPolicy.yaml' }, assignedTests: [] }])),
        );
        create();
        editFirstPolicy();
        fixture.detectChanges();
        expect(entries().map((entry) => !!entry.querySelector('[data-testid="sandbox-policies-unsaved"]'))).toEqual([true, false]);

        entries()[1].click();
        fixture.detectChanges();

        expect(entries().map((entry) => entry.getAttribute('aria-current'))).toEqual(['false', 'true']);
        expect(element('sandbox-policy-file')?.textContent).toContain('StressPolicy.yaml');
    });

    it.each(['test', './test'])('keeps a new policy selected after saving in %s', (directory) => {
        const initial = loaded();
        const first = initial.policies![0];
        first.policyPath = directory + '/SecurityPolicy.yaml';
        first.document = { ...DOCUMENT, policyPath: first.policyPath };
        api.getPolicies.mockReturnValue(of(initial));
        create();
        nameNewPolicies();
        const saved = { policyPath: 'test/Policy2.yaml', document: { ...DOCUMENT, policyPath: 'test/Policy2.yaml' }, assignedTests: ['de.example.StressTest'] };
        api.savePolicies.mockReturnValue(of<SandboxPolicySaveResult>({ policies: loaded('b'.repeat(40), [saved]), configuration: configured() }));

        handlers.addPolicy();
        expect(comp.selectedPolicy()?.id).toBe('new-1');
        handlers.onPolicyChange(withAssignment(comp.policies()[1], ['de.example.StressTest'], []));
        save();

        expect(comp.totalChanges()).toBe(0);
        expect(comp.selectedPolicy()?.id).toBe('test/Policy2.yaml');
    });

    it('adds a policy with a name no other policy has, from the derived template when no policy is committed', () => {
        api.getPolicies.mockReturnValue(of({ ...loaded(), policies: [] }));
        create();
        fixture.detectChanges();
        expect(element('sandbox-policies-empty')).not.toBeNull();
        nameNewPolicies();

        handlers.addPolicy();
        handlers.addPolicy();
        handlers.askDeletePolicy(comp.policies()[0]);
        handlers.deletePolicy();
        handlers.addPolicy();

        expect(comp.policies().map((policy) => [policy.id, policy.name])).toEqual([
            ['new-2', 'Policy 2'],
            ['new-3', 'Policy 3'],
        ]);
        expect(comp.policies()[0].working?.supervisedPackage).toBe('de.derived');
        // A policy that was never saved is just dropped.
        expect(comp.deletedPolicies()).toEqual([]);
        expect(comp.paths().get('new-2')).toBe('Policy2.yaml');
    });

    it('warns that deleting a policy that was never saved loses nothing', () => {
        create();
        handlers.addPolicy();
        handlers.askDeletePolicy(comp.policies()[1]);

        expect(comp.deleteOpen()).toBe(true);
        expect(comp.deleteWarning()).toEqual({ key: 'artemisApp.sandbox.editor.deletePolicy.neverSaved' });
        expect(comp.deleteQuestion().params).toEqual({ policy: comp.policies()[1].name });

        comp.deletingPolicyId.set('unknown');
        handlers.deletePolicy();
        expect(comp.policies()).toHaveLength(2);
    });

    it('discards every unsaved change and says so', () => {
        api.getPolicies.mockReturnValue(
            of(loaded(HASH, [{ policyPath: 'test/Second.yaml', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] }])),
        );
        create();
        editFirstPolicy();
        handlers.askDeletePolicy(comp.policies()[1]);
        handlers.deletePolicy();
        expect(comp.discardQuestion()).toEqual({ key: 'artemisApp.sandbox.editor.discard.question.other', params: { count: 4 } });
        expect(comp.discardWarning()).toEqual({ key: 'artemisApp.sandbox.editor.discard.warning', params: { commit: 'aaaaaaa' } });

        handlers.discard();

        expect(comp.totalChanges()).toBe(0);
        expect(comp.policies()).toHaveLength(2);
        expect(comp.policies()[0].working?.packages).toBeUndefined();
        expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.discarded' });
        handlers.dismissBanner();
        expect(comp.banner()).toBeUndefined();
    });

    it('keeps the unsaved changes when a save fails and names the reason the server gives', () => {
        create();
        editFirstPolicy();
        const translate = TestBed.inject(TranslateService);
        const refusal = (body: unknown) => throwError(() => new HttpErrorResponse({ status: 400, error: body }));

        api.savePolicies.mockReturnValueOnce(refusal({ message: 'error.sandboxPolicyStale', title: 'Stale' }));
        save();
        expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyStale', action: 'retry' });
        expect(comp.totalChanges()).toBeGreaterThan(0);

        // A key without a translation falls back to the English title of the server.
        vi.spyOn(translate, 'instant').mockImplementation((key: string | string[]) => (key === 'error.unknownKey' ? 'translation-not-found[error.unknownKey]' : String(key)));
        api.savePolicies.mockReturnValueOnce(refusal({ message: 'error.unknownKey', title: 'Refused', params: null }));
        save();
        expect(comp.banner()).toEqual({ kind: 'failed', message: 'Refused', action: 'retry' });

        api.savePolicies.mockReturnValueOnce(refusal({ detail: 'Details' }));
        save();
        expect(comp.banner()).toEqual({ kind: 'failed', message: 'Details', action: 'retry' });

        api.savePolicies.mockReturnValueOnce(refusal(undefined));
        save();
        expect(comp.banner()).toEqual({ kind: 'failed', message: 'artemisApp.sandbox.editor.banner.failedGeneric', action: 'retry' });

        answerSaves();
        save();
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
    });

    it('keeps the unsaved changes of a save whose answer was lost and offers to save them again', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));

        save();
        fixture.detectChanges();

        expect(comp.banner()?.kind).toBe('failed');
        expect(comp.totalChanges()).toBeGreaterThan(0);
        expect(comp.editingDisabled()).toBe(false);
        answerSaves();
        element('sandbox-banner-retry')!.click();
        // Retry shows the review again, so nothing is saved without its diff.
        expect(comp.reviewOpen()).toBe(true);
        handlers.saveReviewed('Update');
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
    });

    describe('review', () => {
        const SECOND = { policyPath: 'test/Second.yaml', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] };

        it('describes each changed file and lists the assignments the save changes', () => {
            api.getPolicies.mockReturnValue(of(loaded(HASH, [SECOND])));
            create();
            nameNewPolicies();
            handlers.onPolicyChange({ ...comp.policies()[0], name: 'Renamed' });
            handlers.askDeletePolicy(comp.policies()[1]);
            handlers.deletePolicy();
            handlers.addPolicy();
            handlers.onPolicyChange(withAssignment(comp.policies()[1], ['de.example.MergeTest'], []));
            api.previewPolicies.mockReturnValue(of({ ...PREVIEW, files: [...PREVIEW.files!, { path: 'test/de/example/SortingTest.java', before: 'a', after: 'b' }] }));

            handlers.openReview();

            expect(api.previewPolicies).toHaveBeenCalledWith(42, expect.objectContaining({ baseCommitHash: HASH, removedPolicyPaths: ['test/Second.yaml'] }), OWN_ERRORS);
            expect(comp.reviewPreview()?.files).toHaveLength(2);
            expect(comp.reviewDescriptions()).toEqual(
                new Map([
                    ['test/Renamed.yaml', 'Renamed · artemisApp.sandbox.editor.review.renamedFrom'],
                    ['test/Policy2.yaml', 'Policy 2 · artemisApp.sandbox.editor.review.newFile'],
                    ['test/Second.yaml', 'Second · artemisApp.sandbox.editor.review.deleted'],
                    ['test/de/example/SortingTest.java', 'artemisApp.sandbox.editor.review.testAnnotations'],
                ]),
            );
            expect(comp.reviewAssignments()).toEqual([
                { sign: '+', entry: 'de.example.MergeTest', file: 'Policy2.yaml' },
                { sign: '−', entry: 'de.example.OtherTest', file: 'Second.yaml' },
            ]);
            // The new policy starts with the file permission of the first one; the summary counts the two assignments the list shows.
            expect(comp.reviewSummary()).toBe(
                [
                    'artemisApp.sandbox.editor.review.changed.restrictions.one',
                    'artemisApp.sandbox.editor.review.changed.testCases.other',
                    'artemisApp.sandbox.editor.review.changed.added.one',
                    'artemisApp.sandbox.editor.review.changed.deleted.one',
                    'artemisApp.sandbox.editor.review.changed.renamed.one',
                    'artemisApp.sandbox.editor.review.basedOn',
                ].join(' · '),
            );
            expect(comp.reviewAssignmentsState()).toBe('ready');
        });

        it('lists the test cases a split releases once their test structure is loaded, and retries a failed load', () => {
            create();
            const structure = new Subject<SandboxTestStructure>();
            api.getTestStructure.mockReturnValue(structure);
            // SortingTest was assigned as a whole; now only one of its test cases is.
            handlers.onPolicyChange(withAssignment(comp.policies()[0], ['de.example.SortingTest#sorts'], []));

            handlers.openReview();

            expect(comp.splitsClass()).toBe(true);
            expect(api.getTestStructure).toHaveBeenCalledWith(42, HASH, OWN_ERRORS);
            expect(comp.reviewAssignmentsState()).toBe('loading');
            handlers.saveReviewed('Split');
            expect(api.savePolicies).not.toHaveBeenCalled();

            structure.error(new HttpErrorResponse({ status: 500 }));
            expect(comp.reviewAssignmentsState()).toBe('failed');
            // Without the test cases, the class is listed without the test cases it releases.
            expect(comp.reviewAssignments()).toContainEqual({ sign: '−', entry: 'de.example.SortingTest', file: 'SecurityPolicy.yaml' });

            api.getTestStructure.mockReturnValue(
                of({ testClasses: [{ qualifiedName: 'de.example.SortingTest', testCases: ['sorts', 'merges', 'fixed'], fixedCases: ['fixed'], inheritedCases: ['inherited'] }] }),
            );
            handlers.requestStructure();
            expect(comp.reviewAssignmentsState()).toBe('ready');
            // One change for each entry, as the save bar counts them; the class names the test cases that lose their policy.
            expect(comp.reviewAssignments()).toEqual([
                { sign: '+', entry: 'de.example.SortingTest#sorts', file: 'SecurityPolicy.yaml' },
                { sign: '−', entry: 'de.example.SortingTest', file: 'SecurityPolicy.yaml', released: ['merges', 'inherited'] },
            ]);
            expect(comp.changeParts().testCases).toBe(comp.reviewAssignments().length);
            answerSaves();
            handlers.saveReviewed('Split');
            expect(sent().commitMessage).toBe('Split');
        });

        it('shows the problems instead of a diff, and closes with the reason when the server refuses the preview', () => {
            create();
            handlers.addPolicy();

            handlers.openReview();
            expect(api.previewPolicies).not.toHaveBeenCalled();
            expect(comp.reviewPreview()).toEqual({ files: [], frameworkVersion: undefined });
            expect(comp.reviewOpen()).toBe(true);

            handlers.onPolicyChange(withAssignment(comp.policies()[1], ['de.example.MergeTest'], []));
            api.previewPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400, error: { message: 'error.sandboxPolicyInvalid' } })));
            handlers.openReview();

            expect(comp.reviewOpen()).toBe(false);
            expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyInvalid', action: 'retry' });
            fixture.detectChanges();
            // Retry opens the review again instead of saving without a diff.
            api.previewPolicies.mockReturnValue(of(PREVIEW));
            element('sandbox-banner-retry')!.click();
            expect(comp.reviewOpen()).toBe(true);
            expect(api.savePolicies).not.toHaveBeenCalled();
        });

        it('ignores a preview that answers after a newer one or after the review closed', () => {
            create();
            editFirstPolicy();
            const first = new Subject<SandboxPolicyPreview>();
            const second = new Subject<SandboxPolicyPreview>();
            api.previewPolicies.mockReturnValueOnce(first).mockReturnValueOnce(second);
            handlers.openReview();
            handlers.openReview();

            second.next(PREVIEW);
            first.next({ files: [] });
            first.error(new HttpErrorResponse({ status: 500 }));
            expect(comp.reviewPreview()).toBe(PREVIEW);

            const late = new Subject<SandboxPolicyPreview>();
            api.previewPolicies.mockReturnValue(late);
            handlers.openReview();
            comp.reviewOpen.set(false);
            late.error(new HttpErrorResponse({ status: 500 }));
            expect(comp.banner()).toBeUndefined();
        });
    });

    describe('conflicts', () => {
        const NEWER = 'c'.repeat(40);
        const refusal = (message = 'error.sandboxPolicyChanged') => throwError(() => new HttpErrorResponse({ status: 409, error: { message } }));

        /** Saves an unsaved change after the tests repository moved on to other policies, which the server refuses. */
        function saveOnto(newer: SandboxPolicies): void {
            api.savePolicies.mockReturnValue(refusal());
            api.getPolicies.mockReturnValue(of(newer));
            save();
            fixture.detectChanges();
        }

        it('names who changed the tests repository and keeps the unsaved changes if the newer commit left their policies as they were', () => {
            create();
            editFirstPolicy();
            handlers.addPolicy();
            handlers.onPolicyChange(withAssignment(comp.policies()[1], ['de.example.MergeTest'], []));
            const changes = comp.totalChanges();
            const other = { policyPath: 'test/Other.yaml', document: { ...DOCUMENT, policyPath: 'test/Other.yaml' }, assignedTests: ['de.example.OtherTest'] };
            saveOnto(loaded(NEWER, [other]));

            expect(comp.banner()).toEqual({ kind: 'conflict', authorName: 'Instructor', hash: 'ccccccc' });
            expect(element('sandbox-banner-conflict')?.textContent).toContain('artemisApp.sandbox.editor.banner.conflictText');

            element('sandbox-banner-reload')!.click();
            expect(comp.discardOpen()).toBe(false);
            expect(comp.banner()?.kind).toBe('info');
            expect(comp.totalChanges()).toBe(changes);
            expect(comp.policies().map((policy) => policy.file?.policyPath)).toEqual(['test/SecurityPolicy.yaml', 'test/Other.yaml', undefined]);
            answerSaves();
            save();
            expect(sent().baseCommitHash).toBe(NEWER);
        });

        it('keeps a staged deletion of a policy that the newer commit left as it was', () => {
            const second = { policyPath: 'test/Second.yaml', content: 'a: 1', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] };
            api.getPolicies.mockReturnValue(of(loaded(HASH, [second])));
            create();
            handlers.askDeletePolicy(comp.policies()[1]);
            handlers.deletePolicy();
            saveOnto(loaded(NEWER, [second]));

            handlers.reload();

            expect(comp.policies()).toHaveLength(1);
            expect(comp.deletedPolicies()).toHaveLength(1);
        });

        it('asks before it discards the unsaved changes to a policy that the newer commit changed, then reads the policies again', () => {
            create();
            editFirstPolicy();
            let reloads = 0;
            comp.reloadRequested.subscribe(() => reloads++);
            const newer = loaded(NEWER);
            newer.policies![0].content = 'changed: true\n';
            saveOnto(newer);

            handlers.reload();
            expect(comp.discardOpen()).toBe(true);
            expect(comp.discardWarning().key).toBe('artemisApp.sandbox.editor.discard.reloadWarning');
            expect(comp.totalChanges()).toBeGreaterThan(0);
            expect(reloads).toBe(0);

            handlers.discard();
            expect(comp.totalChanges()).toBe(0);
            expect(reloads).toBe(1);
            // Discarding later changes returns to the policies as loaded.
            handlers.discard();
            expect(reloads).toBe(1);
        });

        it('shows a conflict of the preview without a name while the lookup fails, and offers Reload again after a failed reload', () => {
            create();
            editFirstPolicy();
            api.previewPolicies.mockReturnValue(refusal('error.sandboxConcurrentChange'));
            api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

            handlers.openReview();
            fixture.detectChanges();
            expect(comp.reviewOpen()).toBe(false);
            expect(element('sandbox-banner-conflict')?.textContent).toContain('artemisApp.sandbox.editor.banner.conflictTextUnknown');

            element('sandbox-banner-reload')!.click();
            fixture.detectChanges();
            expect(element('sandbox-banner-reload-failed')).not.toBeNull();
            expect(comp.totalChanges()).toBeGreaterThan(0);
            expect(element('sandbox-banner-reload')).not.toBeNull();
        });
    });

    describe('YAML', () => {
        it('shows a policy without unsaved changes as committed', () => {
            create();
            element('sandbox-policy-tab-yaml')!.click();
            fixture.detectChanges();

            expect(comp.yamlUnsaved()).toBe('thisPolicyFileCompliesToThePolicyVersion: 1\n');
            expect(api.previewPolicies).not.toHaveBeenCalled();
            expect(element('sandbox-yaml-code')?.textContent).toContain('thisPolicyFileCompliesToThePolicyVersion');
        });

        it('renders a policy with unsaved changes through the preview, and only the latest rendering applies', () => {
            create();
            editFirstPolicy();
            const first = new Subject<SandboxPolicyPreview>();
            api.previewPolicies.mockReturnValueOnce(first).mockReturnValue(of(PREVIEW));

            handlers.renderYamlUnsaved();
            handlers.renderYamlUnsaved();
            first.next({ files: [{ path: 'test/SecurityPolicy.yaml', after: 'old' }] });

            expect(comp.yamlUnsaved()).toBe('a: 2\n');
        });

        it('says that a policy with problems or one the server cannot render is not rendered', () => {
            create();
            handlers.addPolicy();

            handlers.renderYamlUnsaved();
            expect(comp.yamlUnsavedFailed()).toBe(true);
            expect(api.previewPolicies).not.toHaveBeenCalled();

            handlers.onPolicyChange(withAssignment(comp.policies()[1], ['de.example.MergeTest'], []));
            api.previewPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            handlers.renderYamlUnsaved();
            expect(comp.yamlUnsavedFailed()).toBe(true);

            // A retry shows that it renders again while its answer is pending.
            api.previewPolicies.mockReturnValue(new Subject());
            handlers.renderYamlUnsaved();
            expect(comp.yamlUnsavedFailed()).toBe(false);
        });

        it('says that a read-only policy without text cannot be shown instead of rendering it forever', () => {
            api.getPolicies.mockReturnValue(of(loaded(HASH, [{ policyPath: 'test/Gone.yaml', readOnlyReason: 'YAML_ERROR' }])));
            create();
            comp.selectedPolicyId.set('test/Gone.yaml');

            handlers.renderYamlUnsaved();

            expect(comp.yamlUnsaved()).toBeUndefined();
            expect(comp.yamlUnsavedFailed()).toBe(true);
            expect(api.previewPolicies).not.toHaveBeenCalled();
        });
    });

    it('starts the builds of a saved change whose processing failed without saving it again', () => {
        create();
        editFirstPolicy();
        let reloads = 0;
        comp.reloadRequested.subscribe(() => reloads++);
        const configurations: SandboxConfiguration[] = [];
        comp.configurationChange.subscribe((configuration) => configurations.push(configuration));
        const failure = () => throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } }));
        api.savePolicies.mockReturnValue(failure());

        save();
        fixture.detectChanges();

        // The change is saved, so there is nothing left to save, and the policies are read again.
        expect(comp.totalChanges()).toBe(0);
        expect(reloads).toBe(1);
        const failed = { kind: 'failed', message: 'error.sandboxProcessingFailed', action: 'resume' };
        expect(comp.banner()).toEqual(failed);

        // Discarding later changes keeps Retry, because the builds of the saved change still have not started.
        editFirstPolicy();
        handlers.discard();
        fixture.detectChanges();
        expect(comp.banner()).toEqual(failed);

        sandboxApi.resumeProcessing.mockReturnValueOnce(failure());
        element('sandbox-banner-retry')!.click();
        expect(comp.banner()).toEqual(failed);

        const resumed = configured('3.3.0');
        sandboxApi.resumeProcessing.mockReturnValueOnce(of(resumed));
        element('sandbox-banner-retry')!.click();
        expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.resumed' });
        expect(configurations).toEqual([resumed]);
        expect(api.savePolicies).toHaveBeenCalledOnce();
    });

    it('translates the save bar and the problems again when the language changes', () => {
        create();
        editFirstPolicy();
        const translateService = TestBed.inject(TranslateService) as unknown as MockTranslateService;
        let language = 'en';
        vi.spyOn(translateService, 'instant').mockImplementation((key: string | string[]) => `${language}:${key}`);
        expect(comp.changeText()).toContain('en:');

        language = 'de';
        translateService.use('de');

        expect(comp.changeText()).toContain('de:');
        expect(comp.changeText()).not.toContain('en:');
    });

    it('ignores the structure of the previous commit when it answers after the policies of a newer commit were shown', () => {
        create();
        const structure$ = new Subject<SandboxTestStructure>();
        api.getTestStructure.mockReturnValue(structure$);
        handlers.requestStructure();

        (comp as unknown as { apply(policies: LoadedPolicies): void }).apply(toLoadedPolicies(loaded('e'.repeat(40))));
        structure$.next({ testClasses: [] });

        expect(comp.structure()).toBeUndefined();
    });

    it('does not save while the policies load, while the card changes the repository or while a save runs', () => {
        create();
        editFirstPolicy();
        const pending = new Subject<SandboxPolicySaveResult>();
        api.savePolicies.mockReturnValue(pending);

        fixture.componentRef.setInput('locked', true);
        save();
        expect(api.savePolicies).not.toHaveBeenCalled();
        expect(comp.editingDisabled()).toBe(true);

        fixture.componentRef.setInput('locked', false);
        comp.loading.set(true);
        save();
        expect(api.savePolicies).not.toHaveBeenCalled();

        comp.loading.set(false);
        save();
        save();
        expect(api.savePolicies).toHaveBeenCalledOnce();
        expect(comp.isSaving()).toBe(true);
        expect(comp.banner()).toEqual({ kind: 'saving' });
        // A configuration the card settles on meanwhile does not read the policies the save is about to replace.
        fixture.componentRef.setInput('configuration', configured('3.3.0'));
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledOnce();
    });

    it('reads a configuration that arrives during a save once the refused save is discarded, so new saves start from it', () => {
        create();
        editFirstPolicy();
        const pending = new Subject<SandboxPolicySaveResult>();
        api.savePolicies.mockReturnValueOnce(pending);
        save();
        expect(comp.isSaving()).toBe(true);

        // The card settles on the configuration of a change that someone else committed meanwhile, e.g. a change of the Ares version.
        fixture.componentRef.setInput('configuration', configured('3.3.0'));
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledOnce();

        // The save is refused because of that change, and its changes stay.
        pending.error(new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxPolicyChanged' } }));
        fixture.detectChanges();
        expect(comp.banner()?.kind).toBe('conflict');
        expect(comp.totalChanges()).toBeGreaterThan(0);
        // The conflict looks up who changed the repository.
        expect(api.getPolicies).toHaveBeenCalledTimes(2);

        api.getPolicies.mockReturnValue(of(loaded('d'.repeat(40))));
        handlers.discard();
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledTimes(3);
        expect(comp.loaded()?.baseCommitHash).toBe('d'.repeat(40));

        editFirstPolicy();
        answerSaves();
        save();
        expect(sent().baseCommitHash).toBe('d'.repeat(40));
    });

    it('reads a configuration that arrives during a save once the save succeeded', () => {
        create();
        editFirstPolicy();
        const pending = new Subject<SandboxPolicySaveResult>();
        api.savePolicies.mockReturnValueOnce(pending);
        save();

        fixture.componentRef.setInput('configuration', configured('3.3.0'));
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledOnce();

        api.getPolicies.mockReturnValue(of(loaded('d'.repeat(40))));
        pending.next({ policies: { baseCommitHash: 'b'.repeat(40), lastCommit: { hash: 'b'.repeat(40) }, policies: [] } });
        pending.complete();
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledTimes(2);
        expect(comp.loaded()?.baseCommitHash).toBe('d'.repeat(40));
    });

    it('drops the answers that arrive after the editor is destroyed', () => {
        const pending = new Subject<SandboxPolicySaveResult>();
        api.savePolicies.mockReturnValue(pending);
        create();
        editFirstPolicy();
        const configurations: SandboxConfiguration[] = [];
        comp.configurationChange.subscribe((configuration) => configurations.push(configuration));
        save();
        expect(pending.observed).toBe(true);

        fixture.destroy();

        expect(pending.observed).toBe(false);
        pending.next({ policies: loaded('b'.repeat(40)), configuration: configured() });
        expect(configurations).toEqual([]);
    });

    it('ignores a load that started before a save once the save answers', () => {
        create();
        editFirstPolicy();
        answerSaves();
        const stale = new Subject<SandboxPolicies>();
        api.getPolicies.mockReturnValue(stale);
        handlers.retryLoad();
        comp.loading.set(false);

        save();
        stale.next(loaded('d'.repeat(40)));

        expect(comp.loaded()?.baseCommitHash).toBe('b'.repeat(40));
    });

    it('loads the test structure of the commit the policies are based on once, and again after a failure', () => {
        const structure: SandboxTestStructure = { testClasses: [{ qualifiedName: 'de.example.SortingTest', testCases: ['sorts'], testClass: true }] };
        api.getTestStructure.mockReturnValue(of(structure));
        create();

        handlers.requestStructure();
        handlers.requestStructure();
        expect(api.getTestStructure).toHaveBeenCalledOnce();
        expect(api.getTestStructure).toHaveBeenCalledWith(42, HASH, OWN_ERRORS);
        expect(comp.structure()).toEqual(structure);

        // Policies of another commit need the test cases of that commit.
        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        handlers.retryLoad();
        expect(comp.structure()).toBeUndefined();
        api.getTestStructure.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        handlers.requestStructure();
        expect(api.getTestStructure).toHaveBeenLastCalledWith(42, 'c'.repeat(40), OWN_ERRORS);
        // Instead of waiting forever, the dialog shows no test cases, the test cases offer Retry, and the next request tries again.
        expect(comp.structure()).toEqual({ testClasses: [] });
        expect(comp.structureFailed()).toBe(true);
        api.getTestStructure.mockReturnValue(of(structure));
        handlers.requestStructure();
        expect(api.getTestStructure).toHaveBeenCalledTimes(3);
        expect(comp.structure()).toEqual(structure);
        expect(comp.structureFailed()).toBe(false);
    });

    it('applies only the answer to the latest request of the test structure', () => {
        const first = new Subject<SandboxTestStructure>();
        const second = new Subject<SandboxTestStructure>();
        api.getTestStructure.mockReturnValueOnce(first).mockReturnValueOnce(second);
        create();
        handlers.requestStructure();
        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        handlers.retryLoad();
        handlers.requestStructure();

        second.next({ testClasses: [] });
        first.next({ testClasses: [{ qualifiedName: 'de.example.OldTest' }] });
        first.error(new HttpErrorResponse({ status: 500 }));

        expect(comp.structure()).toEqual({ testClasses: [] });
    });

    it('labels the tests of the other policies with the policy that uses them', () => {
        api.getPolicies.mockReturnValue(
            of(loaded(HASH, [{ policyPath: 'test/Second.yaml', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] }])),
        );
        create();
        const [first, second] = comp.policies();

        expect(comp.otherTestsByPolicy().get(first.id)).toEqual(new Map([['de.example.OtherTest', 'Second']]));
        expect(comp.otherTestsByPolicy().get(second.id)).toEqual(new Map([['de.example.SortingTest', 'Security Policy']]));
    });

    it('shows the policies read-only to users who may not save them', () => {
        editor = false;
        create();
        fixture.detectChanges();

        expect(comp.canSave()).toBe(false);
        expect(comp.editingDisabled()).toBe(true);
        expect((element('sandbox-policies-add') as HTMLButtonElement).disabled).toBe(true);
    });

    it('names the policies it cannot edit and links to the tests repository', () => {
        api.getPolicies.mockReturnValue(of(loaded(HASH, [{ policyPath: 'test/Broken.yaml', content: 'policy: [', readOnlyReason: PolicyReadOnlyReason.YamlError, errorLine: 1 }])));
        create();

        expect(comp.readOnlyPolicies().map((policy) => policy.id)).toEqual(['test/Broken.yaml']);
        expect(comp.repositoryLink()).toEqual(['/course-management', 7, 'programming-exercises', 42, 'repository', 'TESTS']);
        expect(element('sandbox-banner-read-only')?.textContent).toContain('artemisApp.sandbox.editor.policy.readOnlyReason.YAML_ERROR');
        expect(element('sandbox-banner-open-repository')).not.toBeNull();
        // A policy the editor cannot read is not saved and keeps no other policy from being saved.
        editFirstPolicy();
        expect(comp.problems()).toEqual([]);
    });

    it('links to the tests repository of an exam exercise through its exam', () => {
        create();
        const examExercise = exercise();
        examExercise.course = undefined;
        examExercise.exerciseGroup = { id: 5, exam: { id: 3, course: { id: 7 } as Course } as Exam } as ExerciseGroup;
        fixture.componentRef.setInput('programmingExercise', examExercise);

        expect(comp.repositoryLink()).toEqual(['/course-management', 7, 'exams', 3, 'exercise-groups', 5, 'programming-exercises', 42, 'repository', 'TESTS']);
    });

    it('offers no link to the tests repository of an exercise without a course', () => {
        create();
        const withoutCourse = exercise();
        withoutCourse.course = undefined;
        fixture.componentRef.setInput('programmingExercise', withoutCourse);

        expect(comp.repositoryLink()).toBeUndefined();
    });

    it('lets a policy that no test used before keep having none while it keeps its file', () => {
        api.getPolicies.mockReturnValue(of(loaded(HASH, [{ policyPath: 'test/Unused.yaml', document: { ...DOCUMENT, policyPath: 'test/Unused.yaml' }, assignedTests: [] }])));
        create();
        const unused = comp.policies()[1];

        handlers.onPolicyChange({ ...unused, working: withRows(unused.working!, 'packages', [{ packageName: 'org.apache.commons' }]) });
        expect(comp.problems()).toEqual([]);

        // Renamed, it would be written to another file, which no test uses.
        handlers.onPolicyChange({ ...comp.policies()[1], name: 'Renamed' });
        expect(comp.problems()).toEqual(['artemisApp.sandbox.editor.problem.noTests']);
    });

    it('shows the failures of its requests itself, without the error alert of the interceptor', () => {
        create();
        editFirstPolicy();
        answerSaves();
        handlers.requestStructure();
        save();

        const contexts = [api.getPolicies, api.getTestStructure, api.savePolicies].map((method) => method.mock.calls[0].at(-1).context as HttpContext);
        expect(contexts.map((context) => context.get(SKIP_HTTP_ERROR_ALERT))).toEqual([true, true, true]);
    });

    it('numbers new policies also when the translations could not be loaded', () => {
        create();
        // Without translations every key yields the same marker, whatever the number.
        vi.spyOn(TestBed.inject(TranslateService), 'instant').mockImplementation((key: string | string[]) => `translation-not-found[${String(key)}]`);

        handlers.addPolicy();
        handlers.addPolicy();

        expect(comp.policies().map((policy) => policy.name)).toEqual(['Security Policy', 'Security Policy 2', 'Security Policy 3']);
    });

    it('declares the helper classes of the existing policy in a new one', () => {
        api.getPolicies.mockReturnValue(
            of({ ...loaded(), policies: [{ ...loaded().policies![0], document: { ...DOCUMENT, testClasses: ['de.example.SortingTest', 'de.example.Helper'] } }] }),
        );
        create();

        handlers.addPolicy();

        const added = comp.policies()[1];
        expect(added.extraClasses).toEqual(['de.example.Helper']);
        expect(added.working?.testClasses).toEqual(['de.example.Helper']);
        expect(added.tests).toEqual([]);
    });

    it('starts a new policy with the resource accesses the existing policy permits in the editor', () => {
        create();
        editFirstPolicy();

        handlers.addPolicy();

        const [first, added] = comp.policies();
        expect(added.working?.packages).toEqual(first.working?.packages);
        expect(added.working?.files).toEqual(first.working?.files);
        // The new file lists them, so each counts as a change of the new policy.
        expect(comp.summaries().get(added.id)?.restrictions).toBeGreaterThan(0);
    });

    describe('policy suggestion', () => {
        function createFor(instructor: boolean, configuration: SandboxConfiguration | undefined = configured()): void {
            fixture = TestBed.createComponent(SandboxPolicyEditorComponent);
            comp = fixture.componentInstance;
            handlers = comp as unknown as Handlers;
            const programmingExercise = exercise();
            programmingExercise.isAtLeastInstructor = instructor;
            fixture.componentRef.setInput('programmingExercise', programmingExercise);
            fixture.componentRef.setInput('configuration', configuration);
            fixture.detectChanges();
        }

        it('offers the suggestion to an instructor while the sandbox is configured, on a server that offers it', () => {
            suggestionOffered = true;
            createFor(true);
            expect(element('sandbox-policies-suggest')).not.toBeNull();
        });

        it('does not offer the suggestion to a non-instructor, without the server feature or while the sandbox is not configured', () => {
            suggestionOffered = true;
            createFor(false);
            expect(element('sandbox-policies-suggest')).toBeNull();

            suggestionOffered = false;
            createFor(true);
            expect(element('sandbox-policies-suggest')).toBeNull();

            suggestionOffered = true;
            createFor(true, { ...configured(), status: 'MISCONFIGURED' } as SandboxConfiguration);
            expect(element('sandbox-policies-suggest')).toBeNull();
        });

        it('opens the suggestion and lets the card read the policies again once it closes', () => {
            suggestionOffered = true;
            createFor(true);
            let reloads = 0;
            comp.reloadRequested.subscribe(() => reloads++);

            element('sandbox-policies-suggest')!.click();
            fixture.detectChanges();
            const suggestion = comp as unknown as {
                suggestionOpen: WritableSignal<boolean>;
                suggestionRequested: () => boolean;
                onSuggestionClosed: (visible: boolean) => void;
                onSuggestionSaveSettled: () => void;
            };
            expect(suggestion.suggestionOpen()).toBe(true);
            expect(suggestion.suggestionRequested()).toBe(true);

            suggestion.onSuggestionClosed(true);
            expect(reloads).toBe(0);
            // A save that settles while the dialog is open is read once the dialog closes.
            suggestion.onSuggestionSaveSettled();
            expect(reloads).toBe(0);
            suggestion.suggestionOpen.set(false);
            suggestion.onSuggestionClosed(false);
            expect(reloads).toBe(1);
            // A save that settles after the dialog closed may have committed after that reload.
            suggestion.onSuggestionSaveSettled();
            expect(reloads).toBe(2);
        });
    });

    describe('library scanning', () => {
        const SCANNING = 'JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION';
        const scanned = (hash = HASH): SandboxPolicies => {
            const policies = loaded(hash);
            policies.policies![0].document = { ...DOCUMENT, languageConfiguration: SCANNING };
            return policies;
        };

        it('offers to scan the libraries only if the build attaches the Ares agent', () => {
            create();
            fixture.detectChanges();

            expect(comp.scanning()).toBe(false);
            expect(comp.scanDisabled()).toBe(true);
            expect(element('sandbox-scan-unavailable')).not.toBeNull();

            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            handlers.retryLoad();
            fixture.detectChanges();
            expect(comp.scanDisabled()).toBe(false);
            expect(element('sandbox-scan-unavailable')).toBeNull();
        });

        it('saves only the switched language configuration of the committed policies and keeps the unsaved changes', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            editFirstPolicy();
            const saved = scanned('e'.repeat(40));
            api.savePolicies.mockReturnValue(of({ policies: saved, configuration: configured() }));

            handlers.requestScan(true);
            expect(comp.scanDialogOpen()).toBe(true);
            expect(comp.shownScanning()).toBe(true);
            handlers.switchScanning();

            const change = sent();
            expect(change.commitMessage).toBe('artemisApp.sandbox.editor.scanOn.commitMessage');
            expect(change.policies).toEqual([
                { previousPolicyPath: 'test/SecurityPolicy.yaml', document: { ...DOCUMENT, languageConfiguration: SCANNING }, assignedTests: ['de.example.SortingTest'] },
            ]);
            // The unsaved changes are rebased onto the commit of the switch.
            expect(comp.loaded()?.baseCommitHash).toBe('e'.repeat(40));
            expect(comp.scanning()).toBe(true);
            expect(comp.pendingScan()).toBeUndefined();
            expect(comp.totalChanges()).toBe(2);
            expect(comp.policies()[0].working?.languageConfiguration).toBe(SCANNING);
            expect(comp.banner()).toEqual({ kind: 'saved', hash: 'eeeeeee', scan: 'scanOn' });
        });

        it('lets a policy that scans stop scanning without the agent, and a new policy follows the committed policies', () => {
            api.getPolicies.mockReturnValue(of(scanned()));
            create();
            handlers.addPolicy();
            // Without the agent a new policy cannot start scanning, so it starts with the same checks without scanning, which it can save.
            expect(comp.policies()[1].working?.languageConfiguration).toBe('JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ');
            expect(comp.scanDisabled()).toBe(false);
            api.savePolicies.mockReturnValue(of({ policies: loaded('f'.repeat(40)), configuration: configured() }));

            handlers.requestScan(false);
            handlers.switchScanning();

            expect(sent().policies![0].document?.languageConfiguration).toBe('JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ');
            expect(comp.scanning()).toBe(false);
            expect(comp.policies()[1].working?.languageConfiguration).toBe('JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ');
            expect(comp.banner()).toEqual({ kind: 'saved', hash: 'fffffff', scan: 'scanOff' });
        });

        it('waits for a read-only policy to be fixed and returns the switch when the instructor cancels', () => {
            api.getPolicies.mockReturnValue(
                of({ ...loaded(HASH, [{ policyPath: 'test/Broken.yaml', content: 'policy: [', readOnlyReason: PolicyReadOnlyReason.YamlError }]), scanAvailable: true }),
            );
            create();
            expect(comp.scanBlockedByReadOnly()).toBe(true);
            expect(comp.scanDisabled()).toBe(true);
            handlers.requestScan(true);
            expect(comp.scanDialogOpen()).toBe(false);

            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            handlers.retryLoad();
            handlers.requestScan(true);
            handlers.cancelScan();
            expect(comp.shownScanning()).toBe(false);
            // Without a pending request, confirming does nothing.
            handlers.switchScanning();
            expect(api.savePolicies).not.toHaveBeenCalled();
        });

        it('keeps the unsaved changes when a switch is refused, which is repeated with the switch itself', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            editFirstPolicy();
            api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400, error: { message: 'error.sandboxPolicyAgentMissing' } })));

            handlers.requestScan(true);
            handlers.switchScanning();
            fixture.detectChanges();

            expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyAgentMissing', action: undefined });
            expect(element('sandbox-banner-failed')).not.toBeNull();
            expect(element('sandbox-banner-retry')).toBeNull();
            expect(comp.shownScanning()).toBe(false);
            expect(comp.scanDisabled()).toBe(false);
            expect(comp.totalChanges()).toBe(2);
        });

        it('reads the current policies after a switch without unsaved changes was refused because the tests repository changed', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxPolicyChanged' } })));
            api.getPolicies.mockReturnValue(of({ ...scanned('c'.repeat(40)), scanAvailable: true }));
            handlers.requestScan(true);
            handlers.switchScanning();
            expect(comp.banner()?.kind).toBe('conflict');

            handlers.reload();

            expect(comp.scanning()).toBe(true);
            expect(comp.banner()).toBeUndefined();
        });

        it('keeps the unsaved changes and starts the builds again when only the processing of a switch failed', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            editFirstPolicy();
            let reloads = 0;
            comp.reloadRequested.subscribe(() => reloads++);
            api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));

            handlers.requestScan(true);
            handlers.switchScanning();

            expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxProcessingFailed', action: 'resume' });
            expect(comp.totalChanges()).toBe(2);
            expect(reloads).toBe(1);
        });

        it('rebases the unsaved changes onto the commit of a switch whose processing failed, so they can be saved after the builds started', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            editFirstPolicy();
            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
            const switched = 'd'.repeat(40);
            api.getPolicies.mockReturnValue(of({ ...scanned(switched), scanAvailable: true }));

            handlers.requestScan(true);
            handlers.switchScanning();

            // The committed policies of the switch are read, and the unsaved changes now start from them.
            expect(comp.loaded()?.baseCommitHash).toBe(switched);
            expect(comp.scanning()).toBe(true);
            expect(comp.totalChanges()).toBe(2);
            expect(comp.policies()[0].base?.languageConfiguration).toBe(SCANNING);
            expect(comp.policies()[0].working?.languageConfiguration).toBe(SCANNING);

            sandboxApi.resumeProcessing.mockReturnValueOnce(of(configured()));
            handlers.resumeProcessing();
            expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.resumed' });

            api.savePolicies.mockReturnValueOnce(of({ policies: scanned('a'.repeat(40)), configuration: configured() }));
            save();

            // The save is based on the commit of the switch and keeps scanning, so it is not refused as outdated.
            const change = sent();
            expect(change.baseCommitHash).toBe(switched);
            expect(change.policies![0].document?.languageConfiguration).toBe(SCANNING);
            expect(comp.banner()?.kind).toBe('saved');
        });

        it.each([
            ['a file access', { files: [] }],
            ['a timeout', { timeouts: ['5000'] }],
        ])('keeps the base of the unsaved changes if another instructor changed %s before the policies of a switch were read', (_, change) => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            editFirstPolicy();
            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
            const newer = scanned('d'.repeat(40));
            newer.policies![0].document = { ...newer.policies![0].document!, ...change };
            api.getPolicies.mockReturnValue(of({ ...newer, scanAvailable: true }));

            handlers.requestScan(true);
            handlers.switchScanning();

            // Taking the newer commit as the base would let the next save undo the change of the other instructor without a conflict.
            expect(comp.loaded()?.baseCommitHash).toBe(HASH);
            expect(comp.totalChanges()).toBe(2);
            expect(comp.policies()[0].base?.files).toEqual(DOCUMENT.files);
            expect(comp.policies()[0].base?.timeouts).toBeUndefined();

            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxPolicyChanged' } })));
            save();
            expect(sent().baseCommitHash).toBe(HASH);
            expect(comp.banner()?.kind).toBe('conflict');
        });

        it('counts every configuration that checks library calls as scanning, and stops a partial scan without the agent', () => {
            const second = {
                policyPath: 'test/Second.yaml',
                document: { ...DOCUMENT, policyPath: 'test/Second.yaml', languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION' },
                assignedTests: ['de.example.OtherTest'],
            };
            api.getPolicies.mockReturnValue(of(loaded(HASH, [second])));
            create();
            fixture.detectChanges();

            expect(comp.scanning()).toBe(true);
            expect(comp.partiallyScanning()).toBe(true);
            // Stopping needs no agent; scanning with every policy does.
            expect(comp.scanDisabled()).toBe(false);
            expect(element('sandbox-scan-partial')).not.toBeNull();
            expect((element('sandbox-scan-all') as HTMLButtonElement).disabled).toBe(true);
            handlers.requestScan(true);
            expect(comp.scanDialogOpen()).toBe(false);

            api.savePolicies.mockReturnValue(of({ policies: loaded('e'.repeat(40)), configuration: configured() }));
            handlers.requestScan(false);
            handlers.switchScanning();
            // Only the policy that scans changes.
            expect(sent().policies).toEqual([
                {
                    previousPolicyPath: 'test/Second.yaml',
                    document: { ...second.document, languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ' },
                    assignedTests: ['de.example.OtherTest'],
                },
            ]);
            expect(comp.scanning()).toBe(false);
        });

        it('keeps the analysis of a policy whose scanning a switch does not change', () => {
            const instrumented = {
                policyPath: 'test/Second.yaml',
                document: { ...DOCUMENT, policyPath: 'test/Second.yaml', languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION' },
                assignedTests: ['de.example.OtherTest'],
            };
            const analysed = {
                policyPath: 'test/Third.yaml',
                document: { ...DOCUMENT, policyPath: 'test/Third.yaml', languageConfiguration: 'JAVA_USING_GRADLE_WALA_AND_ASPECTJ' },
                assignedTests: ['de.example.ThirdTest'],
            };
            api.getPolicies.mockReturnValue(of({ ...loaded(HASH, [instrumented, analysed]), scanAvailable: true }));
            create();
            api.savePolicies.mockReturnValue(of({ policies: loaded('e'.repeat(40)), configuration: configured() }));

            // Scanning with every policy leaves the one that scans already, but switches the one that only analyses.
            comp.pendingScan.set(true);
            handlers.switchScanning();
            expect(sent().policies!.map((entry) => [entry.previousPolicyPath, entry.document?.languageConfiguration])).toEqual([
                ['test/SecurityPolicy.yaml', 'JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION'],
                ['test/Third.yaml', 'JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION'],
            ]);

            // Stopping changes only the policy that scans, not the one that analyses without scanning.
            api.getPolicies.mockReturnValue(of(loaded(HASH, [instrumented, analysed])));
            api.savePolicies.mockClear();
            create();
            api.savePolicies.mockReturnValue(of({ policies: loaded('f'.repeat(40)), configuration: configured() }));
            comp.pendingScan.set(false);
            handlers.switchScanning();
            expect(sent().policies!.map((entry) => [entry.previousPolicyPath, entry.document?.languageConfiguration])).toEqual([
                ['test/Second.yaml', 'JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ'],
            ]);
        });

        it('scans with every policy when only some scan, saving only those that do not scan yet', () => {
            const second = { policyPath: 'test/Second.yaml', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] };
            const policies = { ...scanned(), policies: [...scanned().policies!, second], scanAvailable: true };
            api.getPolicies.mockReturnValue(of(policies));
            create();
            fixture.detectChanges();
            api.savePolicies.mockReturnValue(of({ policies: scanned('e'.repeat(40)), configuration: configured() }));

            element('sandbox-scan-all')!.click();
            expect(comp.scanDialogOpen()).toBe(true);
            expect(comp.pendingScan()).toBe(true);
            handlers.switchScanning();

            expect(sent().policies).toEqual([
                { previousPolicyPath: 'test/Second.yaml', document: { ...second.document, languageConfiguration: SCANNING }, assignedTests: ['de.example.OtherTest'] },
            ]);
            expect(comp.partiallyScanning()).toBe(false);

            // A switch that changes no policy saves nothing.
            api.savePolicies.mockClear();
            comp.pendingScan.set(true);
            handlers.switchScanning();
            expect(api.savePolicies).not.toHaveBeenCalled();
            expect(comp.pendingScan()).toBeUndefined();
        });

        it('leaves the switch as it was when the switch cannot be saved now', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            handlers.requestScan(true);
            comp.loading.set(true);

            handlers.switchScanning();

            expect(api.savePolicies).not.toHaveBeenCalled();
            expect(comp.pendingScan()).toBeUndefined();
        });
    });
});
