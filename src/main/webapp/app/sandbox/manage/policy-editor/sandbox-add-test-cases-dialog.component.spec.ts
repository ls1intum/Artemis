import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxTestStructure } from 'app/openapi/model/sandbox-test-structure';
import { SandboxAddTestCasesDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-add-test-cases-dialog.component';

const STRUCTURE: SandboxTestStructure = {
    testClasses: [
        { qualifiedName: 'de.a.SortingTest', testCases: ['bubble', 'merge'], testClass: true },
        { qualifiedName: 'de.a.MathTest', testCases: ['add', 'divide', 'unsafe'], testClass: true, fixedCases: ['unsafe'] },
        { qualifiedName: 'de.b.StressTest', testCases: ['run'], testClass: true, switchedOff: true },
        { qualifiedName: 'de.b.Helper', testCases: [], testClass: false },
    ],
};

type Handlers = { toggleKeys(keys: readonly string[]): void; selectAllUnconnected(): void; apply(): void };

describe('SandboxAddTestCasesDialogComponent', () => {
    let fixture: ComponentFixture<SandboxAddTestCasesDialogComponent>;
    let comp: SandboxAddTestCasesDialogComponent;
    let handlers: Handlers;
    let applied: string[][];

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(SandboxAddTestCasesDialogComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        applied = [];
        comp.applied.subscribe((tests) => applied.push(tests));
        fixture.componentRef.setInput('structure', STRUCTURE);
        fixture.componentRef.setInput('ownTests', ['de.a.SortingTest', 'de.gone.OldTest']);
        fixture.componentRef.setInput('otherTests', new Map([['de.a.MathTest#divide', 'Stress']]));
        comp.visible.set(true);
        fixture.detectChanges();
    });

    it('lists the test classes by package and locks the tests of other policies and of switched off classes', () => {
        const packages = comp.packages();

        expect(packages.map((group) => group.packageName)).toEqual(['de.a', 'de.b']);
        expect(packages[0].classes.map((node) => node.simpleName)).toEqual(['SortingTest', 'MathTest']);
        expect(packages[0].classes[1].cases[1].coveredBy).toBe('Stress');
        expect(packages[0].available).toEqual(['de.a.SortingTest#bubble', 'de.a.SortingTest#merge', 'de.a.MathTest#add']);
        expect(packages[1].classes[0].switchedOff).toBe(true);
        expect(packages[1].available).toEqual([]);
        // A whole class stands for each of its cases.
        expect([...comp.selection()]).toEqual(['de.a.SortingTest#bubble', 'de.a.SortingTest#merge', 'de.gone.OldTest']);
        expect(comp.unconnected()).toEqual(['de.a.MathTest#add']);
    });

    it('assigns a fully selected class as a whole and keeps the entries of unknown classes', () => {
        handlers.toggleKeys(['de.a.SortingTest#merge']);
        handlers.selectAllUnconnected();

        expect(comp.addedCount()).toBe(1);
        expect(comp.removedCount()).toBe(1);
        expect(comp.changeOf('de.a.MathTest#add')).toBe('added');
        expect(comp.changeOf('de.a.SortingTest#merge')).toBe('removed');
        expect(comp.changeOf('de.a.SortingTest#bubble')).toBeUndefined();
        expect(comp.changeOf('de.a.UnknownTest#case')).toBeUndefined();
        handlers.apply();

        expect(applied).toEqual([['de.gone.OldTest', 'de.a.SortingTest#bubble', 'de.a.MathTest#add']]);
        expect(comp.visible()).toBe(false);
    });

    it('sets up the selection once the structure of the first opening arrives', () => {
        const delayed = TestBed.createComponent(SandboxAddTestCasesDialogComponent);
        const dialog = delayed.componentInstance;
        delayed.componentRef.setInput('ownTests', ['de.a.SortingTest']);
        dialog.visible.set(true);
        delayed.detectChanges();
        expect([...dialog.selection()]).toEqual([]);

        delayed.componentRef.setInput('structure', STRUCTURE);
        delayed.detectChanges();

        expect([...dialog.selection()]).toEqual(['de.a.SortingTest#bubble', 'de.a.SortingTest#merge']);
        expect(dialog.addedCount()).toBe(0);
        expect(dialog.removedCount()).toBe(0);
    });

    it('locks a test case whose own annotation switches the sandbox off and assigns the others one by one', () => {
        const math = comp.packages()[0].classes[1];
        expect(math.cases.map((testCase) => [testCase.name, testCase.switchedOff])).toEqual([
            ['add', false],
            ['divide', false],
            ['unsafe', true],
        ]);
        expect(math.available).toEqual(['de.a.MathTest#add']);

        handlers.toggleKeys(math.available);
        handlers.apply();

        expect(applied[0]).toContain('de.a.MathTest#add');
        expect(applied[0]).not.toContain('de.a.MathTest');
    });

    it('says that checking every test case a search shows captures them one by one, and does not apply while the editor is locked', () => {
        // SortingTest is assigned as a whole; unchecking merge leaves bubble, the only test case the search shows.
        handlers.toggleKeys(['de.a.SortingTest#merge']);
        comp.search.set('bubble');
        const checked = comp.view()[0].classes.find((node) => node.qualifiedName === 'de.a.SortingTest')!;
        expect(checked.allSelected).toBe(true);
        expect(checked.casesOnly).toBe(true);

        fixture.componentRef.setInput('locked', true);
        handlers.apply();
        expect(applied).toEqual([]);
        fixture.componentRef.setInput('locked', false);
        handlers.apply();
        expect(applied[0]).toContain('de.a.SortingTest#bubble');
        expect(applied[0]).not.toContain('de.a.SortingTest');
    });

    it('says that a fully checked class with a switched-off test case captures only its test cases, not the class as a whole', () => {
        const math = comp.view()[0].classes.find((node) => node.qualifiedName === 'de.a.MathTest')!;
        expect(math.casesOnly).toBe(true);
        handlers.toggleKeys(math.available);
        const checked = comp.view()[0].classes.find((node) => node.qualifiedName === 'de.a.MathTest')!;
        expect(checked.allSelected).toBe(true);
        expect(checked.casesOnly).toBe(true);
        // A class without a switched-off test case is captured as a whole, so it shows no such note.
        expect(comp.view()[0].classes.find((node) => node.qualifiedName === 'de.a.SortingTest')!.casesOnly).toBe(false);
        expect(comp.view()[1].classes[0].casesOnly).toBe(false);
    });

    it('selects only the test cases a search shows and keeps assigned entries the tree does not show', () => {
        fixture.componentRef.setInput('ownTests', ['de.a.SortingTest#bubble', 'de.a.SortingTest#gone']);
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();
        comp.search.set('add');

        const math = comp.view()[0].classes.find((node) => node.simpleName === 'MathTest')!;
        expect(math.available).toEqual(['de.a.MathTest#add']);
        handlers.toggleKeys(math.available);
        handlers.apply();

        expect(applied[0]).toEqual(['de.a.SortingTest#gone', 'de.a.SortingTest#bubble', 'de.a.MathTest#add']);
    });

    it('keeps the entries of a class whose selection did not change, e.g. its only test case assigned on its own', () => {
        const structure: SandboxTestStructure = {
            testClasses: [
                { qualifiedName: 'de.a.SortingTest', testCases: ['run'], testClass: true },
                { qualifiedName: 'de.a.MathTest', testCases: ['add'], testClass: true },
            ],
        };
        fixture.componentRef.setInput('structure', structure);
        fixture.componentRef.setInput('ownTests', ['de.a.SortingTest#run']);
        fixture.componentRef.setInput('otherTests', new Map());
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();

        handlers.toggleKeys(['de.a.MathTest#add']);
        handlers.apply();

        // SortingTest#run stays assigned on its own, so tests added to SortingTest later do not get the policy.
        expect(applied[0]).toEqual(['de.a.SortingTest#run', 'de.a.MathTest']);
    });

    it('offers to load the test structure again inside the dialog after loading it failed, and shows no collapse controls while searching', () => {
        const requested: number[] = [];
        comp.structureRequested.subscribe(() => requested.push(1));
        fixture.componentRef.setInput('structureFailed', true);
        fixture.componentRef.setInput('structure', { testClasses: [] });
        fixture.detectChanges();
        // The dialog renders its content in an overlay of the document.
        const element = (fixture.nativeElement as HTMLElement).ownerDocument;

        expect(element.querySelector('[data-testid="sandbox-add-test-cases-structure-failed"]')).not.toBeNull();
        (element.querySelector('[data-testid="sandbox-add-test-cases-structure-retry"]') as HTMLButtonElement).click();
        expect(requested).toHaveLength(1);

        fixture.componentRef.setInput('structureFailed', false);
        fixture.componentRef.setInput('structure', STRUCTURE);
        fixture.detectChanges();
        expect(element.querySelectorAll('.sp-tree .sp-twisty').length).toBeGreaterThan(0);

        comp.search.set('sort');
        fixture.detectChanges();
        expect(element.querySelectorAll('[data-testid="sandbox-add-test-cases-package"]').length).toBeGreaterThan(0);
        expect(element.querySelectorAll('.sp-tree .sp-twisty')).toHaveLength(0);
    });

    it('names no other policy for a package whose test cases are only switched off', () => {
        const stress = comp.view().find((group) => group.packageName === 'de.b')!;

        expect(stress.available).toEqual([]);
        expect(stress.capturedByOthers).toBe(false);
        // A package whose test cases are partly free names no other policy either.
        expect(comp.view().find((group) => group.packageName === 'de.a')!.capturedByOthers).toBe(false);
    });

    it('says that every test case of a package is captured only if no one of them is merely switched off', () => {
        fixture.componentRef.setInput('ownTests', []);
        fixture.componentRef.setInput(
            'otherTests',
            new Map([
                ['de.a.SortingTest', 'Stress'],
                ['de.a.MathTest#add', 'Stress'],
                ['de.a.MathTest#divide', 'Stress'],
            ]),
        );
        fixture.detectChanges();
        // MathTest#unsafe runs without the sandbox, so it is no other policy's.
        expect(comp.view().find((group) => group.packageName === 'de.a')!.capturedByOthers).toBe(false);

        comp.search.set('SortingTest');
        fixture.detectChanges();
        expect(comp.view().find((group) => group.packageName === 'de.a')!.capturedByOthers).toBe(true);
    });

    it('drops the hidden entries of a class it assigns as a whole and does not select a switched off test case', () => {
        fixture.componentRef.setInput('ownTests', ['de.a.SortingTest#bubble', 'de.a.SortingTest#gone', 'de.a.MathTest#unsafe']);
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();

        expect([...comp.selection()]).toEqual(['de.a.SortingTest#bubble', 'de.a.SortingTest#gone']);
        handlers.toggleKeys(['de.a.SortingTest#merge']);
        handlers.apply();

        expect(applied[0]).toEqual(['de.a.SortingTest']);
    });

    it('selects the overloaded and inherited test cases of a class together and names them next to the other test cases', () => {
        fixture.componentRef.setInput('structure', {
            testClasses: [
                ...STRUCTURE.testClasses!,
                { qualifiedName: 'de.c.OverloadTest', testCases: ['check', 'ordinary'], testClass: true, overloadedCases: ['check'], inheritedCases: ['inheritedRun'] },
            ],
        });
        fixture.componentRef.setInput('ownTests', ['de.c.OverloadTest']);
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();
        const node = comp.packages().find((group) => group.packageName === 'de.c')!.classes[0];
        expect(node.cases.map((testCase) => [testCase.name, testCase.classBound, testCase.switchedOff])).toEqual([
            ['check', 'overloaded', false],
            ['ordinary', undefined, false],
            ['inheritedRun', 'inherited', false],
        ]);

        // Editing another class keeps the class with the class-bound test cases assigned as a whole.
        handlers.toggleKeys(['de.a.MathTest#add']);
        handlers.apply();
        expect(applied[0]).toEqual(['de.a.MathTest#add', 'de.c.OverloadTest']);

        // Releasing one class-bound test case releases the others, but not the other test cases of the class.
        handlers.toggleKeys(['de.c.OverloadTest#check']);
        expect(comp.selection().has('de.c.OverloadTest#inheritedRun')).toBe(false);
        expect(comp.selection().has('de.c.OverloadTest#ordinary')).toBe(true);
        handlers.toggleKeys(['de.c.OverloadTest#inheritedRun']);
        expect(comp.selection().has('de.c.OverloadTest#check')).toBe(true);
        handlers.toggleKeys(['de.c.OverloadTest#ordinary']);
        comp.visible.set(true);
        handlers.apply();
        // The class-bound test cases are named one by one, so the class annotation keeps their policy.
        expect(applied[1]).toEqual(['de.a.MathTest#add', 'de.c.OverloadTest#check', 'de.c.OverloadTest#inheritedRun']);

        // The disabled checkbox of a class-bound test case is described by a text of its own, not only by its tooltip.
        comp.visible.set(true);
        (comp as unknown as { toggleOpen(key: string): void }).toggleOpen('de.c.OverloadTest');
        fixture.detectChanges();
        const root = (fixture.nativeElement as HTMLElement).ownerDocument;
        const descriptions = Array.from(root.querySelectorAll<HTMLElement>('[data-testid="sandbox-add-test-cases-class-bound"]'));
        expect(descriptions.map((description) => description.id)).toEqual(['sandboxClassBound-de.c.OverloadTest#check', 'sandboxClassBound-de.c.OverloadTest#inheritedRun']);
        expect(descriptions.map((description) => description.textContent?.trim())).toEqual([
            'artemisApp.sandbox.editor.assign.classBoundCase.overloaded',
            'artemisApp.sandbox.editor.assign.classBoundCase.inherited',
        ]);
    });

    it('sets up the selection again from a newer structure that arrives while it is open', () => {
        fixture.componentRef.setInput('structure', undefined);
        fixture.detectChanges();
        fixture.componentRef.setInput('structure', {
            testClasses: [{ qualifiedName: 'de.a.SortingTest', testCases: ['bubble', 'merge', 'added'], testClass: true }, ...STRUCTURE.testClasses!.slice(1)],
        });
        fixture.detectChanges();

        expect([...comp.selection()]).toContain('de.a.SortingTest#added');
        handlers.toggleKeys(['de.a.MathTest#add']);
        handlers.apply();
        expect(applied[0]).toContain('de.a.SortingTest');
    });

    it('keeps what was checked before a newer structure arrived and does not apply while it loads', () => {
        handlers.toggleKeys(['de.a.MathTest#add']);
        comp.search.set('Math');
        fixture.componentRef.setInput('structure', undefined);
        fixture.detectChanges();
        handlers.apply();
        expect(applied).toEqual([]);

        fixture.componentRef.setInput('structure', {
            testClasses: [{ qualifiedName: 'de.a.SortingTest', testCases: ['bubble', 'merge', 'added'], testClass: true }, ...STRUCTURE.testClasses!.slice(1)],
        });
        fixture.detectChanges();

        expect([...comp.selection()]).toEqual(expect.arrayContaining(['de.a.SortingTest#added', 'de.a.MathTest#add']));
        expect(comp.search()).toBe('Math');
        handlers.apply();
        expect(applied[0]).toEqual(['de.gone.OldTest', 'de.a.SortingTest', 'de.a.MathTest#add']);
    });

    it('keeps what was checked while the newer structure fails to load, until a Retry loads it', () => {
        handlers.toggleKeys(['de.a.MathTest#add']);
        fixture.componentRef.setInput('structure', undefined);
        fixture.detectChanges();
        // The editor shows a failed request as an empty structure.
        fixture.componentRef.setInput('structure', { testClasses: [] });
        fixture.componentRef.setInput('structureFailed', true);
        fixture.detectChanges();
        fixture.componentRef.setInput('structure', undefined);
        fixture.componentRef.setInput('structureFailed', false);
        fixture.detectChanges();

        fixture.componentRef.setInput('structure', STRUCTURE);
        fixture.detectChanges();

        expect([...comp.selection()]).toContain('de.a.MathTest#add');
    });

    it('keeps a class selected as a whole, with the test cases a newer structure adds to it', () => {
        fixture.componentRef.setInput('ownTests', []);
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();
        handlers.toggleKeys(['de.a.SortingTest#bubble', 'de.a.SortingTest#merge']);

        fixture.componentRef.setInput('structure', undefined);
        fixture.detectChanges();
        fixture.componentRef.setInput('structure', {
            testClasses: [{ qualifiedName: 'de.a.SortingTest', testCases: ['bubble', 'merge', 'added'], testClass: true }, ...STRUCTURE.testClasses!.slice(1)],
        });
        fixture.detectChanges();

        expect(comp.selection().has('de.a.SortingTest#added')).toBe(true);
        handlers.apply();
        expect(applied[0]).toEqual(['de.a.SortingTest']);
    });

    it('restores a class of overloaded test cases only that was selected as a whole, and leaves unchanged classes to the new assignments', () => {
        const withOverloads = {
            testClasses: [
                ...STRUCTURE.testClasses!,
                { qualifiedName: 'de.d.OnlyOverloads', testCases: ['check', 'verify'], testClass: true, overloadedCases: ['check', 'verify'] },
            ],
        };
        fixture.componentRef.setInput('structure', withOverloads);
        fixture.componentRef.setInput('ownTests', ['de.a.SortingTest']);
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();
        handlers.toggleKeys(['de.d.OnlyOverloads#check', 'de.d.OnlyOverloads#verify']);

        // Meanwhile the repository released SortingTest, which the instructor did not change here.
        fixture.componentRef.setInput('structure', undefined);
        fixture.detectChanges();
        fixture.componentRef.setInput('ownTests', []);
        fixture.componentRef.setInput('structure', withOverloads);
        fixture.detectChanges();

        expect(comp.selection().has('de.d.OnlyOverloads#check')).toBe(true);
        expect(comp.selection().has('de.a.SortingTest#bubble')).toBe(false);
        handlers.apply();
        expect(applied[0]).toEqual(['de.d.OnlyOverloads']);
    });

    it('selects the class-bound test cases that a newer structure adds together with the selected ones', () => {
        const withInherited = (inheritedCases: string[]) => ({
            testClasses: [
                ...STRUCTURE.testClasses!,
                { qualifiedName: 'de.c.BaseTest', testCases: ['check', 'run', 'solo'], testClass: true, overloadedCases: ['check'], inheritedCases },
            ],
        });
        fixture.componentRef.setInput('structure', withInherited(['inheritedRun']));
        fixture.componentRef.setInput('ownTests', []);
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();
        handlers.toggleKeys(['de.c.BaseTest#check']);
        expect(comp.selection().has('de.c.BaseTest#inheritedRun')).toBe(true);

        // The class now inherits another test case, which uses the policy of the class annotation as well.
        fixture.componentRef.setInput('structure', undefined);
        fixture.detectChanges();
        fixture.componentRef.setInput('structure', withInherited(['inheritedRun', 'inheritedExtra']));
        fixture.detectChanges();

        expect(comp.changeOf('de.c.BaseTest#inheritedExtra')).toBe('added');
        handlers.apply();
        expect(applied[0]).toEqual(['de.c.BaseTest#check', 'de.c.BaseTest#inheritedRun', 'de.c.BaseTest#inheritedExtra']);
    });

    it('selects a class of overloaded test cases only as a whole, also when the search shows part of it', () => {
        fixture.componentRef.setInput('structure', {
            testClasses: [
                ...STRUCTURE.testClasses!,
                { qualifiedName: 'de.d.OnlyOverloads', testCases: ['check', 'verify'], testClass: true, overloadedCases: ['check', 'verify'] },
            ],
        });
        fixture.componentRef.setInput('ownTests', []);
        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();
        comp.search.set('check');

        const node = comp.view().find((group) => group.packageName === 'de.d')!.classes[0];
        expect(node.available).toEqual(['de.d.OnlyOverloads#check']);
        handlers.toggleKeys(node.available);
        expect(comp.addedCount()).toBe(2);
        handlers.apply();

        expect(applied[0]).toEqual(['de.d.OnlyOverloads']);
    });

    it('checks a whole group and unchecks it when every case is selected', () => {
        const keys = comp.packages()[0].available;
        handlers.toggleKeys(keys);
        expect(comp.isAllSelected(keys)).toBe(true);
        handlers.toggleKeys(keys);
        expect(comp.selectedCount(keys)).toBe(0);
    });

    it('shows the state of the test cases a search keeps for their class', () => {
        comp.search.set('unsafe');
        const unsafe = comp.filteredPackages()[0].classes[0];
        expect(unsafe.cases.map((testCase) => testCase.name)).toEqual(['unsafe']);
        expect(unsafe.switchedOff).toBe(true);
        expect(unsafe.lockedBy).toBeUndefined();

        comp.search.set('divide');
        expect(comp.filteredPackages()[0].classes[0].lockedBy).toBe('Stress');
    });

    it('filters by package, class and test case and opens what matches', () => {
        comp.search.set('divi');
        expect(comp.filteredPackages().map((group) => group.classes.map((node) => node.cases.map((testCase) => testCase.name)))).toEqual([[['divide']]]);
        expect(comp.isOpen('de.a.MathTest', false)).toBe(true);

        comp.search.set('de.b');
        expect(comp.filteredPackages()).toHaveLength(1);
        expect(comp.filteredPackages()[0].classes[0].cases).toHaveLength(1);

        comp.search.set('');
        expect(comp.isOpen('de.a', true)).toBe(true);
        expect(comp.isOpen('de.a.MathTest', false)).toBe(false);
    });
});
