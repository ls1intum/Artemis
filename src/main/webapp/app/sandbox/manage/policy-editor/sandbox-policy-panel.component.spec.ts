import { beforeEach, describe, expect, it } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxPolicyReadOnlyReasonEnum } from 'app/openapi/model/sandbox-policy';
import { PolicyFile } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.model';
import { EditorPolicy, editorPolicyOf, summarizeChanges, withRows } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPolicyPanelComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-panel.component';

const FILE: PolicyFile = {
    policyPath: 'test/SecurityPolicy.yaml',
    content: 'thisPolicyFileCompliesToThePolicyVersion: 1\n',
    document: { policyPath: 'test/SecurityPolicy.yaml', supervisedPackage: 'de.example', testClasses: ['de.example.SortingTest'] },
    assignedTests: ['de.example.SortingTest'],
};

type Handlers = {
    onNameChange(name: string): void;
    onDocumentChange(document: EditorPolicy['working']): void;
    onAssignmentChange(change: { tests: string[]; extraClasses: string[] }): void;
    setBoxCollapsed(box: string, collapsed: boolean): void;
    changesHelpKeys(): { policy: string; resources: string; tests: string };
};

describe('SandboxPolicyPanelComponent', () => {
    let fixture: ComponentFixture<SandboxPolicyPanelComponent>;
    let comp: SandboxPolicyPanelComponent;
    let handlers: Handlers;
    let changes: EditorPolicy[];

    function create(policy: EditorPolicy, policyPath = policy.file?.policyPath ?? ''): void {
        fixture = TestBed.createComponent(SandboxPolicyPanelComponent);
        comp = fixture.componentInstance;
        handlers = comp as unknown as Handlers;
        changes = [];
        comp.policyChange.subscribe((changed) => changes.push(changed));
        fixture.componentRef.setInput('policy', policy);
        fixture.componentRef.setInput('summary', summarizeChanges(policy));
        fixture.componentRef.setInput('policyPath', policyPath);
        fixture.detectChanges();
    }

    function expandAll(): void {
        comp.collapsed.set(false);
        for (const box of ['resources', 'tests']) {
            handlers.setBoxCollapsed(box, false);
        }
        fixture.detectChanges();
    }

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
    });

    it('renders the boxes of an editable policy and emits its changes', () => {
        create(editorPolicyOf(FILE));
        expandAll();

        const element: HTMLElement = fixture.nativeElement;
        expect(element.querySelector('[data-testid="sandbox-policy-file"]')?.textContent).toContain('SecurityPolicy.yaml');
        for (const id of ['sandbox-policy-resources', 'sandbox-policy-tests', 'sandbox-policy-supervised', 'sandbox-policy-name']) {
            expect(element.querySelector(`[data-testid="${id}"]`)).not.toBeNull();
        }
        expect(comp.idPrefix()).toMatch(/^sandboxPolicy\d+$/);
        expect(TestBed.createComponent(SandboxPolicyPanelComponent).componentInstance.idPrefix()).not.toBe(comp.idPrefix());

        handlers.onNameChange('Stress');
        handlers.onDocumentChange(withRows(comp.policy().working!, 'packages', [{ packageName: 'org.apache.commons' }]));
        handlers.onAssignmentChange({ tests: ['de.example.SortingTest', 'de.example.StressTest'], extraClasses: [] });

        expect(changes[0].name).toBe('Stress');
        expect(changes[1].working?.packages).toEqual([{ packageName: 'org.apache.commons' }]);
        expect(changes[2].tests).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
        expect(changes[2].working?.testClasses).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
        // The panel never changes the policy it shows; the editor does once it receives the change.
        expect(comp.policy().name).toBe('Security Policy');
    });

    it('opens and closes each box on its own', () => {
        create(editorPolicyOf(FILE));
        comp.collapsed.set(false);
        handlers.setBoxCollapsed('tests', false);

        expect(comp.boxCollapsed()).toEqual({ resources: true, tests: false });

        handlers.setBoxCollapsed('tests', true);
        expect(comp.boxCollapsed()).toEqual({ resources: true, tests: true });
    });

    it('names the file a renamed policy is saved to and counts its changes in the singular or plural', () => {
        const policy = editorPolicyOf(FILE);
        const renamed = { ...policy, name: 'Stress', working: withRows(policy.working!, 'packages', [{ packageName: 'org.apache.commons' }]) };
        create(renamed, 'test/Stress.yaml');

        expect(comp.fileName()).toBe('Stress.yaml');
        expect(handlers.changesHelpKeys()).toEqual({
            policy: 'artemisApp.sandbox.editor.policy.changesHelp.other',
            resources: 'artemisApp.sandbox.editor.policy.boxChangesHelp.one',
            tests: 'artemisApp.sandbox.editor.policy.boxChangesHelp.other',
        });
        expect(fixture.nativeElement.querySelector('[data-testid="sandbox-policy-changes"]')).not.toBeNull();
    });

    it('falls back to the committed file name while the name of the policy gives no path', () => {
        create(editorPolicyOf(FILE), '');

        expect(comp.fileName()).toBe('SecurityPolicy.yaml');
    });

    it('marks a new policy and lets the instructor delete it', () => {
        const policy: EditorPolicy = {
            id: 'new-1',
            working: { policyPath: '', testClasses: [] },
            baseTests: [],
            tests: [],
            baseExtraClasses: [],
            extraClasses: [],
            name: '',
        };
        create(policy);
        let deletions = 0;
        comp.deleteRequested.subscribe(() => deletions++);

        expect(fixture.nativeElement.querySelector('[data-testid="sandbox-policy-new"]')).not.toBeNull();
        expect(comp.fileName()).toBe('');
        fixture.nativeElement.querySelector('[data-testid="sandbox-policy-delete"]').click();
        expect(deletions).toBe(1);
    });

    it('offers the YAML of a policy only once the policy is expanded', () => {
        create(editorPolicyOf(FILE));
        const viewYaml = () => fixture.nativeElement.querySelector('[data-testid="sandbox-policy-view-yaml"]');
        expect(viewYaml()).toBeNull();

        comp.collapsed.set(false);
        fixture.detectChanges();
        let opened = 0;
        comp.viewYaml.subscribe(() => opened++);
        viewYaml().click();
        expect(opened).toBe(1);
    });

    it('ends a conflict of an assignment whose whole class the instructor keeps', () => {
        const conflict = { testClass: 'de.example.SortingTest', removedTestCases: ['de.example.SortingTest#first'] };
        create({ ...editorPolicyOf(FILE), assignmentConflicts: [conflict, { testClass: 'de.example.StressTest', removedTestCases: ['de.example.StressTest#run'] }] });

        (comp as unknown as { onWholeClassKept(testClass: string): void }).onWholeClassKept('de.example.StressTest');

        expect(changes[0].assignmentConflicts).toEqual([conflict]);
        expect(changes[0].tests).toEqual(comp.policy().tests);
    });

    it('associates every label with its control', () => {
        create(editorPolicyOf(FILE));
        expandAll();

        const element: HTMLElement = fixture.nativeElement;
        const labels = Array.from(element.querySelectorAll<HTMLLabelElement>('label[for]'));
        expect(labels.length).toBeGreaterThan(0);
        // Each label points to a control a click and a screen reader can reach, not only to an element with that id.
        for (const label of labels) {
            expect(label.textContent?.trim()).not.toBe('');
            expect(label.control).not.toBeNull();
            expect(label.control?.id).toBe(label.htmlFor);
        }
        const name = element.querySelector('[data-testid="sandbox-policy-name"]');
        expect(labels.find((label) => label.htmlFor === `${comp.idPrefix()}Name`)?.control).toBe(name);
    });

    it('shows a policy it cannot edit as read-only with the reason', () => {
        create(editorPolicyOf({ ...FILE, document: undefined, readOnlyReason: SandboxPolicyReadOnlyReasonEnum.YamlError, errorLine: 3 }));
        comp.collapsed.set(false);
        fixture.detectChanges();

        const element: HTMLElement = fixture.nativeElement;
        expect(comp.readOnly()).toBe(true);
        expect(element.querySelector('[data-testid="sandbox-policy-read-only"]')).not.toBeNull();
        expect(element.querySelector('[data-testid="sandbox-policy-read-only-reason"]')).not.toBeNull();
        expect(element.querySelector('[data-testid="sandbox-policy-resources"]')).toBeNull();
        expect(element.querySelector('[data-testid="sandbox-policy-name"]')).toBeNull();
    });
});
