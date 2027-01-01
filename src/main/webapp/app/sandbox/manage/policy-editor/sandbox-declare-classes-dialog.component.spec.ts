import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxDeclareClassesDialogComponent } from 'app/sandbox/manage/policy-editor/sandbox-declare-classes-dialog.component';

const STRUCTURE = {
    testClasses: [
        { qualifiedName: 'de.b.StressTest', testClass: true, testCases: ['run'] },
        { qualifiedName: 'de.a.SortingTest', testClass: true, testCases: ['sorts'] },
        { qualifiedName: 'de.a.Helper', testClass: false },
    ],
};

describe('SandboxDeclareClassesDialogComponent', () => {
    let fixture: ComponentFixture<SandboxDeclareClassesDialogComponent>;
    let comp: SandboxDeclareClassesDialogComponent;
    let applied: string[][];

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(SandboxDeclareClassesDialogComponent);
        comp = fixture.componentInstance;
        applied = [];
        comp.applied.subscribe((classes) => applied.push(classes));
        fixture.componentRef.setInput('assignedClasses', ['de.a.SortingTest']);
        fixture.componentRef.setInput('extraClasses', ['de.a.Gone']);
        fixture.componentRef.setInput('structure', STRUCTURE);
        comp.visible.set(true);
        fixture.detectChanges();
    });

    const rows = () => [...document.querySelectorAll<HTMLElement>('[data-testid="sandbox-declare-classes-row"]')];
    const checkboxes = () => rows().map((row) => row.querySelector<HTMLInputElement>('input[type="checkbox"]')!);
    const applyButton = () => document.querySelector<HTMLButtonElement>('[data-testid="sandbox-declare-classes-apply"]')!;

    it('lists the classes by package, with those of assigned test cases locked', () => {
        expect(comp.packages().map((group) => [group.packageName, group.classes.map((option) => [option.simpleName, option.assigned, option.helper])])).toEqual([
            [
                'de.a',
                [
                    // A declared class that the repository no longer has can still be removed.
                    ['Gone', false, false],
                    ['Helper', false, true],
                    ['SortingTest', true, false],
                ],
            ],
            ['de.b', [['StressTest', false, false]]],
        ]);
        expect(checkboxes().map((checkbox) => [checkbox.checked, checkbox.disabled])).toEqual([
            [true, false],
            [false, false],
            [true, true],
            [false, false],
        ]);
    });

    it('applies the declared and removed classes', () => {
        expect(applyButton().disabled).toBe(true);

        checkboxes()[0].click();
        checkboxes()[1].click();
        fixture.detectChanges();
        expect(comp.changes()).toEqual({ added: 1, removed: 1 });
        applyButton().click();

        expect(applied).toEqual([['de.a.Helper']]);
        expect(comp.visible()).toBe(false);
    });

    it('finds classes by name and starts over when it opens again', () => {
        comp.search.set('stress');
        fixture.detectChanges();
        expect(rows()).toHaveLength(1);
        checkboxes()[0].click();

        comp.visible.set(false);
        fixture.detectChanges();
        comp.visible.set(true);
        fixture.detectChanges();

        expect(comp.search()).toBe('');
        expect(comp.changes()).toEqual({ added: 0, removed: 0 });
    });

    it('offers to load the classes again after a failure and applies nothing meanwhile', () => {
        let requested = 0;
        comp.structureRequested.subscribe(() => requested++);
        fixture.componentRef.setInput('structure', { testClasses: [] });
        fixture.componentRef.setInput('structureFailed', true);
        fixture.detectChanges();

        document.querySelector<HTMLButtonElement>('[data-testid="sandbox-declare-classes-structure-retry"]')!.click();

        expect(requested).toBe(1);
        expect(applyButton().disabled).toBe(true);
    });
});
