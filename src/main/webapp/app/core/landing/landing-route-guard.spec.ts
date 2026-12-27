import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { User } from 'app/account/user/user.model';
import { landingRouteGuard } from 'app/core/landing/landing-route.guard';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';

@Component({ template: '', standalone: true })
class DummyComponent {}

describe('Landing page route guard', () => {
    let accountService: AccountService;
    let router: Router;
    let pendingLaunch: boolean;

    beforeEach(async () => {
        pendingLaunch = false;
        await TestBed.configureTestingModule({
            providers: [
                provideRouter([
                    { path: '', component: DummyComponent, canActivate: [landingRouteGuard] },
                    { path: 'courses', component: DummyComponent },
                    { path: 'sign-in', component: DummyComponent },
                ]),
                { provide: AccountService, useClass: MockAccountService },
                { provide: LtiLoginContinuationService, useValue: { hasPendingLaunch: () => pendingLaunch } },
            ],
        }).compileComponents();

        accountService = TestBed.inject(AccountService);
        router = TestBed.inject(Router);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should redirect authenticated users to /courses', async () => {
        accountService.userIdentity.set({ id: 1, login: 'user' } as User);

        await router.navigateByUrl('/');

        expect(router.url).toBe('/courses');
    });

    it('should allow unauthenticated users to access the landing page', async () => {
        accountService.userIdentity.set(undefined);

        await router.navigateByUrl('/');

        expect(router.url).toBe('/');
    });

    it('should hand an OIDC sign-in for an LTI launch to the sign-in page, which completes the launch', async () => {
        accountService.userIdentity.set({ id: 1, login: 'user' } as User);
        pendingLaunch = true;

        await router.navigateByUrl('/');

        expect(router.url).toBe('/sign-in');
    });

    it('should show the landing page to users who are not signed in even with a pending LTI launch', async () => {
        accountService.userIdentity.set(undefined);
        pendingLaunch = true;

        await router.navigateByUrl('/');

        expect(router.url).toBe('/');
    });
});
