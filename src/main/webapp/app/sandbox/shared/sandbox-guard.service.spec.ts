import { TestBed } from '@angular/core/testing';
import { Router, UrlTree, provideRouter } from '@angular/router';
import { MODULE_FEATURE_SANDBOX } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { SandboxGuard } from 'app/sandbox/shared/sandbox-guard.service';

describe('SandboxGuard', () => {
    const isModuleFeatureActive = vi.fn();

    beforeEach(() => {
        isModuleFeatureActive.mockReset();
        TestBed.configureTestingModule({
            providers: [{ provide: ProfileService, useValue: { isModuleFeatureActive } }, provideRouter([])],
        });
    });

    it('allows the page while the sandbox module is enabled', () => {
        isModuleFeatureActive.mockReturnValue(true);
        expect(TestBed.inject(SandboxGuard).canActivate()).toBe(true);
        expect(isModuleFeatureActive).toHaveBeenCalledExactlyOnceWith(MODULE_FEATURE_SANDBOX);
    });

    it('redirects to the start page while the sandbox module is disabled', () => {
        isModuleFeatureActive.mockReturnValue(false);
        const result = TestBed.inject(SandboxGuard).canActivate();
        expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/');
    });
});
