import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { SandboxApi } from 'app/openapi/api/sandbox-api';
import { SandboxConfiguration } from 'app/openapi/model/sandbox-configuration';
import { SandboxSummaryComponent } from 'app/sandbox/manage/sandbox-summary/sandbox-summary.component';

describe('SandboxSummaryComponent', () => {
    let fixture: ComponentFixture<SandboxSummaryComponent>;
    const getConfiguration = vi.fn();

    beforeEach(() => {
        getConfiguration.mockReset();
        TestBed.configureTestingModule({
            providers: [provideRouter([]), { provide: SandboxApi, useValue: { getConfiguration } }, { provide: TranslateService, useClass: MockTranslateService }],
        });
    });

    const query = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`) as HTMLElement | null;
    const render = async () => {
        fixture = TestBed.createComponent(SandboxSummaryComponent);
        fixture.componentRef.setInput('exerciseId', 42);
        await fixture.whenStable();
    };

    it.each([
        [1, 'artemisApp.sandbox.summary.policy'],
        [2, 'artemisApp.sandbox.summary.policies'],
    ])('names the state and the number of policies (%i)', async (count, key) => {
        const configuration: SandboxConfiguration = { status: 'CONFIGURED', policyFiles: Array.from({ length: count }, () => ({ policyPath: 'SecurityPolicy.yaml' })) };
        getConfiguration.mockReturnValue(of(configuration));
        await render();
        expect(getConfiguration).toHaveBeenCalledExactlyOnceWith(42, expect.anything());
        expect(query('sandbox-summary-status')!.textContent).toContain('artemisApp.sandbox.status.configured');
        expect(query('sandbox-summary-policies')!.getAttribute('jhiTranslate') ?? query('sandbox-summary-policies')!.textContent).toContain(key);
    });

    it('names only the state of a sandbox that is off', async () => {
        getConfiguration.mockReturnValue(of({ status: 'INACTIVE' }));
        await render();
        expect(query('sandbox-summary-status')!.textContent).toContain('artemisApp.sandbox.status.inactive');
        expect(query('sandbox-summary-policies')).toBeNull();
    });

    it('still links the page of the security policies when the state cannot be read', async () => {
        getConfiguration.mockReturnValue(throwError(() => new Error('LOAD_FAILED')));
        await render();
        expect(query('sandbox-summary-status')).toBeNull();
        expect(query('sandbox-summary-link')!.getAttribute('href')).toContain('security-policies');
    });
});
