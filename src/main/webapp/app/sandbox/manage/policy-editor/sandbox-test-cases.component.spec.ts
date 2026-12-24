import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { EditorPolicy } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxTestCasesComponent } from 'app/sandbox/manage/policy-editor/sandbox-test-cases.component';

const PREFIX = 'artemisApp.sandbox.editor.tests.remove.';

const policy = (tests: string[], extraClasses: string[] = []): EditorPolicy => ({
    id: 'SecurityPolicy.yaml',
    name: 'Security Policy',
    base: { policyPath: 'SecurityPolicy.yaml' },
    working: { policyPath: 'SecurityPolicy.yaml' },
    tests,
    baseTests: ['de.a.SortingTest', 'de.a.MathTest#add'],
    extraClasses,
    baseExtraClasses: ['de.a.Helper'],
});

type Handlers = { askRemove(kind: 'test' | 'class', value: string): void; onRemoveConfirmed(): void; undoTest(entry: string): void; undoClass(name: string): void };

describe('SandboxTestCasesComponent', () => {
    let fixture: ComponentFixture<SandboxTestCasesComponent>;
    let comp: SandboxTestCasesComponent;
    let handlers: Handlers;
    let changes: { tests: string[]; extraClasses: string[] }[];

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(SandboxTestCasesComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        changes = [];
        comp.assignmentChange.subscribe((change) => changes.push(change));
        fixture.componentRef.setInput('policy', policy(['de.a.SortingTest', 'de.b.StressTest#run']));
        // The classes of these tests have no class-bound test cases.
        fixture.componentRef.setInput('structure', { testClasses: [] });
        fixture.detectChanges();
    });

    it('groups the assigned tests by package and class and tags new and removed entries', () => {
        const packages = comp.assignedPackages();

        expect(packages.map((group) => group.packageName)).toEqual(['de.a', 'de.b']);
        expect(packages[0].classes.map((node) => [node.simpleName, node.whole, node.testCases.map((testCase) => testCase.state)])).toEqual([
            ['MathTest', undefined, ['removed']],
            ['SortingTest', 'committed', []],
        ]);
        expect(packages[1].classes[0].testCases).toEqual([{ name: 'run', entry: 'de.b.StressTest#run', state: 'new' }]);
        // MathTest has only a removed entry, which stays shown for Undo but is no assignment.
        expect(comp.assignedClassCount()).toBe(2);
        expect(fixture.nativeElement.querySelectorAll('[data-testid="sandbox-test-cases-class"]')).toHaveLength(1);
        expect(fixture.nativeElement.querySelectorAll('[data-testid="sandbox-test-cases-case"]')).toHaveLength(2);
    });

    it('declares the classes of the tests and the extra classes, and compares them with the committed ones', () => {
        // MathTest lost its only committed test, and StressTest got its first one.
        expect(comp.declaredClasses().map((declared) => [declared.simpleName, declared.fromTests, declared.state])).toEqual([
            ['Helper', false, 'removed'],
            ['MathTest', false, 'removed'],
            ['SortingTest', true, 'committed'],
            ['StressTest', true, 'new'],
        ]);
        expect(comp.declaredCount()).toBe(2);
        // Like the assigned test cases, the declared classes are a tree of packages.
        expect(comp.declaredPackages().map((group) => [group.packageName, group.classes.map((declared) => declared.simpleName)])).toEqual([
            ['de.a', ['Helper', 'MathTest', 'SortingTest']],
            ['de.b', ['StressTest']],
        ]);
        const rows: HTMLElement[] = [...fixture.nativeElement.querySelectorAll('[data-testid="sandbox-test-classes-row"]')];
        expect(rows.map((row) => row.closest('ul')?.parentElement?.querySelector('.sp-strong')?.textContent?.trim())).toEqual(['de.a', 'de.a', 'de.a', 'de.b']);
    });

    it('asks about the whole class when the assignment of a class is removed', () => {
        handlers.askRemove('test', 'de.a.SortingTest');

        expect(comp.removeHeader().key).toBe(PREFIX + 'wholeClassTitle');
        expect(comp.removeQuestion()).toEqual({ key: PREFIX + 'wholeClassQuestion', params: { policy: comp.policy().name } });
    });

    it('removes a test case after confirming and warns that its class is no longer declared', () => {
        handlers.askRemove('test', 'de.b.StressTest#run');

        expect(comp.removeHeader().key).toBe(PREFIX + 'caseTitle');
        expect(comp.removeQuestion().key).toBe(PREFIX + 'caseQuestion');
        expect(comp.removeWarning()).toEqual({ key: PREFIX + 'caseWarningUndeclared', params: { testClass: 'StressTest' } });
        handlers.onRemoveConfirmed();
        expect(changes.at(-1)).toEqual({ tests: ['de.a.SortingTest'], extraClasses: [] });
    });

    it('removes a declared class and restores removed entries', () => {
        fixture.componentRef.setInput('policy', policy(['de.a.SortingTest'], ['de.a.Helper']));
        handlers.askRemove('class', 'de.a.Helper');
        expect(comp.removeHeader().key).toBe(PREFIX + 'classTitle');
        expect(comp.removeQuestion().key).toBe(PREFIX + 'classQuestion');
        expect(comp.removeWarning()).toEqual({ key: PREFIX + 'classWarning', params: { testClass: 'Helper' } });
        handlers.onRemoveConfirmed();
        expect(changes.at(-1)).toEqual({ tests: ['de.a.SortingTest'], extraClasses: [] });

        handlers.undoTest('de.a.MathTest#add');
        expect(changes.at(-1)?.tests).toEqual(['de.a.SortingTest', 'de.a.MathTest#add']);
        handlers.undoClass('de.a.Other');
        expect(changes.at(-1)?.extraClasses).toEqual(['de.a.Helper', 'de.a.Other']);
    });

    it('restores a whole class in place of its test cases and does not list test cases it covers as removed', () => {
        fixture.componentRef.setInput('policy', { ...policy(['de.a.SortingTest#bubble', 'de.a.MathTest']), baseTests: ['de.a.SortingTest', 'de.a.MathTest#add'] });

        expect(comp.assignedPackages()[0].classes.map((node) => [node.simpleName, node.whole, node.testCases.map((testCase) => testCase.state)])).toEqual([
            ['MathTest', 'new', []],
            ['SortingTest', 'removed', ['new']],
        ]);
        handlers.undoTest('de.a.SortingTest');
        expect(changes.at(-1)?.tests).toEqual(['de.a.MathTest', 'de.a.SortingTest']);
    });

    it('keeps the undo of an entry that another policy now uses disabled and names that policy', () => {
        fixture.componentRef.setInput('policy', { ...policy(['de.a.SortingTest']), baseTests: ['de.a.SortingTest', 'de.a.MathTest#add', 'de.c.WholeTest', 'de.d.FreeTest#run'] });
        fixture.componentRef.setInput(
            'otherTests',
            new Map([
                ['de.a.MathTest', 'Other Policy'],
                ['de.c.WholeTest#one', 'Third Policy'],
            ]),
        );
        fixture.detectChanges();

        expect([...comp.undoOwners()]).toEqual([
            ['de.a.MathTest#add', 'Other Policy'],
            ['de.c.WholeTest', 'Third Policy'],
        ]);
        const buttons: HTMLButtonElement[] = [...fixture.nativeElement.querySelectorAll('[data-testid="sandbox-test-cases-undo"]')];
        expect(buttons.map((button) => button.disabled)).toEqual([true, true, false]);
        expect(buttons[0].getAttribute('aria-describedby')).toBe('sandbox-undo-owner-de.a.MathTest#add');
        expect(fixture.nativeElement.querySelectorAll('[data-testid="sandbox-test-cases-undo-owner"]')).toHaveLength(2);

        handlers.undoTest('de.a.MathTest#add');
        handlers.undoTest('de.c.WholeTest');
        expect(changes).toEqual([]);
        handlers.undoTest('de.d.FreeTest#run');
        expect(changes).toEqual([{ tests: ['de.a.SortingTest', 'de.d.FreeTest#run'], extraClasses: [] }]);
    });

    it('loads the test structure when the instructor assigns test cases and takes over the chosen ones', () => {
        let structureRequests = 0;
        comp.structureRequested.subscribe(() => structureRequests++);

        (fixture.nativeElement.querySelector('[data-testid="sandbox-test-cases-add"]') as HTMLButtonElement).click();
        expect(structureRequests).toBe(1);
        expect(comp.assignOpen()).toBe(true);

        (comp as unknown as { onAssigned(tests: string[]): void }).onAssigned(['de.a.SortingTest', 'de.c.NewTest']);
        expect(changes).toEqual([{ tests: ['de.a.SortingTest', 'de.c.NewTest'], extraClasses: [] }]);
    });

    it('shows a conflict of an assignment and resolves it either way', () => {
        const kept: string[] = [];
        let structureRequests = 0;
        comp.wholeClassKept.subscribe((testClass) => kept.push(testClass));
        comp.structureRequested.subscribe(() => structureRequests++);
        const conflicting = { ...policy(['de.a.SortingTest']), assignmentConflicts: [{ testClass: 'de.a.SortingTest', removedTestCases: ['de.a.SortingTest#sorts'] }] };
        fixture.componentRef.setInput('policy', conflicting);
        fixture.detectChanges();

        const conflict: HTMLElement = fixture.nativeElement.querySelector('[data-testid="sandbox-test-cases-conflict"]');
        expect(conflict.closest('[data-testid="sandbox-test-cases-class"]')).not.toBeNull();
        expect(conflict.textContent).toContain('artemisApp.sandbox.editor.tests.conflict.text');
        // Keeping the removal needs the test cases of the class, which are loaded for it.
        expect(structureRequests).toBe(1);
        const keepRemoval: HTMLButtonElement = conflict.querySelector('[data-testid="sandbox-test-cases-conflict-keep-removal"]')!;
        expect(keepRemoval.disabled).toBe(true);

        (conflict.querySelector('[data-testid="sandbox-test-cases-conflict-keep-class"]') as HTMLButtonElement).click();
        expect(kept).toEqual(['de.a.SortingTest']);

        // A switched-off test case cannot use a policy, so it is not assigned on its own either.
        fixture.componentRef.setInput('structure', {
            testClasses: [{ qualifiedName: 'de.a.SortingTest', testCases: ['sorts', 'merges', 'fixed'], fixedCases: ['fixed'] }],
        });
        fixture.detectChanges();
        expect(keepRemoval.disabled).toBe(false);
        keepRemoval.click();
        expect(changes).toEqual([{ tests: ['de.a.SortingTest#merges'], extraClasses: [] }]);

        // Without the test cases of the class, the removal cannot be kept here, and the conflict says where to choose them.
        fixture.componentRef.setInput('structure', { testClasses: [{ qualifiedName: 'de.a.SortingTest', testCases: ['sorts'], switchedOff: true }] });
        fixture.detectChanges();
        expect(keepRemoval.disabled).toBe(true);
        expect(keepRemoval.getAttribute('aria-describedby')).toBe('sandboxConflictCases-de.a.SortingTest');
        (comp as unknown as { keepRemoval(view: unknown): void }).keepRemoval(comp.conflicts().get('de.a.SortingTest'));
        expect(changes).toHaveLength(1);
    });

    it('offers to load the test structure again for a conflict of a class assigned as a whole', () => {
        // Only the conflict needs the test structure: the policy assigns no test case on its own, now or before.
        const conflicting = {
            ...policy(['de.a.SortingTest']),
            baseTests: ['de.a.SortingTest'],
            assignmentConflicts: [{ testClass: 'de.a.SortingTest', removedTestCases: ['de.a.SortingTest#sorts'] }],
        };
        fixture.componentRef.setInput('policy', conflicting);
        fixture.componentRef.setInput('structureFailed', true);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="sandbox-test-cases-structure-retry"]')).not.toBeNull();
    });

    it('keeps a test case that another policy assigns meanwhile out of the kept removal', () => {
        const conflicting = { ...policy(['de.a.SortingTest']), assignmentConflicts: [{ testClass: 'de.a.SortingTest', removedTestCases: ['de.a.SortingTest#sorts'] }] };
        fixture.componentRef.setInput('policy', conflicting);
        fixture.componentRef.setInput('otherTests', new Map([['de.a.SortingTest#merges', 'Stress']]));
        fixture.componentRef.setInput('structure', { testClasses: [{ qualifiedName: 'de.a.SortingTest', testCases: ['sorts', 'merges', 'checks'] }] });
        fixture.detectChanges();

        (comp as unknown as { keepRemoval(view: unknown): void }).keepRemoval(comp.conflicts().get('de.a.SortingTest'));

        expect(changes).toEqual([{ tests: ['de.a.SortingTest#checks'], extraClasses: [] }]);
    });

    it('keeps a conflict whose removal the server would refuse because of the class-bound test cases of the newer version', () => {
        const conflictOf = (...removed: string[]) => ({
            ...policy(['de.a.SortingTest']),
            assignmentConflicts: [{ testClass: 'de.a.SortingTest', removedTestCases: removed.map((name) => 'de.a.SortingTest#' + name) }],
        });
        fixture.componentRef.setInput('policy', conflictOf('check'));
        // In the newer version, check is overloaded and other is inherited, so they use the policy of the class annotation.
        fixture.componentRef.setInput('structure', {
            testClasses: [{ qualifiedName: 'de.a.SortingTest', testCases: ['check', 'sorts'], overloadedCases: ['check'], inheritedCases: ['other'] }],
        });
        fixture.detectChanges();
        const conflict = () => fixture.nativeElement.querySelector('[data-testid="sandbox-test-cases-conflict"]') as HTMLElement;
        const keepRemoval = () => conflict().querySelector('[data-testid="sandbox-test-cases-conflict-keep-removal"]') as HTMLButtonElement;
        const blocked = () => comp.conflicts().get('de.a.SortingTest')?.blocked;

        // Removing some of them splits them.
        const groupRemoved = { key: 'artemisApp.sandbox.editor.tests.conflict.groupRemoved', params: { testClass: 'SortingTest', testCases: 'check, other' } };
        expect(blocked()).toEqual(groupRemoved);
        expect(conflict().querySelector('[data-testid="sandbox-test-cases-conflict-blocked"]')?.textContent).toContain(groupRemoved.key);
        expect(keepRemoval().disabled).toBe(true);
        expect(keepRemoval().getAttribute('aria-describedby')).toBe('sandboxConflictCases-de.a.SortingTest');
        (comp as unknown as { keepRemoval(view: unknown): void }).keepRemoval(comp.conflicts().get('de.a.SortingTest'));
        expect(changes).toEqual([]);

        // Removing all of them drops the policy of the inherited test cases.
        fixture.componentRef.setInput('policy', conflictOf('check', 'other'));
        expect(blocked()).toEqual(groupRemoved);

        // Keeping all of them keeps the class policy, which a removed test case without another policy would keep as well.
        fixture.componentRef.setInput('policy', conflictOf('sorts'));
        fixture.detectChanges();
        expect(blocked()).toEqual({
            key: 'artemisApp.sandbox.editor.tests.conflict.keepsClassPolicy',
            params: { testClass: 'SortingTest', testCases: 'check, other', removed: 'sorts' },
        });
        expect(keepRemoval().disabled).toBe(true);

        // A removed test case that another policy assigns does not keep the class policy.
        fixture.componentRef.setInput('otherTests', new Map([['de.a.SortingTest#sorts', 'Stress']]));
        fixture.detectChanges();
        expect(blocked()).toBeUndefined();
        keepRemoval().click();
        expect(changes).toEqual([{ tests: ['de.a.SortingTest#check', 'de.a.SortingTest#other'], extraClasses: [] }]);
    });

    it('keeps a conflict whose removal would change the policy of a subclass that runs the test cases of the class', () => {
        fixture.componentRef.setInput('policy', {
            ...policy(['de.a.SortingTest']),
            assignmentConflicts: [{ testClass: 'de.a.SortingTest', removedTestCases: ['de.a.SortingTest#a'] }],
        });
        // In the newer version, MoreSortingTest extends SortingTest and runs a and b without overriding them.
        fixture.componentRef.setInput('structure', {
            testClasses: [
                { qualifiedName: 'de.a.MoreSortingTest', testCases: [], inheritedCases: ['a', 'b'] },
                { qualifiedName: 'de.a.SortingTest', testCases: ['a', 'b'], subclassCases: ['a', 'b'] },
            ],
        });
        fixture.detectChanges();

        expect(comp.conflicts().get('de.a.SortingTest')?.blocked).toEqual({
            key: 'artemisApp.sandbox.editor.tests.conflict.runBySubclasses',
            params: { testClass: 'SortingTest', testCases: 'a, b' },
        });
        (comp as unknown as { keepRemoval(view: unknown): void }).keepRemoval(comp.conflicts().get('de.a.SortingTest'));
        expect(changes).toEqual([]);
    });

    it('asks for the test structure while Add Test Cases is open, also for whole-class assignments of a newer commit', () => {
        fixture.componentRef.setInput('policy', policy(['de.a.SortingTest']));
        fixture.detectChanges();
        let requested = 0;
        comp.structureRequested.subscribe(() => requested++);

        (comp as unknown as { openAssign(): void }).openAssign();
        fixture.detectChanges();
        const whenOpened = requested;
        expect(whenOpened).toBeGreaterThan(0);
        // A reload brings the policies of a newer commit while the dialog is open.
        fixture.componentRef.setInput('policy', { ...policy(['de.a.SortingTest']), baseTests: ['de.a.SortingTest'] });
        fixture.detectChanges();
        expect(requested).toBe(whenOpened + 1);
    });

    it('removes and restores the overloaded and inherited test cases of a class together', () => {
        let structureRequests = 0;
        comp.structureRequested.subscribe(() => structureRequests++);
        const caseByCase = { ...policy(['de.c.Child#own', 'de.c.Child#check', 'de.c.Child#inherited']), baseTests: ['de.c.Child#own', 'de.c.Child#check', 'de.c.Child#inherited'] };
        fixture.componentRef.setInput('policy', caseByCase);
        fixture.componentRef.setInput('structure', {
            testClasses: [{ qualifiedName: 'de.c.Child', testCases: ['own', 'check'], overloadedCases: ['check'], inheritedCases: ['inherited'] }],
        });
        fixture.detectChanges();
        // Which test cases belong together is read from the test structure, which is loaded for a class assigned case by case.
        expect(structureRequests).toBe(1);

        handlers.askRemove('test', 'de.c.Child#check');
        expect(comp.removeWarning()).toEqual({ key: PREFIX + 'classBoundWarning', params: { testClass: 'Child', testCases: 'check, inherited' } });
        handlers.onRemoveConfirmed();
        expect(changes.at(-1)).toEqual({ tests: ['de.c.Child#own'], extraClasses: [] });

        fixture.componentRef.setInput('policy', { ...caseByCase, tests: ['de.c.Child#own'] });
        handlers.undoTest('de.c.Child#inherited');
        expect(changes.at(-1)).toEqual({ tests: ['de.c.Child#own', 'de.c.Child#check', 'de.c.Child#inherited'], extraClasses: [] });

        // Another policy that now uses one of them blocks restoring any of them.
        fixture.componentRef.setInput('otherTests', new Map([['de.c.Child#check', 'Stress']]));
        expect(comp.undoOwners().get('de.c.Child#inherited')).toBe('Stress');
        handlers.undoTest('de.c.Child#inherited');
        expect(changes).toHaveLength(2);

        // A regular test case of the class is removed on its own.
        fixture.componentRef.setInput('policy', caseByCase);
        handlers.askRemove('test', 'de.c.Child#own');
        expect(comp.removeWarning()?.key).toBe(PREFIX + 'caseWarning');
    });

    it('shows that no test uses a policy without assigned tests', () => {
        fixture.componentRef.setInput('policy', { ...policy([]), baseTests: [] });
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="sandbox-test-cases-empty"]')).not.toBeNull();
    });

    it('removes and restores single test cases only once the test structure is loaded, and offers to load it again', () => {
        let structureRequests = 0;
        comp.structureRequested.subscribe(() => structureRequests++);
        const element = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);
        const disabledStates = (testId: string) => [...fixture.nativeElement.querySelectorAll(`[data-testid="${testId}"]`)].map((button: HTMLButtonElement) => button.disabled);
        fixture.componentRef.setInput('structure', undefined);
        fixture.detectChanges();

        // Until it is loaded, a single test case could split class-bound test cases; a whole class is removed and restored as always.
        expect(comp.testCasesWaitForStructure()).toBe(true);
        expect(element('sandbox-test-cases-structure-loading')).not.toBeNull();
        expect(disabledStates('sandbox-test-cases-remove')).toEqual([false, true]);
        expect(disabledStates('sandbox-test-cases-undo')).toEqual([true]);
        handlers.undoTest('de.a.MathTest#add');
        handlers.askRemove('test', 'de.b.StressTest#run');
        handlers.onRemoveConfirmed();
        expect(changes).toEqual([]);

        fixture.componentRef.setInput('structure', { testClasses: [] });
        fixture.componentRef.setInput('structureFailed', true);
        fixture.detectChanges();
        expect(element('sandbox-test-cases-structure-loading')).toBeNull();
        expect(disabledStates('sandbox-test-cases-undo')).toEqual([true]);
        const requestsBefore = structureRequests;
        (element('sandbox-test-cases-structure-retry') as HTMLButtonElement).click();
        expect(structureRequests).toBe(requestsBefore + 1);

        fixture.componentRef.setInput('structureFailed', false);
        fixture.detectChanges();
        expect(element('sandbox-test-cases-structure-failed')).toBeNull();
        expect(disabledStates('sandbox-test-cases-remove')).toEqual([false, false]);
        handlers.undoTest('de.a.MathTest#add');
        expect(changes).toEqual([{ tests: ['de.a.SortingTest', 'de.b.StressTest#run', 'de.a.MathTest#add'], extraClasses: [] }]);
    });
});
