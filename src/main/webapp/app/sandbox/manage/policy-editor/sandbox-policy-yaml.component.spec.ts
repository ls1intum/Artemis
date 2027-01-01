import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxPolicyApi } from 'app/openapi/api/sandbox-policy-api';
import { PolicyReadOnlyReason } from 'app/openapi/model/policy-read-only-reason';
import { editorPolicyOf } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';
import { SandboxPolicyYamlComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-yaml.component';

const POLICY = editorPolicyOf({ policyPath: 'test/SecurityPolicy.yaml', content: 'a: 1\nb: 2\n', document: { policyPath: 'test/SecurityPolicy.yaml' }, assignedTests: [] });

describe('SandboxPolicyYamlComponent', () => {
    let fixture: ComponentFixture<SandboxPolicyYamlComponent>;
    let comp: SandboxPolicyYamlComponent;
    const requested = vi.fn();
    const imported = vi.fn();
    const policyApi = { readPolicyFile: vi.fn() };

    beforeEach(() => {
        vi.clearAllMocks();
        TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: SandboxPolicyApi, useValue: policyApi },
            ],
        });
        fixture = TestBed.createComponent(SandboxPolicyYamlComponent);
        comp = fixture.componentInstance;
        comp.unsavedRequested.subscribe(requested);
        comp.imported.subscribe(imported);
        fixture.componentRef.setInput('exerciseId', 42);
        fixture.componentRef.setInput('fileName', 'SecurityPolicy.yaml');
        fixture.componentRef.setInput('policy', POLICY);
        fixture.componentRef.setInput('commitHash', 'abc1234');
        fixture.componentRef.setInput('unsavedContent', 'a: 1\nb: 3\nc: 4\n');
        fixture.detectChanges();
    });

    function element(testId: string): HTMLElement | null {
        return (fixture.nativeElement as HTMLElement).querySelector(`[data-testid="${testId}"]`);
    }

    async function choose(file: File): Promise<void> {
        const input = element('sandbox-yaml-import-file') as HTMLInputElement;
        Object.defineProperty(input, 'files', { value: [file], configurable: true });
        input.dispatchEvent(new Event('change'));
        // The file is read asynchronously.
        await file.text();
        await fixture.whenStable();
        fixture.detectChanges();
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

    it('exports the version it shows under the file name of the policy', () => {
        const createUrl = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:policy');
        vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
        let download = '';
        vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
            download = this.download;
        });

        element('sandbox-yaml-export')!.click();

        expect(download).toBe('SecurityPolicy.yaml');
        expect((createUrl.mock.calls[0][0] as Blob).size).toBe('a: 1\nb: 3\nc: 4\n'.length);
        vi.restoreAllMocks();
    });

    it('imports a file the server can read', async () => {
        policyApi.readPolicyFile.mockReturnValue(of({ document: { packages: [{ packageName: 'java.util' }] } }));

        await choose(new File(['policy: 1'], 'Other.yaml'));

        expect(policyApi.readPolicyFile).toHaveBeenCalledExactlyOnceWith(42, { content: 'policy: 1' });
        expect(imported).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ packages: [{ packageName: 'java.util' }] }));
        expect(comp.importNotice()).toEqual({ key: 'imported', params: { file: 'Other.yaml', line: undefined }, failed: false });
        expect(comp.importing()).toBe(false);
    });

    it('says why a file cannot be imported', async () => {
        policyApi.readPolicyFile.mockReturnValue(of({ readOnlyReason: PolicyReadOnlyReason.YamlError, errorLine: 3 }));
        await choose(new File(['a: ['], 'Broken.yaml'));
        expect(comp.importNotice()).toEqual({ key: 'importProblem.YAML_ERROR', params: { file: 'Broken.yaml', line: 3 }, failed: true });

        policyApi.readPolicyFile.mockReturnValue(throwError(() => new Error('offline')));
        await choose(new File(['a: 1'], 'Other.yaml'));
        expect(comp.importNotice()?.key).toBe('importFailed');

        policyApi.readPolicyFile.mockClear();
        await choose(new File([new Uint8Array(256 * 1024 + 1)], 'Large.yaml'));
        expect(comp.importNotice()?.key).toBe('importProblem.TOO_LARGE');
        expect(policyApi.readPolicyFile).not.toHaveBeenCalled();
        expect(imported).not.toHaveBeenCalled();
        expect(element('sandbox-yaml-import-notice')?.getAttribute('role')).toBe('alert');
    });

    it('drops a file that is still being read once the policy changes', async () => {
        const file = new File(['policy: 1'], 'Other.yaml');
        const input = element('sandbox-yaml-import-file') as HTMLInputElement;
        Object.defineProperty(input, 'files', { value: [file], configurable: true });
        input.dispatchEvent(new Event('change'));

        fixture.componentRef.setInput('policy', { ...POLICY, id: 'test/StressPolicy.yaml' });
        fixture.detectChanges();
        await file.text();
        await fixture.whenStable();

        expect(policyApi.readPolicyFile).not.toHaveBeenCalled();
        expect(comp.importing()).toBe(false);
    });

    it('offers no import for a read-only policy', () => {
        fixture.componentRef.setInput('policy', { ...POLICY, working: undefined });
        fixture.detectChanges();

        expect(element('sandbox-yaml-import')).toBeNull();
        expect(element('sandbox-yaml-export')).not.toBeNull();
    });
});
