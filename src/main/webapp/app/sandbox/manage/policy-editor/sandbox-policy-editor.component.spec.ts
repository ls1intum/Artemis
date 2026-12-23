import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpContext, HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { Subject, of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { AccountService } from 'app/core/auth/account.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { SandboxConfiguration } from 'app/openapi/model/sandbox-configuration';
import { PolicyReadOnlyReason } from 'app/openapi/model/policy-read-only-reason';
import { SandboxPolicies } from 'app/openapi/model/sandbox-policies';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';
import { SandboxPolicyDocument } from 'app/openapi/model/sandbox-policy-document';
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
    openYaml(policy: EditorPolicy): void;
    renderYamlUnsaved(): void;
    retrySave(): void;
    retryLoad(): void;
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
    let editor: boolean;

    beforeEach(() => {
        editor = true;
        api = {
            getPolicies: vi.fn().mockReturnValue(of(loaded())),
            getTestStructure: vi.fn().mockReturnValue(of({ testClasses: [] })),
            previewPolicies: vi.fn().mockReturnValue(of(PREVIEW)),
            savePolicies: vi.fn(),
        };
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideRouter([]),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: SandboxPolicyApi, useValue: api },
                { provide: AccountService, useValue: { isAtLeastEditorForExercise: () => editor } },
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

    it('loads the policies of the exercise and shows one panel per policy', () => {
        create();
        comp.sectionCollapsed.set(false);
        fixture.detectChanges();

        expect(api.getPolicies).toHaveBeenCalledWith(42, OWN_ERRORS);
        expect(comp.policies().map((policy) => policy.name)).toEqual(['Security Policy']);
        expect(comp.shortBaseCommit()).toBe('aaaaaaa');
        expect(element('sandbox-policy-file')?.textContent).toContain('SecurityPolicy.yaml');
        // Without changes there is nothing to save or discard, so the bar says that everything is saved and offers no buttons.
        expect(element('sandbox-policies-save-bar-idle')?.textContent).toContain('artemisApp.sandbox.editor.saveBar.nothing');
        expect(element('sandbox-policies-save-bar-idle')?.querySelector('button')).toBeNull();
        expect(comp.editingDisabled()).toBe(false);
    });

    it('shows the loading state, then a failed load with a retry', () => {
        const answer = new Subject<SandboxPolicies>();
        api.getPolicies.mockReturnValue(answer);
        create();
        comp.sectionCollapsed.set(false);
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
        comp.sectionCollapsed.set(false);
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

    it('reads the policies again when the card settles on another configuration and keeps the unsaved changes on top of them', () => {
        create();
        expect(api.getPolicies).toHaveBeenCalledOnce();

        fixture.componentRef.setInput('configuration', configured('3.3.0'));
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledTimes(2);

        editFirstPolicy();
        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        fixture.componentRef.setInput('configuration', configured('3.4.1'));
        fixture.detectChanges();

        // A change of the card, e.g. of the version, is a new commit, which the unsaved changes are rebased onto without a message.
        expect(api.getPolicies).toHaveBeenCalledTimes(3);
        expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
        expect(comp.totalChanges()).toBe(2);
        expect(comp.banner()).toBeUndefined();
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
        comp.sectionCollapsed.set(false);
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

    it('adds a policy with a name no other policy has, from the derived template when no policy is committed', () => {
        api.getPolicies.mockReturnValue(of({ ...loaded(), policies: [] }));
        create();
        comp.sectionCollapsed.set(false);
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
        expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyStale' });
        expect(comp.totalChanges()).toBeGreaterThan(0);

        // A key without a translation falls back to the English title of the server.
        vi.spyOn(translate, 'instant').mockImplementation((key: string | string[]) => (key === 'error.unknownKey' ? 'translation-not-found[error.unknownKey]' : String(key)));
        api.savePolicies.mockReturnValueOnce(refusal({ message: 'error.unknownKey', title: 'Refused', params: null }));
        handlers.retrySave();
        expect(comp.banner()).toEqual({ kind: 'failed', message: 'Refused' });

        api.savePolicies.mockReturnValueOnce(refusal({ detail: 'Details' }));
        handlers.retrySave();
        expect(comp.banner()).toEqual({ kind: 'failed', message: 'Details' });

        api.savePolicies.mockReturnValueOnce(refusal(undefined));
        handlers.retrySave();
        expect(comp.banner()).toEqual({ kind: 'failed', message: 'artemisApp.sandbox.editor.banner.failedGeneric' });

        answerSaves();
        handlers.retrySave();
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
    });

    it('reads the policies again when the save is pushed but could not be read back', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPolicySavedButNotRead' } })));
        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));

        const stale: boolean[] = [];
        comp.configurationStale.subscribe((processed) => stale.push(processed));

        save();

        expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.savedButNotRead' });
        expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
        expect(comp.totalChanges()).toBe(0);
        // The answer did not bring the configuration the save committed, so the card reads it again; the save was processed.
        expect(stale).toEqual([true]);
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

    it('asks the card to read the configuration once reading the saved policies succeeds, also after a failed first read', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPolicySavedButNotRead' } })));
        api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        let stale = 0;
        comp.configurationStale.subscribe(() => stale++);

        save();
        expect(comp.loadFailed()).toBe(true);
        expect(stale).toBe(0);

        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        (comp as unknown as { retryLoad(): void }).retryLoad();

        expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
        expect(stale).toBe(1);
    });

    it('resumes the processing of a pushed save with the same request, also after discarding', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        comp.sectionCollapsed.set(false);

        save();
        fixture.detectChanges();
        const first = sent();
        expect(comp.banner()).toEqual({ kind: 'processingFailed' });
        expect(element('sandbox-banner-processing-failed')).not.toBeNull();
        // The push succeeded, so the editor shows the pushed policies.
        expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));

        // Neither discarding nor dismissing hides that the processing still has to be resumed.
        handlers.discard();
        expect(comp.banner()).toEqual({ kind: 'processingFailed' });
        handlers.dismissBanner();
        expect(comp.banner()).toEqual({ kind: 'processingFailed' });

        // A Retry that fails, e.g. without a connection, keeps the pushed change for the next Retry, which stays available while editing waits for it.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
        element('sandbox-banner-retry')!.click();
        fixture.detectChanges();
        expect(sent()).toBe(first);
        // The change stays committed, so the banner keeps saying so and shows why the Retry failed, not that nothing was saved.
        expect(element('sandbox-banner-failed')).toBeNull();
        expect(element('sandbox-banner-processing-failed')).not.toBeNull();
        expect(element('sandbox-banner-retry-error')).not.toBeNull();
        expect(comp.editingDisabled()).toBe(true);
        expect(comp.retryDisabled()).toBe(false);
        expect((element('sandbox-banner-retry') as HTMLButtonElement).disabled).toBe(false);

        answerSaves();
        element('sandbox-banner-retry')!.click();
        expect(sent()).toBe(first);
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
        handlers.dismissBanner();
        expect(comp.banner()).toBeUndefined();
    });

    it('stops offering Retry for a save whose processing failed once the policies changed since, and shows the current policies', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        comp.sectionCollapsed.set(false);
        save();
        fixture.detectChanges();
        expect(comp.banner()).toEqual({ kind: 'processingFailed' });

        // Someone pushed on top of the save, so the server refuses its request.
        api.getPolicies.mockReturnValue(of(loaded('d'.repeat(40))));
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxPolicyChanged' } })));
        element('sandbox-banner-retry')!.click();
        fixture.detectChanges();

        expect(element('sandbox-banner-processing-failed')).toBeNull();
        // A notice without Retry, since nothing is left to send again.
        expect(comp.banner()?.kind).toBe('info');
        expect(element('sandbox-banner-retry')).toBeNull();
        expect(comp.loaded()?.baseCommitHash).toBe('d'.repeat(40));
        expect(comp.editingDisabled()).toBe(false);
    });

    it('asks the card to read the configuration once the Retry of the failed recovery read reads the policies of the save', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPolicySavedButNotRead' } })));
        api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        const stale: boolean[] = [];
        comp.configurationStale.subscribe((processed) => stale.push(processed));
        save();
        fixture.detectChanges();
        expect(stale).toEqual([]);

        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        element('sandbox-policies-retry')!.click();

        expect(stale).toEqual([true]);
    });

    it('replaces the draft of a pushed save that waits for its policies when a change of the card reads them', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPolicySavedButNotRead' } })));
        api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        save();
        expect(comp.totalChanges()).toBeGreaterThan(0);

        // A change of the card brings a new configuration; the policies of the newer commit replace the saved draft instead of rebasing it.
        api.getPolicies.mockReturnValue(of(loaded('d'.repeat(40))));
        fixture.componentRef.setInput('configuration', { ...comp.configuration()!, frameworkVersion: '9.9.9' });
        fixture.detectChanges();

        expect(comp.loaded()?.baseCommitHash).toBe('d'.repeat(40));
        expect(comp.totalChanges()).toBe(0);
    });

    it('closes the review when a reload rebases its draft onto newer policies, and ignores the preview of the older draft', () => {
        create();
        editFirstPolicy();
        const preview$ = new Subject<SandboxPolicyPreview>();
        api.previewPolicies.mockReturnValue(preview$);
        handlers.openReview();
        expect(comp.reviewOpen()).toBe(true);

        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        (comp as unknown as { reload(announce: boolean): void }).reload(false);
        preview$.next({ files: [] });

        expect(comp.reviewOpen()).toBe(false);
        expect(comp.reviewPreview()).toBeUndefined();
    });

    it('keeps offering Retry for a save whose processing failed when a conflict only refuses the retry for now', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
        comp.sectionCollapsed.set(false);
        save();
        fixture.detectChanges();
        const first = sent();

        // A save of the exercise runs at the same time, so the server refuses the retry before it processes anything.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.exerciseSaveRunning' } })));
        element('sandbox-banner-retry')!.click();
        fixture.detectChanges();

        expect(comp.banner()?.kind).toBe('processingFailed');
        expect(element('sandbox-banner-retry-error')).not.toBeNull();
        expect((element('sandbox-banner-retry') as HTMLButtonElement).disabled).toBe(false);
        expect(comp.editingDisabled()).toBe(true);

        answerSaves();
        element('sandbox-banner-retry')!.click();
        expect(sent()).toBe(first);
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
    });

    it('fails a new save that a conflict only refuses for now, without showing a conflict of the policies', () => {
        create();
        editFirstPolicy();
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.exerciseSaveRunning' } })));
        comp.sectionCollapsed.set(false);
        save();
        fixture.detectChanges();

        expect(comp.banner()?.kind).toBe('failed');
        expect(element('sandbox-banner-conflict')).toBeNull();
        expect(comp.totalChanges()).toBeGreaterThan(0);
    });

    it('keeps the exact request of a save whose answer was lost and pauses editing until Retry settles it', () => {
        create();
        editFirstPolicy();
        comp.sectionCollapsed.set(false);
        // The server may have committed the save, but its answer never arrived.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
        save();
        fixture.detectChanges();
        const first = sent();

        expect(comp.banner()).toEqual({ kind: 'outcomeUnknown', retryError: undefined });
        expect(element('sandbox-banner-outcome-unknown')).not.toBeNull();
        expect(element('sandbox-banner-failed')).toBeNull();
        expect(comp.totalChanges()).toBeGreaterThan(0);
        // Another change based on the same commit would conflict with the save if it was committed, so editing and saving pause.
        expect(comp.editingDisabled()).toBe(true);
        expect(comp.retryDisabled()).toBe(false);
        save();
        expect(api.savePolicies).toHaveBeenCalledOnce();
        handlers.dismissBanner();
        expect(comp.banner()).toEqual({ kind: 'outcomeUnknown' });

        // A gateway failure without an error of Artemis leaves the outcome open again; Retry sends the same request.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
        element('sandbox-banner-retry')!.click();
        fixture.detectChanges();
        expect(sent()).toBe(first);
        expect(comp.banner()?.kind).toBe('outcomeUnknown');
        expect(element('sandbox-banner-retry-error')).not.toBeNull();

        // A conflict that only refuses the request for now keeps it as well.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.exerciseSaveRunning' } })));
        element('sandbox-banner-retry')!.click();
        expect(sent()).toBe(first);
        expect(comp.banner()?.kind).toBe('outcomeUnknown');
        expect(comp.editingDisabled()).toBe(true);

        // A server failure with an error of Artemis, e.g. a push that failed before the server compared the request with the saved one, settles nothing either.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPushFailed' } })));
        element('sandbox-banner-retry')!.click();
        expect(sent()).toBe(first);
        expect(comp.banner()?.kind).toBe('outcomeUnknown');
        expect(comp.editingDisabled()).toBe(true);

        // Neither does a refusal before that comparison, e.g. because the course ended.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403, error: { message: 'error.courseEnded' } })));
        element('sandbox-banner-retry')!.click();
        expect(sent()).toBe(first);
        expect(comp.banner()?.kind).toBe('outcomeUnknown');
        expect(comp.editingDisabled()).toBe(true);

        // The server answers the repeat of a committed save with its commit.
        answerSaves();
        element('sandbox-banner-retry')!.click();
        expect(sent()).toBe(first);
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
        expect(comp.editingDisabled()).toBe(false);
    });

    it('keeps the request of a save whose push failed in a way that leaves open whether it landed', () => {
        create();
        editFirstPolicy();
        // The remote may have accepted the push although its acknowledgment was lost.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPushFailed' } })));
        save();
        const first = sent();
        expect(comp.banner()).toEqual({ kind: 'outcomeUnknown', retryError: undefined });
        expect(comp.editingDisabled()).toBe(true);

        answerSaves();
        handlers.retrySave();
        expect(sent()).toBe(first);
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
        expect(comp.editingDisabled()).toBe(false);
    });

    it('rebases the changes of a save whose answer was lost onto the current policies when the policies changed since or the server refuses its repeat', () => {
        api.getPolicies.mockReturnValue(
            of(loaded(HASH, [{ policyPath: 'test/Second.yaml', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] }])),
        );
        create();
        const stale: boolean[] = [];
        comp.configurationStale.subscribe((processed) => stale.push(processed));
        editFirstPolicy();
        handlers.askDeletePolicy(comp.policies()[1]);
        handlers.deletePolicy();
        // The save never reaches the server, and then someone else pushes, so the server can neither repeat nor confirm it.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
        save();
        api.getPolicies.mockReturnValue(of(loaded('d'.repeat(40))));
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxPolicyChanged' } })));
        handlers.retrySave();
        fixture.detectChanges();

        expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.unknownConflict' });
        // The changes may never have been committed, so the editor keeps them, rebased onto the current policies, which contain the save if it was committed.
        expect(api.getPolicies).toHaveBeenCalledTimes(2);
        expect(comp.loaded()?.baseCommitHash).toBe('d'.repeat(40));
        expect(comp.policies()[0].working?.packages).toEqual([{ packageName: 'org.apache.commons' }]);
        // The deleted policy is gone from the current policies, so there is nothing left to delete.
        expect(comp.deletedPolicies()).toEqual([]);
        expect(comp.editingDisabled()).toBe(false);
        // Someone else changed the repository, e.g. the Ares version, so the card reads its configuration again; the builds of the save are not known to have started.
        expect(stale).toEqual([false]);

        // A repeat that the server refuses as invalid can never settle the save either, so the editor keeps the changes the same way.
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
        save();
        api.getPolicies.mockReturnValue(of(loaded('e'.repeat(40))));
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { message: 'error.sandboxPolicyStale' } })));
        handlers.retrySave();
        fixture.detectChanges();

        expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.unknownRefused' });
        expect(api.getPolicies).toHaveBeenCalledTimes(3);
        expect(comp.loaded()?.baseCommitHash).toBe('e'.repeat(40));
        expect(comp.policies()[0].working?.packages).toEqual([{ packageName: 'org.apache.commons' }]);
        expect(comp.editingDisabled()).toBe(false);
        expect(stale).toEqual([false, false]);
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
        handlers.saveReviewed('Update');
        expect(api.savePolicies).not.toHaveBeenCalled();
        expect(comp.editingDisabled()).toBe(true);

        fixture.componentRef.setInput('locked', false);
        comp.loading.set(true);
        handlers.saveReviewed('Update');
        expect(api.savePolicies).not.toHaveBeenCalled();

        comp.loading.set(false);
        handlers.saveReviewed('Update');
        handlers.saveReviewed('Update');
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
        // The conflict was looked up, but the editor is still based on the policies it loaded.
        expect(comp.loaded()?.baseCommitHash).not.toBe('d'.repeat(40));

        api.getPolicies.mockClear();
        api.getPolicies.mockReturnValue(of(loaded('d'.repeat(40))));
        handlers.discard();
        fixture.detectChanges();
        expect(api.getPolicies).toHaveBeenCalledOnce();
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
        const preview = new Subject<SandboxPolicyPreview>();
        const pending = new Subject<SandboxPolicySaveResult>();
        api.previewPolicies.mockReturnValue(preview);
        api.savePolicies.mockReturnValue(pending);
        create();
        editFirstPolicy();
        const configurations: SandboxConfiguration[] = [];
        comp.configurationChange.subscribe((configuration) => configurations.push(configuration));
        handlers.openReview();
        expect(preview.observed).toBe(true);
        handlers.saveReviewed('Update');
        expect(pending.observed).toBe(true);

        fixture.destroy();

        expect(preview.observed).toBe(false);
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
        comp.sectionCollapsed.set(false);
        fixture.detectChanges();

        expect(comp.canSave()).toBe(false);
        expect(comp.editingDisabled()).toBe(true);
        expect(element('sandbox-policies-save-bar-idle')?.textContent).toContain('artemisApp.sandbox.editor.saveBar.editorsOnly');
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
            expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyInvalid', preview: true });
            fixture.detectChanges();
            // Nothing was going to be saved yet, so the banner does not say that saving failed.
            expect(element('sandbox-banner-failed')?.textContent).toContain('artemisApp.sandbox.editor.banner.reviewFailed');
            // Retry opens the review again instead of saving without a diff.
            api.previewPolicies.mockReturnValue(of(PREVIEW));
            handlers.retrySave();
            expect(comp.reviewOpen()).toBe(true);
            expect(api.savePolicies).not.toHaveBeenCalled();
        });

        it('offers Reload when the server refuses a change after the tests repository moved on, and keeps the unsaved changes', () => {
            create();
            handlers.addPolicy();
            handlers.onPolicyChange(withAssignment(comp.policies()[1], ['de.example.MergeTest'], []));
            const refused = () => throwError(() => new HttpErrorResponse({ status: 400, error: { message: 'error.sandboxPolicyFileExists' } }));
            // Someone else created a policy with the same file name meanwhile, so the preview of the head refuses it.
            const newer = loaded('c'.repeat(40));
            newer.lastCommit = { hash: 'c'.repeat(40), authorName: 'Other Instructor' };
            api.getPolicies.mockReturnValue(of(newer));
            api.previewPolicies.mockReturnValue(refused());

            handlers.openReview();
            fixture.detectChanges();

            expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyFileExists', preview: true, newer: { authorName: 'Other Instructor', hash: 'ccccccc' } });
            expect(element('sandbox-banner-failed-newer')?.textContent).toContain('artemisApp.sandbox.editor.banner.failedNewer');
            element('sandbox-banner-failed-reload')!.click();
            fixture.detectChanges();
            expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
            expect(comp.totalChanges()).toBeGreaterThan(0);
            // The editor is based on the newer commit now, so the refusal no longer offers Reload.
            expect(element('sandbox-banner-failed-reload')).toBeNull();

            // A refusal without a newer commit only names the reason, also for a save; an unknown author is not named.
            api.savePolicies.mockReturnValue(refused());
            api.previewPolicies.mockReturnValue(of(PREVIEW));
            handlers.openReview();
            handlers.saveReviewed('Add a policy');
            expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyFileExists' });
            api.getPolicies.mockReturnValue(of({ ...loaded('d'.repeat(40)), lastCommit: { hash: 'd'.repeat(40) } }));
            handlers.openReview();
            handlers.saveReviewed('Add a policy');
            fixture.detectChanges();
            expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyFileExists', newer: { authorName: undefined, hash: 'ddddddd' } });
            expect(element('sandbox-banner-failed-newer')?.textContent).toContain('artemisApp.sandbox.editor.banner.failedNewerUnknown');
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

        it('opens the review again on Retry once the unsaved changes differ from the failed save', () => {
            create();
            editFirstPolicy();
            // The server refuses the save, so nothing was changed; a failure without an answer of Artemis would leave the outcome open instead.
            api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400, error: { message: 'error.sandboxPolicyInvalid' } })));
            save();
            expect(api.savePolicies).toHaveBeenCalledOnce();
            comp.reviewOpen.set(false);

            handlers.onPolicyChange({ ...comp.policies()[0], name: 'Other' });
            handlers.retrySave();

            expect(api.savePolicies).toHaveBeenCalledOnce();
            expect(comp.reviewOpen()).toBe(true);
        });
    });

    describe('conflicts', () => {
        const conflict = () => throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxPolicyChanged' } }));

        it('names who saved newer policies and keeps the unsaved changes until a reload rebases them', () => {
            create();
            editFirstPolicy();
            const newer = loaded('c'.repeat(40));
            newer.lastCommit = { hash: 'c'.repeat(40), authorName: 'Ada' };
            newer.policies![0].document = { ...DOCUMENT, threads: [{ threadClass: 'java.lang.Thread', maxThreads: 2 }] };
            api.savePolicies.mockReturnValue(conflict());
            api.getPolicies.mockReturnValue(of(newer));
            comp.sectionCollapsed.set(false);

            save();
            fixture.detectChanges();

            expect(comp.banner()).toEqual({ kind: 'conflict', authorName: 'Ada', hash: 'ccccccc' });
            expect(element('sandbox-banner-conflict')?.textContent).toContain('artemisApp.sandbox.editor.banner.conflictText.other');
            expect(comp.totalChanges()).toBe(2);
            expect(comp.loaded()?.baseCommitHash).toBe(HASH);

            element('sandbox-banner-reload')!.click();

            expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
            expect(comp.policies()[0].working?.threads).toEqual([{ threadClass: 'java.lang.Thread', maxThreads: 2 }]);
            expect(comp.policies()[0].working?.packages).toEqual([{ packageName: 'org.apache.commons' }]);
            expect(comp.totalChanges()).toBe(2);
            expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.reloaded' });
        });

        it('says that someone saved newer policies without naming them while the lookup fails, and keeps Reload after a failed reload', () => {
            create();
            editFirstPolicy();
            api.savePolicies.mockReturnValue(conflict());
            api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            comp.sectionCollapsed.set(false);

            save();
            fixture.detectChanges();
            expect(comp.banner()).toEqual({ kind: 'conflict' });
            expect(element('sandbox-banner-conflict')?.textContent).toContain('artemisApp.sandbox.editor.banner.conflictTextUnknown.other');

            handlers.reload();
            fixture.detectChanges();
            expect(comp.banner()).toEqual({ kind: 'conflict', reloadFailed: true });
            expect(element('sandbox-banner-reload-failed')).not.toBeNull();
            expect(comp.totalChanges()).toBe(2);
            expect(comp.loading()).toBe(false);
        });

        it('says that reading newer policies failed also without a conflict, and ends the conflict once a later reload succeeds', () => {
            create();
            editFirstPolicy();
            api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

            // A change of the card reads the policies again, which fails.
            fixture.componentRef.setInput('configuration', configured('3.3.0'));
            fixture.detectChanges();
            expect(comp.banner()).toEqual({ kind: 'conflict', reloadFailed: true });
            expect(comp.totalChanges()).toBe(2);

            // The next change of the card reads them, so the message about the older commit ends.
            api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
            fixture.componentRef.setInput('configuration', configured('3.4.1'));
            fixture.detectChanges();
            expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
            expect(comp.banner()).toBeUndefined();
            expect(comp.totalChanges()).toBe(2);
        });

        it('numbers a policy kept as new whose name leads to the file of another policy', () => {
            create();
            handlers.onPolicyChange({ ...comp.policies()[0], name: 'Sécurité' });
            editFirstPolicy();
            const newer = loaded('c'.repeat(40), [{ policyPath: 'test/Securite.yaml', document: { ...DOCUMENT, policyPath: 'test/Securite.yaml' }, assignedTests: [] }]);
            newer.policies!.shift();
            api.getPolicies.mockReturnValue(of(newer));

            handlers.reload();

            const kept = comp.policies().find((policy) => !policy.file);
            expect(kept?.name).toBe('Sécurité 2');
            expect(comp.paths().get(kept!.id)).not.toBe('test/Securite.yaml');
        });

        it('ignores the lookup of a conflict that a reload superseded', () => {
            create();
            editFirstPolicy();
            const lookup = new Subject<SandboxPolicies>();
            api.savePolicies.mockReturnValue(conflict());
            api.getPolicies.mockReturnValueOnce(lookup).mockReturnValue(of(loaded('c'.repeat(40))));

            save();
            handlers.reload();
            lookup.next({ ...loaded('d'.repeat(40)), lastCommit: { hash: 'd'.repeat(40), authorName: 'Late' } });

            expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.reloaded' });
        });

        it('keeps a test case removed while the newer commit assigns its whole class as a conflict, which blocks the save until resolved', () => {
            api.getPolicies.mockReturnValue(
                of({ ...loaded(), policies: [{ ...loaded().policies![0], assignedTests: ['de.example.SortingTest#first', 'de.example.SortingTest#second'] }] }),
            );
            create();
            handlers.onPolicyChange(withAssignment(comp.policies()[0], ['de.example.SortingTest#second'], []));
            api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));

            handlers.reload();

            expect(comp.policies()[0].assignmentConflicts).toEqual([{ testClass: 'de.example.SortingTest', removedTestCases: ['de.example.SortingTest#first'] }]);
            expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.reloadedWithConflicts' });
            expect(comp.problems()).toEqual(['artemisApp.sandbox.editor.problem.assignmentConflict']);
            handlers.saveReviewed('Update');
            expect(api.savePolicies).not.toHaveBeenCalled();
        });

        it('keeps the changes of a policy that someone deleted or broke meanwhile as a new policy, and a staged deletion', () => {
            const second = { policyPath: 'test/Second.yaml', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] };
            const third = { policyPath: 'test/Third.yaml', document: { ...DOCUMENT, policyPath: 'test/Third.yaml' }, assignedTests: ['de.example.ThirdTest'] };
            api.getPolicies.mockReturnValue(of(loaded(HASH, [second, third])));
            create();
            editFirstPolicy();
            const secondPolicy = comp.policies()[1];
            handlers.onPolicyChange({ ...secondPolicy, working: withRows(secondPolicy.working!, 'packages', [{ packageName: 'org.other' }]) });
            handlers.askDeletePolicy(comp.policies()[2]);
            handlers.deletePolicy();
            handlers.addPolicy();
            const newer = loaded('c'.repeat(40), [{ policyPath: 'test/Second.yaml', content: 'broken: [', readOnlyReason: 'YAML_ERROR' }, third]);
            newer.policies!.shift();
            api.getPolicies.mockReturnValue(of(newer));

            handlers.reload();

            // SecurityPolicy.yaml is gone and Second.yaml is broken: both keep their changes as new policies, next to the new one of the instructor.
            expect(comp.policies().map((policy) => [policy.file?.policyPath, policy.name])).toEqual([
                ['test/Second.yaml', 'Second'],
                [undefined, 'artemisApp.sandbox.editor.policy.defaultName'],
                [undefined, 'Security Policy'],
                [undefined, 'Second 2'],
            ]);
            expect(comp.policies()[2].tests).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
            expect(comp.policies()[3].working?.packages).toEqual([{ packageName: 'org.other' }]);
            expect(comp.deletedPolicies().map((policy) => policy.file?.policyPath)).toEqual(['test/Third.yaml']);
            expect(comp.banner()).toEqual({ kind: 'orphaned', files: 'SecurityPolicy.yaml, Second.yaml' });
            // A further change ends the message about the reload.
            handlers.onPolicyChange({ ...comp.policies()[2], name: 'Kept' });
            expect(comp.banner()).toBeUndefined();
        });

        it('blocks the save while a policy kept as new and a renamed one assign the same test cases, until one of them no longer does', () => {
            create();
            editFirstPolicy();
            const renamed = loaded('c'.repeat(40));
            renamed.policies![0] = {
                policyPath: 'test/Renamed.yaml',
                document: { ...DOCUMENT, policyPath: 'test/Renamed.yaml' },
                assignedTests: ['de.example.SortingTest', 'de.example.StressTest#run'],
            };
            api.getPolicies.mockReturnValue(of(renamed));

            handlers.reload();

            expect(comp.banner()).toEqual({ kind: 'orphaned', files: 'SecurityPolicy.yaml' });
            const kept = comp.policies()[1];
            expect(kept.tests).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
            // The renamed policy assigns SortingTest as a whole and a test case of StressTest, which the kept one assigns as a whole.
            expect(comp.problems()).toEqual(['artemisApp.sandbox.editor.problem.assignedTwice', 'artemisApp.sandbox.editor.problem.assignedTwice']);
            const translate = TestBed.inject(TranslateService);
            const instant = vi.spyOn(translate, 'instant');
            handlers.onPolicyChange({ ...kept, tests: ['de.example.StressTest'] });
            expect(comp.problems()).toEqual(['artemisApp.sandbox.editor.problem.assignedTwice']);
            expect(instant).toHaveBeenCalledWith('artemisApp.sandbox.editor.problem.assignedTwice', {
                test: 'StressTest#run',
                first: 'Security Policy',
                second: 'Renamed',
            });
            // The review names the problem instead of saving.
            handlers.saveReviewed('Keep the policy');
            expect(api.savePolicies).not.toHaveBeenCalled();

            handlers.onPolicyChange({ ...comp.policies()[1], tests: ['de.example.MergeTest'] });
            expect(comp.problems()).toEqual([]);
        });

        it('reloads nothing for an exercise that was never saved', () => {
            create();
            const unsaved = exercise();
            unsaved.id = undefined;
            fixture.componentRef.setInput('programmingExercise', unsaved);
            api.getPolicies.mockClear();

            handlers.reload();
            handlers.openYaml(comp.policies()[0]);
            handlers.renderYamlUnsaved();
            handlers.openReview();

            expect(api.getPolicies).not.toHaveBeenCalled();
            expect(api.previewPolicies).not.toHaveBeenCalled();
        });
    });

    describe('YAML', () => {
        it('shows a policy without unsaved changes as committed', () => {
            create();
            handlers.openYaml(comp.policies()[0]);
            fixture.detectChanges();

            expect(comp.yamlOpen()).toBe(true);
            expect(comp.yamlUnsaved()).toBe('thisPolicyFileCompliesToThePolicyVersion: 1\n');
            expect(api.previewPolicies).not.toHaveBeenCalled();
            const document = (fixture.nativeElement as HTMLElement).ownerDocument;
            expect(document.querySelector('[data-testid="sandbox-yaml-code"]')?.textContent).toContain('thisPolicyFileCompliesToThePolicyVersion');
        });

        it('renders a policy with unsaved changes through the preview, and only the latest rendering applies', () => {
            create();
            editFirstPolicy();
            const first = new Subject<SandboxPolicyPreview>();
            api.previewPolicies.mockReturnValueOnce(first).mockReturnValue(of(PREVIEW));
            handlers.openYaml(comp.policies()[0]);

            handlers.renderYamlUnsaved();
            handlers.renderYamlUnsaved();
            first.next({ files: [{ path: 'test/SecurityPolicy.yaml', after: 'old' }] });

            expect(comp.yamlUnsaved()).toBe('a: 2\n');
        });

        it('says that a policy with problems or one the server cannot render is not rendered', () => {
            create();
            handlers.addPolicy();
            handlers.openYaml(comp.policies()[1]);

            handlers.renderYamlUnsaved();
            expect(comp.yamlUnsavedFailed()).toBe(true);
            expect(api.previewPolicies).not.toHaveBeenCalled();

            handlers.onPolicyChange(withAssignment(comp.policies()[1], ['de.example.MergeTest'], []));
            handlers.openYaml(comp.policies()[1]);
            expect(comp.yamlUnsavedFailed()).toBe(false);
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
            handlers.openYaml(comp.policies()[1]);

            handlers.renderYamlUnsaved();

            expect(comp.yamlUnsaved()).toBeUndefined();
            expect(comp.yamlUnsavedFailed()).toBe(true);
            expect(api.previewPolicies).not.toHaveBeenCalled();
        });

        it('shows a read-only policy as committed and drops a rendering of the previous commit after a reload', () => {
            api.getPolicies.mockReturnValue(of(loaded(HASH, [{ policyPath: 'test/Broken.yaml', content: 'policy: [', readOnlyReason: 'YAML_ERROR' }])));
            create();
            handlers.openYaml(comp.policies()[1]);
            handlers.renderYamlUnsaved();
            expect(comp.yamlUnsaved()).toBe('policy: [');

            // The open dialog shows the policy as the reload read it.
            api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40), [{ policyPath: 'test/Broken.yaml', content: 'policy: [ ]', readOnlyReason: 'YAML_ERROR' }])));
            handlers.reload();
            expect(comp.yamlUnsaved()).toBe('policy: [ ]');
            handlers.openYaml({ ...comp.policies()[1], id: 'gone' });
            handlers.renderYamlUnsaved();
            expect(comp.yamlUnsaved()).toBeUndefined();
        });

        it('renders the open YAML again once the policies were read again, and closes it when its policy is gone', () => {
            create();
            editFirstPolicy();
            api.previewPolicies.mockReturnValue(of(PREVIEW));
            handlers.openYaml(comp.policies()[0]);
            handlers.renderYamlUnsaved();
            expect(comp.yamlUnsaved()).toBe('a: 2\n');

            // A change of the card, e.g. of the version, reads the policies again while the dialog is open.
            const reading = new Subject<SandboxPolicies>();
            api.getPolicies.mockReturnValue(reading);
            fixture.componentRef.setInput('configuration', configured('3.3.0'));
            fixture.detectChanges();
            api.previewPolicies.mockReturnValue(of({ files: [{ path: 'test/SecurityPolicy.yaml', after: 'a: 3\n' }] }));
            reading.next(loaded('c'.repeat(40)));
            expect(comp.yamlUnsaved()).toBe('a: 3\n');
            expect(api.previewPolicies.mock.calls.at(-1)![1].baseCommitHash).toBe('c'.repeat(40));

            // Without unsaved changes, a load replaces the policies and renders them as committed.
            handlers.discard();
            api.getPolicies.mockReturnValue(of(loaded('e'.repeat(40))));
            handlers.retryLoad();
            expect(comp.yamlUnsaved()).toBe('thisPolicyFileCompliesToThePolicyVersion: 1\n');

            editFirstPolicy();
            const renamed = loaded('f'.repeat(40));
            renamed.policies![0] = { policyPath: 'test/Renamed.yaml', document: { ...DOCUMENT, policyPath: 'test/Renamed.yaml' }, assignedTests: ['de.example.MergeTest'] };
            api.getPolicies.mockReturnValue(of(renamed));
            handlers.reload();
            expect(comp.yamlOpen()).toBe(false);
        });
    });

    it('pauses editing while it reads the policies of a pushed save and while their processing waits for Retry', () => {
        create();
        editFirstPolicy();
        const reading = new Subject<SandboxPolicies>();
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPolicySavedButNotRead' } })));
        api.getPolicies.mockReturnValue(reading);

        save();
        expect(comp.isSaving()).toBe(false);
        // An edit made now would be replaced by the policies the save pushed.
        expect(comp.editingDisabled()).toBe(true);
        reading.next(loaded('c'.repeat(40)));
        expect(comp.editingDisabled()).toBe(false);

        editFirstPolicy();
        const failedRead = new Subject<SandboxPolicies>();
        api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
        api.getPolicies.mockReturnValue(failedRead);
        save();
        expect(comp.editingDisabled()).toBe(true);
        failedRead.error(new HttpErrorResponse({ status: 500 }));
        expect(comp.loadFailed()).toBe(true);

        api.getPolicies.mockReturnValue(of(loaded('d'.repeat(40))));
        handlers.retryLoad();
        // Retry of the processing sends the pushed change again and replaces the policies, so editing stays paused until it succeeds.
        expect(comp.editingDisabled()).toBe(true);
        answerSaves();
        handlers.retrySave();
        expect(comp.editingDisabled()).toBe(false);
        expect(comp.banner()).toEqual({ kind: 'saved', hash: 'bbbbbbb' });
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

        const contexts = [api.getPolicies, api.getTestStructure, api.previewPolicies, api.savePolicies].map((method) => method.mock.calls[0].at(-1).context as HttpContext);
        expect(contexts.map((context) => context.get(SKIP_HTTP_ERROR_ALERT))).toEqual([true, true, true, true]);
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

    describe('library scanning', () => {
        const SCANNING = 'JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION';
        const scanned = (hash = HASH): SandboxPolicies => {
            const policies = loaded(hash);
            policies.policies![0].document = { ...DOCUMENT, languageConfiguration: SCANNING };
            return policies;
        };

        it('offers to scan the libraries only if the build attaches the Ares agent', () => {
            create();
            comp.sectionCollapsed.set(false);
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

            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            expect(comp.scanDialogOpen()).toBe(true);
            expect(comp.shownScanning()).toBe(true);
            (comp as unknown as { switchScanning(): void }).switchScanning();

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

        it('keeps the unsaved changes when the Retry of a pushed switch of library scanning is refused, and new policies follow the switch', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            handlers.addPolicy();
            const added = comp.policies()[1].id;
            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
            api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            (comp as unknown as { switchScanning(): void }).switchScanning();

            // Someone pushed meanwhile, so the Retry is refused; the switch saved none of the unsaved changes, so they are rebased, not replaced.
            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxPolicyChanged' } })));
            api.getPolicies.mockReturnValue(of({ ...scanned(), scanAvailable: true }));
            handlers.retrySave();

            const kept = comp.policies().find((policy) => policy.id === added);
            expect(kept).toBeDefined();
            expect(kept?.working?.languageConfiguration).toBe(SCANNING);
        });

        it('pauses editing while the policies of a refused switch Retry cannot be read, and lets new policies follow the switch only without the agent', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            handlers.addPolicy();
            const added = comp.policies()[1].id;
            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
            api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            (comp as unknown as { switchScanning(): void }).switchScanning();

            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'error.sandboxPolicyChanged' } })));
            handlers.retrySave();
            expect(comp.editingDisabled()).toBe(true);

            // Meanwhile someone removed the agent; the committed policies still scan.
            api.getPolicies.mockReturnValue(of({ ...scanned(), scanAvailable: false }));
            handlers.reload();

            expect(comp.editingDisabled()).toBe(false);
            expect(comp.policies().find((policy) => policy.id === added)?.working?.languageConfiguration).toBe('JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ');
        });

        it('lets a new policy take the template without scanning when a switch is read and no committed policy is left', () => {
            api.getPolicies.mockReturnValue(of({ ...scanned(), scanAvailable: true }));
            create();
            handlers.addPolicy();
            const added = comp.policies()[1].id;
            expect(comp.policies()[1].working?.languageConfiguration).toBe(SCANNING);
            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPolicySavedButNotRead' } })));
            api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            (comp as unknown as { requestScan(on: boolean): void }).requestScan(false);
            (comp as unknown as { switchScanning(): void }).switchScanning();

            // Someone deleted the last committed policy before the switch was read.
            api.getPolicies.mockReturnValue(
                of({
                    ...loaded('d'.repeat(40)),
                    policies: [],
                    scanAvailable: true,
                    newPolicyTemplate: { policyPath: '', languageConfiguration: SCANNING },
                }),
            );
            handlers.reload();

            expect(comp.policies().find((policy) => policy.id === added)?.working?.languageConfiguration).toBe('JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ');
        });

        it('keeps the language configuration of a new policy when the policies are only read again', () => {
            api.getPolicies.mockReturnValue(of({ ...scanned(), scanAvailable: true }));
            create();
            handlers.addPolicy();
            expect(comp.policies()[1].working?.languageConfiguration).toBe(SCANNING);

            // A newer commit whose policy does not scan, read without a switch of library scanning.
            api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
            handlers.reload();

            expect(comp.policies()[1].working?.languageConfiguration).toBe(SCANNING);
        });

        it('lets a policy that scans stop scanning without the agent, and a new policy follows the committed policies', () => {
            api.getPolicies.mockReturnValue(of(scanned()));
            create();
            handlers.addPolicy();
            // Without the agent a new policy cannot start scanning, so it starts with the same checks without scanning, which it can save.
            expect(comp.policies()[1].working?.languageConfiguration).toBe('JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ');
            expect(comp.scanDisabled()).toBe(false);
            api.savePolicies.mockReturnValue(of({ policies: loaded('f'.repeat(40)), configuration: configured() }));

            (comp as unknown as { requestScan(on: boolean): void }).requestScan(false);
            (comp as unknown as { switchScanning(): void }).switchScanning();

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
            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            expect(comp.scanDialogOpen()).toBe(false);

            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            handlers.retryLoad();
            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            (comp as unknown as { cancelScan(): void }).cancelScan();
            expect(comp.shownScanning()).toBe(false);
            // Without a pending request, confirming does nothing.
            (comp as unknown as { switchScanning(): void }).switchScanning();
            expect(api.savePolicies).not.toHaveBeenCalled();
        });

        it('repeats a failed switch as it was and keeps the unsaved changes when its processing failed', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            editFirstPolicy();
            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { message: 'error.sandboxPolicyAgentMissing' } })));

            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            (comp as unknown as { switchScanning(): void }).switchScanning();
            expect(comp.banner()).toEqual({ kind: 'failed', message: 'error.sandboxPolicyAgentMissing' });
            expect(comp.pendingScan()).toBeUndefined();
            const first = sent();

            // The pushed switch could not be processed: the editor reads it and rebases the unsaved changes onto it.
            api.savePolicies.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxProcessingFailed' } })));
            api.getPolicies.mockReturnValue(of({ ...scanned('c'.repeat(40)), scanAvailable: true }));
            handlers.retrySave();
            expect(sent()).toBe(first);
            expect(comp.banner()).toEqual({ kind: 'processingFailed' });
            expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
            expect(comp.totalChanges()).toBe(2);

            // Its Retry resumes the processing and keeps the unsaved changes as well.
            api.savePolicies.mockReturnValue(of({ policies: scanned('d'.repeat(40)), configuration: configured() }));
            handlers.retrySave();
            expect(sent()).toBe(first);
            expect(comp.totalChanges()).toBe(2);
            expect(comp.banner()).toEqual({ kind: 'saved', hash: 'ddddddd', scan: 'scanOn' });
        });

        it('reads the policies again after a switch that was pushed but not read back', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            editFirstPolicy();
            api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPolicySavedButNotRead' } })));
            api.getPolicies.mockReturnValue(of(scanned('c'.repeat(40))));

            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            (comp as unknown as { switchScanning(): void }).switchScanning();

            expect(comp.scanning()).toBe(true);
            expect(comp.totalChanges()).toBe(2);
            expect(comp.editingDisabled()).toBe(false);
        });

        it('keeps editing paused and offers Reload while a pushed switch cannot be read, keeping the unsaved changes', () => {
            api.getPolicies.mockReturnValue(of({ ...scanned(), scanAvailable: true }));
            create();
            comp.sectionCollapsed.set(false);
            fixture.detectChanges();
            editFirstPolicy();
            api.savePolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, error: { message: 'error.sandboxPolicySavedButNotRead' } })));
            api.getPolicies.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

            (comp as unknown as { requestScan(on: boolean): void }).requestScan(false);
            (comp as unknown as { switchScanning(): void }).switchScanning();

            // Stopping the scanning is pushed, but the editor still shows the policies before it, so it neither edits nor switches until it has read them.
            expect(comp.banner()).toEqual({ kind: 'readFailed' });
            expect(comp.scanning()).toBe(true);
            expect(comp.editingDisabled()).toBe(true);
            expect(comp.scanDisabled()).toBe(true);
            expect(comp.totalChanges()).toBe(2);
            fixture.detectChanges();
            const reread = element('sandbox-banner-reread') as HTMLButtonElement;
            expect(reread.disabled).toBe(false);

            // Reload reads the saved policies and rebases the unsaved changes onto them.
            api.getPolicies.mockReturnValue(of(loaded('c'.repeat(40))));
            reread.click();

            expect(comp.loaded()?.baseCommitHash).toBe('c'.repeat(40));
            expect(comp.scanning()).toBe(false);
            expect(comp.totalChanges()).toBe(2);
            expect(comp.editingDisabled()).toBe(false);
            expect(comp.banner()).toEqual({ kind: 'info', text: 'artemisApp.sandbox.editor.banner.savedRead' });
        });

        it('counts every configuration that checks library calls as scanning, and stops a partial scan without the agent', () => {
            const second = {
                policyPath: 'test/Second.yaml',
                document: { ...DOCUMENT, policyPath: 'test/Second.yaml', languageConfiguration: 'JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION' },
                assignedTests: ['de.example.OtherTest'],
            };
            api.getPolicies.mockReturnValue(of(loaded(HASH, [second])));
            create();
            comp.sectionCollapsed.set(false);
            fixture.detectChanges();

            expect(comp.scanning()).toBe(true);
            expect(comp.partiallyScanning()).toBe(true);
            // Stopping needs no agent; scanning with every policy does.
            expect(comp.scanDisabled()).toBe(false);
            expect(element('sandbox-scan-partial')).not.toBeNull();
            expect((element('sandbox-scan-all') as HTMLButtonElement).disabled).toBe(true);
            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            expect(comp.scanDialogOpen()).toBe(false);

            api.savePolicies.mockReturnValue(of({ policies: loaded('e'.repeat(40)), configuration: configured() }));
            (comp as unknown as { requestScan(on: boolean): void }).requestScan(false);
            (comp as unknown as { switchScanning(): void }).switchScanning();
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
            (comp as unknown as { switchScanning(): void }).switchScanning();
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
            (comp as unknown as { switchScanning(): void }).switchScanning();
            expect(sent().policies!.map((entry) => [entry.previousPolicyPath, entry.document?.languageConfiguration])).toEqual([
                ['test/Second.yaml', 'JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ'],
            ]);
        });

        it('scans with every policy when only some scan, saving only those that do not scan yet', () => {
            const second = { policyPath: 'test/Second.yaml', document: { ...DOCUMENT, policyPath: 'test/Second.yaml' }, assignedTests: ['de.example.OtherTest'] };
            const policies = { ...scanned(), policies: [...scanned().policies!, second], scanAvailable: true };
            api.getPolicies.mockReturnValue(of(policies));
            create();
            comp.sectionCollapsed.set(false);
            fixture.detectChanges();
            api.savePolicies.mockReturnValue(of({ policies: scanned('e'.repeat(40)), configuration: configured() }));

            element('sandbox-scan-all')!.click();
            expect(comp.scanDialogOpen()).toBe(true);
            expect(comp.pendingScan()).toBe(true);
            (comp as unknown as { switchScanning(): void }).switchScanning();

            expect(sent().policies).toEqual([
                { previousPolicyPath: 'test/Second.yaml', document: { ...second.document, languageConfiguration: SCANNING }, assignedTests: ['de.example.OtherTest'] },
            ]);
            expect(comp.partiallyScanning()).toBe(false);

            // A switch that changes no policy saves nothing.
            api.savePolicies.mockClear();
            comp.pendingScan.set(true);
            (comp as unknown as { switchScanning(): void }).switchScanning();
            expect(api.savePolicies).not.toHaveBeenCalled();
            expect(comp.pendingScan()).toBeUndefined();
        });

        it('leaves the switch as it was when the switch cannot be saved now', () => {
            api.getPolicies.mockReturnValue(of({ ...loaded(), scanAvailable: true }));
            create();
            (comp as unknown as { requestScan(on: boolean): void }).requestScan(true);
            comp.loading.set(true);

            (comp as unknown as { switchScanning(): void }).switchScanning();

            expect(api.savePolicies).not.toHaveBeenCalled();
            expect(comp.pendingScan()).toBeUndefined();
        });
    });
});
