import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { Router, provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { PendingChangesGuard } from 'app/foundation/guard/pending-changes.guard';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';

@Component({ template: '' })
class EditStubComponent implements ComponentCanDeactivate {
    canDeactivate(): boolean {
        return false;
    }
}

@Component({ template: '' })
class TargetStubComponent {}

describe('PendingChangesGuard', () => {
    let guard: PendingChangesGuard;
    let confirmSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [PendingChangesGuard, { provide: TranslateService, useClass: MockTranslateService }] });
        guard = TestBed.inject(PendingChangesGuard);
        confirmSpy = vi.spyOn(window, 'confirm');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('allows leaving a component without pending changes without asking', () => {
        const component: ComponentCanDeactivate = { canDeactivate: () => true };

        expect(guard.canDeactivate(component)).toBe(true);
        expect(confirmSpy).not.toHaveBeenCalled();
    });

    it('asks with the warning of the component when there are pending changes', () => {
        confirmSpy.mockReturnValue(false);
        const component: ComponentCanDeactivate = { canDeactivate: () => false, canDeactivateWarning: 'Unsaved changes in this form' };

        expect(guard.canDeactivate(component)).toBe(false);
        expect(confirmSpy).toHaveBeenCalledWith('Unsaved changes in this form');
    });

    it('lets the user confirm leaving a component with pending changes', () => {
        confirmSpy.mockReturnValue(true);

        expect(guard.canDeactivate({ canDeactivate: () => false })).toBe(true);
    });

    it('allows leaving when the route has no active component', () => {
        expect(guard.canDeactivate(null)).toBe(true);
        expect(confirmSpy).not.toHaveBeenCalled();
    });

    describe('with redirecting routes', () => {
        let router: Router;
        let harness: RouterTestingHarness;
        let allowBlocked: boolean;

        beforeEach(async () => {
            allowBlocked = false;
            TestBed.resetTestingModule();
            TestBed.configureTestingModule({
                providers: [
                    { provide: TranslateService, useClass: MockTranslateService },
                    provideRouter([
                        { path: 'edit', component: EditStubComponent, canDeactivate: [PendingChangesGuard] },
                        { path: 'start', children: [], canActivate: [() => TestBed.inject(Router).parseUrl('/target')] },
                        { path: 'blocked', children: [], canActivate: [() => allowBlocked] },
                        { path: 'target', component: TargetStubComponent },
                    ]),
                ],
            });
            router = TestBed.inject(Router);
            harness = await RouterTestingHarness.create();
        });

        it('asks only once when the target of the navigation redirects', async () => {
            confirmSpy.mockReturnValue(true);
            await harness.navigateByUrl('/edit');

            await harness.navigateByUrl('/start');

            expect(confirmSpy).toHaveBeenCalledOnce();
            expect(router.url).toBe('/target');
        });

        it('asks again after a confirmed navigation was refused by its target', async () => {
            confirmSpy.mockReturnValue(true);
            await harness.navigateByUrl('/edit');

            await harness.navigateByUrl('/blocked');
            expect(router.url).toBe('/edit');

            await harness.navigateByUrl('/target');
            expect(confirmSpy).toHaveBeenCalledTimes(2);
            expect(router.url).toBe('/target');
        });
    });
});
