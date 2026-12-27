import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideLocationMocks } from '@angular/common/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MockProvider } from 'ng-mocks';
import { AlertService } from 'app/foundation/service/alert.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { AuthServerProvider } from 'app/core/auth/auth-jwt.service';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE, LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE, LtiLaunchResponse, LtiLoginContinuationService } from './lti-login-continuation.service';

@Component({ template: '' })
class DestinationComponent {}

describe('LTI launch completed after the identity provider sign-in', () => {
    const completeUrl = 'api/lti/lti13/oidc-sign-in/complete';
    const launch: LtiLaunchResponse = {
        targetLinkUri: `${window.location.origin}/courses/1/exercises/2?isMultiLaunch=true`,
        ltiIdToken: 'lti-id-token',
        clientRegistrationId: 'edx',
    };
    let service: LtiLoginContinuationService;
    let storage: SessionStorageService;
    let router: Router;
    let http: HttpTestingController;
    let alertService: AlertService;
    let loginOIDC: ReturnType<typeof vi.fn>;

    beforeEach(() => {
        sessionStorage.clear();
        loginOIDC = vi.fn();
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                provideLocationMocks(),
                provideRouter([
                    { path: 'courses', component: DestinationComponent },
                    { path: 'courses/:courseId/exercises/:exerciseId', component: DestinationComponent },
                ]),
                { provide: AuthServerProvider, useValue: { loginOIDC } },
                { provide: AlertService, useValue: { error: vi.fn() } },
                MockProvider(ThemeService),
            ],
        });
        service = TestBed.inject(LtiLoginContinuationService);
        storage = TestBed.inject(SessionStorageService);
        router = TestBed.inject(Router);
        http = TestBed.inject(HttpTestingController);
        alertService = TestBed.inject(AlertService);
    });

    afterEach(() => {
        Reflect.deleteProperty(window, 'opener');
        http.verify();
        sessionStorage.clear();
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    /** jsdom has no opener, so a window that a frame opened is simulated with one. */
    const setOpener = (opener: unknown) => Object.defineProperty(window, 'opener', { configurable: true, get: () => opener });

    it('keeps the handle and sends the browser to the identity provider', () => {
        service.startOidcSignIn('handle', false);

        expect(loginOIDC).toHaveBeenCalledWith(true);
        expect(service.hasPendingLaunch()).toBe(true);
    });

    it('completes the launch with the handle after the sign-in and shows the content', async () => {
        service.startOidcSignIn('handle', false);

        expect(service.resume()).toBe(true);
        const request = http.expectOne(completeUrl);
        expect(request.request.method).toBe('POST');
        expect(request.request.body).toEqual({ handle: 'handle' });
        request.flush(launch);
        await vi.waitFor(() => expect(router.url).toBe('/courses/1/exercises/2?isMultiLaunch=true'));

        expect(storage.retrieve('ltiIdToken')).toBe('lti-id-token');
        expect(storage.retrieve('clientRegistrationId')).toBe('edx');
        expect(service.hasPendingLaunch()).toBe(false);
    });

    it('retries a cancelled navigation from the completed launch without using the handle again', async () => {
        const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValueOnce(false);
        service.startOidcSignIn('handle', false);

        service.resume();
        http.expectOne(completeUrl).flush(launch);
        await vi.waitFor(() => expect(service.hasPendingLaunch()).toBe(true));
        await vi.waitFor(() => expect(service.resume()).toBe(true));

        await vi.waitFor(() => expect(router.url).toBe('/courses/1/exercises/2?isMultiLaunch=true'));
        expect(navigateByUrl).toHaveBeenCalledTimes(2);
        http.expectNone(completeUrl);
        await vi.waitFor(() => expect(service.hasPendingLaunch()).toBe(false));
    });

    it('does not offer the handle again once the completion failed', async () => {
        const navigate = vi.spyOn(router, 'navigate');
        service.startOidcSignIn('handle', false);

        service.resume();
        http.expectOne(completeUrl).flush({}, { status: 403, statusText: 'Forbidden' });
        await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith(['courses']));

        expect(alertService.error).toHaveBeenCalledWith('artemisApp.lti13.oidcSignIn.emailMismatch');
        expect(service.resume()).toBe(false);
    });

    it('explains an expired launch', async () => {
        service.startOidcSignIn('handle', false);

        service.resume();
        http.expectOne(completeUrl).flush({}, { status: 400, statusText: 'Bad Request' });

        await vi.waitFor(() => expect(alertService.error).toHaveBeenCalledWith('artemisApp.lti13.oidcSignIn.expired'));
    });

    it('hands the completed launch to the frame that opened the window and closes the window', async () => {
        const opener = { closed: false, postMessage: vi.fn() };
        setOpener(opener);
        const close = vi.spyOn(window, 'close').mockImplementation(() => {});
        const navigate = vi.spyOn(router, 'navigateByUrl');
        service.startOidcSignIn('handle', true);

        service.resume();
        http.expectOne(completeUrl).flush(launch);
        await vi.waitFor(() => expect(opener.postMessage).toHaveBeenCalled());

        expect(opener.postMessage).toHaveBeenCalledWith({ type: LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE, handle: 'handle', launch }, window.location.origin);
        window.dispatchEvent(
            new MessageEvent('message', {
                origin: 'https://elsewhere.example',
                source: opener as unknown as Window,
                data: { type: LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE, handle: 'handle' },
            }),
        );
        expect(close).not.toHaveBeenCalled();
        window.dispatchEvent(
            new MessageEvent('message', {
                origin: window.location.origin,
                source: opener as unknown as Window,
                data: { type: LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE, handle: 'handle' },
            }),
        );
        await vi.waitFor(() => expect(close).toHaveBeenCalled());
        expect(navigate).not.toHaveBeenCalled();
    });

    it('shows the content in the window when the frame does not take it over', async () => {
        vi.useFakeTimers({ shouldAdvanceTime: true });
        const opener = { closed: false, postMessage: vi.fn() };
        setOpener(opener);
        const close = vi.spyOn(window, 'close').mockImplementation(() => {});
        service.startOidcSignIn('handle', true);

        service.resume();
        http.expectOne(completeUrl).flush(launch);
        await vi.waitFor(() => expect(opener.postMessage).toHaveBeenCalled());
        await vi.advanceTimersByTimeAsync(3000);

        await vi.waitFor(() => expect(router.url).toBe('/courses/1/exercises/2?isMultiLaunch=true'));
        expect(close).not.toHaveBeenCalled();
    });

    it('shows the content in the window when the frame that opened it is gone', async () => {
        setOpener(null);
        service.startOidcSignIn('handle', true);

        service.resume();
        http.expectOne(completeUrl).flush(launch);

        await vi.waitFor(() => expect(router.url).toBe('/courses/1/exercises/2?isMultiLaunch=true'));
    });

    it('refuses a launch target of another origin', async () => {
        service.startOidcSignIn('handle', false);

        service.resume();
        http.expectOne(completeUrl).flush({ ...launch, targetLinkUri: 'https://elsewhere.example/courses/1/exercises/2' });

        await vi.waitFor(() => expect(alertService.error).toHaveBeenCalledWith('artemisApp.lti13.oidcSignIn.failed'));
        expect(router.url).toBe('/courses');
    });
});
