import { beforeEach, describe, expect, it } from 'vitest';
import { PolicyReadOnlyReason } from 'app/openapi/model/policy-read-only-reason';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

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
    onDocumentChange(document: EditorPolicy['working']): void;
    onAssignmentChange(change: { tests: string[]; extraClasses: string[] }): void;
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

    function element(testId: string): HTMLElement | null {
        return (fixture.nativeElement as HTMLElement).querySelector(`[data-testid="${testId}"]`);
    }

    function click(testId: string): void {
        element(testId)!.click();
        fixture.detectChanges();
    }

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
    });

    it('shows an editable policy and emits its changes', () => {
        create(editorPolicyOf(FILE));

        expect(element('sandbox-policy-file')?.textContent).toContain('SecurityPolicy.yaml');
        expect(element('sandbox-policy-supervised')?.textContent).toContain('de.example');

        handlers.onDocumentChange(withRows(comp.policy().working!, 'packages', [{ packageName: 'org.apache.commons' }]));
        handlers.onAssignmentChange({ tests: ['de.example.SortingTest', 'de.example.StressTest'], extraClasses: [] });

        expect(changes[0].working?.packages).toEqual([{ packageName: 'org.apache.commons' }]);
        expect(changes[1].tests).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
        expect(changes[1].working?.testClasses).toEqual(['de.example.SortingTest', 'de.example.StressTest']);
        // The panel never changes the policy it shows; the editor does once it receives the change.
        expect(comp.policy().working?.packages).toBeUndefined();
    });

    it('counts and emits changes of the test behavior', async () => {
        const policy = editorPolicyOf(FILE);
        policy.working!.testBehavior = { timeout: { limit: '2 SECONDS' } };
        create(policy);
        click('sandbox-policy-tab-behavior');
        expect(fixture.nativeElement.querySelector('jhi-sandbox-test-behavior')).not.toBeNull();
        expect(comp.tabs().find((tab) => tab.value === 'behavior')?.changes).toBe(1);

        await fixture.whenStable();
        element('sandbox-behavior-timeout')!.querySelector<HTMLElement>('[role="switch"]')!.click();

        expect(changes[0].working?.testBehavior).toBeUndefined();
        expect(summarizeChanges(changes[0]).total).toBe(0);
    });

    it('shows the content of the chosen tab only', () => {
        create(editorPolicyOf(FILE));
        const shown = () => ['jhi-sandbox-resource-access', 'jhi-sandbox-test-cases', 'jhi-sandbox-policy-yaml'].map((tag) => !!fixture.nativeElement.querySelector(tag));
        expect(shown()).toEqual([true, false, false]);

        click('sandbox-policy-tab-tests');
        expect(shown()).toEqual([false, true, false]);

        let requested = 0;
        comp.unsavedYamlRequested.subscribe(() => requested++);
        click('sandbox-policy-tab-yaml');
        expect(shown()).toEqual([false, false, true]);
        expect(requested).toBe(1);
    });

    it('renames the policy once the new name is applied', async () => {
        create(editorPolicyOf(FILE));
        const type = (name: string) => {
            const input = element('sandbox-policy-name') as HTMLInputElement;
            input.value = name;
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        };

        click('sandbox-policy-rename');
        // ngModel writes the current name to the input asynchronously.
        await fixture.whenStable();
        type(' ');
        expect((element('sandbox-policy-name-apply') as HTMLButtonElement).disabled).toBe(true);
        type('Stress ');
        expect(changes).toEqual([]);
        click('sandbox-policy-name-apply');

        expect(changes.map((changed) => changed.name)).toEqual(['Stress']);
        expect(element('sandbox-policy-name')).toBeNull();
    });

    it('stops renaming when another policy is chosen', () => {
        create(editorPolicyOf(FILE));
        click('sandbox-policy-rename');

        fixture.componentRef.setInput('policy', editorPolicyOf({ ...FILE, policyPath: 'test/StressPolicy.yaml' }));
        fixture.detectChanges();

        expect(comp.renaming()).toBe(false);
    });

    it('names the file a renamed policy is saved to and counts the changes of each tab', () => {
        const policy = editorPolicyOf(FILE);
        const renamed = { ...policy, name: 'Stress', working: withRows(policy.working!, 'packages', [{ packageName: 'org.apache.commons' }]) };
        create(renamed, 'test/Stress.yaml');

        expect(comp.fileName()).toBe('Stress.yaml');
        expect(comp.tabs().map((tab) => tab.changes)).toEqual([1, 0, 0, 0]);
        expect(element('sandbox-policy-tab-access')?.querySelector('[data-testid="sandbox-policy-tab-changes"]')).not.toBeNull();
        expect(element('sandbox-policy-tab-tests')?.querySelector('[data-testid="sandbox-policy-tab-changes"]')).toBeNull();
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

    it('associates the label of the name with its control', () => {
        create(editorPolicyOf(FILE));
        click('sandbox-policy-rename');

        const label = (fixture.nativeElement as HTMLElement).querySelector<HTMLLabelElement>('label[for]');
        expect(label?.control).toBe(element('sandbox-policy-name'));
    });

    it('shows only the file of a policy it cannot edit', () => {
        create(editorPolicyOf({ ...FILE, document: undefined, readOnlyReason: PolicyReadOnlyReason.YamlError, errorLine: 3 }));

        expect(comp.readOnly()).toBe(true);
        expect(element('sandbox-policy-read-only')).not.toBeNull();
        expect(element('sandbox-yaml-view')).not.toBeNull();
        expect(element('sandbox-policy-tab-access')).toBeNull();
        expect(element('sandbox-policy-rename')).toBeNull();
    });
});
