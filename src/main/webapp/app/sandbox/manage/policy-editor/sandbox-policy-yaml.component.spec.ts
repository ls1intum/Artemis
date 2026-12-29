import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { editorPolicyOf } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPolicyYamlComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-yaml.component';

const POLICY = editorPolicyOf({ policyPath: 'test/SecurityPolicy.yaml', content: 'a: 1\nb: 2\n', document: { policyPath: 'test/SecurityPolicy.yaml' }, assignedTests: [] });

describe('SandboxPolicyYamlComponent', () => {
    let fixture: ComponentFixture<SandboxPolicyYamlComponent>;
    let comp: SandboxPolicyYamlComponent;
    const requested = vi.fn();

    beforeEach(() => {
        requested.mockClear();
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(SandboxPolicyYamlComponent);
        comp = fixture.componentInstance;
        comp.unsavedRequested.subscribe(requested);
        fixture.componentRef.setInput('policy', POLICY);
        fixture.componentRef.setInput('commitHash', 'abc1234');
        fixture.componentRef.setInput('unsavedContent', 'a: 1\nb: 3\nc: 4\n');
        fixture.detectChanges();
    });

    function element(testId: string): HTMLElement | null {
        return (fixture.nativeElement as HTMLElement).querySelector(`[data-testid="${testId}"]`);
    }

    it('shows the unsaved and the committed version', () => {
        expect(element('sandbox-yaml-code')?.textContent).toBe('a: 1\nb: 3\nc: 4\n');
        expect(element('sandbox-yaml-view-committed')?.textContent).toContain('abc1234');

        element('sandbox-yaml-view-committed')!.click();
        fixture.detectChanges();

        expect(element('sandbox-yaml-code')?.textContent).toBe('a: 1\nb: 2\n');
    });

    it('shows that the unsaved version renders and that it could not be rendered', () => {
        fixture.componentRef.setInput('unsavedContent', undefined);
        fixture.detectChanges();

        expect(element('sandbox-yaml-code')).toBeNull();
        expect(element('sandbox-yaml-rendering')).not.toBeNull();

        fixture.componentRef.setInput('unsavedFailed', true);
        fixture.detectChanges();
        expect(element('sandbox-yaml-render-failed')).not.toBeNull();
    });

    it('offers no committed version of a new policy', () => {
        fixture.componentRef.setInput('policy', { ...POLICY, file: undefined });
        fixture.detectChanges();

        expect((element('sandbox-yaml-view-committed') as HTMLButtonElement).disabled).toBe(true);
    });

    it('asks for the unsaved version of each policy and shows it first', () => {
        expect(requested).toHaveBeenCalledOnce();
        comp.view.set('committed');

        fixture.componentRef.setInput('policy', { ...POLICY, id: 'test/StressPolicy.yaml' });
        fixture.detectChanges();

        expect(requested).toHaveBeenCalledTimes(2);
        expect(comp.view()).toBe('unsaved');
    });
});
