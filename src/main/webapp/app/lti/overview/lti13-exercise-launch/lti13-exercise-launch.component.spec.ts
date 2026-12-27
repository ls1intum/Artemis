import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HTTP_INTERCEPTORS, HttpClient, HttpErrorResponse, provideHttpClient, withInterceptorsFromDi } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, ActivatedRouteSnapshot, Router, convertToParamMap } from '@angular/router';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { Lti13ExerciseLaunchComponent } from 'app/lti/overview/lti13-exercise-launch/lti13-exercise-launch.component';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { of, throwError } from 'rxjs';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { AuthExpiredInterceptor } from 'app/core/interceptor/auth-expired.interceptor';
import { ErrorHandlerInterceptor } from 'app/core/interceptor/errorhandler.interceptor';
import { LoginService } from 'app/core/login/login.service';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { MockThemeService } from 'test/helpers/mocks/service/mock-theme.service';
import {
    LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE,
    LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE,
    LtiLoginContinuationService,
} from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';
import * as ErrorReporting from 'app/core/error-reporting/capture-exception';

describe('Lti13ExerciseLaunchComponent', () => {
    let fixture: ComponentFixture<Lti13ExerciseLaunchComponent>;
    let comp: Lti13ExerciseLaunchComponent;
    let route: ActivatedRoute;
    let http: HttpClient;
    let accountService: AccountService;
    let sessionStorageService: SessionStorageService;
    let mockRouter: Router;
    let navigateSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(async () => {
        mockRouter = {
            navigate: vi.fn(() => Promise.resolve(true)),
        } as unknown as Router;
        navigateSpy = vi.spyOn(mockRouter, 'navigate');

        route = {
            snapshot: { queryParamMap: convertToParamMap({ state: 'state', id_token: 'id_token' }) },
        } as ActivatedRoute;

        await TestBed.configureTestingModule({
            imports: [Lti13ExerciseLaunchComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ActivatedRoute, useValue: route },
                { provide: AccountService, useClass: MockAccountService },
                { provide: Router, useValue: mockRouter },
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ThemeService, useClass: MockThemeService },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(Lti13ExerciseLaunchComponent);
        comp = fixture.componentInstance;
        accountService = TestBed.inject(AccountService);
        sessionStorageService = TestBed.inject(SessionStorageService);
        sessionStorageService.store<string>('state', 'state');

        http = TestBed.inject(HttpClient);
    });

    afterEach(() => {
        sessionStorageService.clear();
        vi.restoreAllMocks();
        navigateSpy.mockClear();
    });

    it('onInit fail without state', () => {
        const httpStub = vi.spyOn(http, 'post');
        const pending = { url: '/courses/1/exercises/2', ltiIdToken: 'pending-launch', clientRegistrationId: 'moodle' };
        sessionStorageService.store('ltiPendingLaunch', pending);

        route.snapshot = { queryParamMap: convertToParamMap({ id_token: 'id_token' }) } as ActivatedRouteSnapshot;

        comp.ngOnInit();

        expect(comp.isLaunching()).toBe(false);
        expect(httpStub).not.toHaveBeenCalled();
        expect(sessionStorageService.retrieve('ltiPendingLaunch')).toEqual(pending);
    });

    it('onInit fail without token', () => {
        const httpStub = vi.spyOn(http, 'post');
        const pending = { url: '/courses/1/exercises/2', ltiIdToken: 'pending-launch', clientRegistrationId: 'moodle' };
        sessionStorageService.store('ltiPendingLaunch', pending);

        route.snapshot = { queryParamMap: convertToParamMap({ state: 'state' }) } as ActivatedRouteSnapshot;

        comp.ngOnInit();

        expect(comp.isLaunching()).toBe(false);
        expect(httpStub).not.toHaveBeenCalled();
        expect(sessionStorageService.retrieve('ltiPendingLaunch')).toEqual(pending);
    });

    it('onInit no targetLinkUri', () => {
        const httpStub = vi.spyOn(http, 'post').mockReturnValue(of({ ltiIdToken: 'id-token', clientRegistrationId: 'client-id' }));

        expect(comp.isLaunching()).toBe(true);

        comp.ngOnInit();

        expect(httpStub).toHaveBeenCalledOnce();
        expect(httpStub).toHaveBeenCalledWith('/api/lti/public/lti13/auth-login', expect.anything(), expect.anything());

        expect(comp.isLaunching()).toBe(false);
    });

    it('onInit success to call launch endpoint', () => {
        vi.spyOn(comp, 'replaceWindowLocationWrapper').mockImplementation(() => {});
        const targetLink = window.location.host + '/targetLink';
        const httpStub = vi.spyOn(http, 'post').mockReturnValue(of({ targetLinkUri: targetLink, ltiIdToken: 'id-token', clientRegistrationId: 'client-id' }));

        expect(comp.isLaunching()).toBe(true);

        comp.ngOnInit();

        expect(httpStub).toHaveBeenCalledOnce();
        expect(httpStub).toHaveBeenCalledWith('/api/lti/public/lti13/auth-login', expect.anything(), expect.anything());
    });

    it('supersedes an abandoned interactive continuation when a new launch succeeds directly', () => {
        sessionStorageService.store('ltiPendingLaunch', { url: '/courses/1/exercises/2', ltiIdToken: 'old-launch', clientRegistrationId: 'old-platform' });
        vi.spyOn(http, 'post').mockReturnValue(
            of({ targetLinkUri: `${window.location.origin}/courses/3/exercises/4`, ltiIdToken: 'new-launch', clientRegistrationId: 'new-platform' }),
        );

        comp.ngOnInit();

        expect(sessionStorageService.retrieve('ltiPendingLaunch')).toBeUndefined();
        expect(sessionStorageService.retrieve('ltiIdToken')).toBe('new-launch');
        expect(sessionStorageService.retrieve('clientRegistrationId')).toBe('new-platform');
    });

    it('onInit launch fails on error', () => {
        const httpStub = simulateLtiLaunchError(http, 400);

        comp.ngOnInit();

        expect(httpStub).toHaveBeenCalledOnce();
        expect(httpStub).toHaveBeenCalledWith('/api/lti/public/lti13/auth-login', expect.anything(), expect.anything());

        expect(comp.isLaunching()).toBe(false);
    });

    it('should redirect user to login when 401 error occurs', async () => {
        vi.spyOn(comp, 'authenticateUserThenRedirect');
        vi.spyOn(comp, 'redirectUserToLoginThenTargetLink');
        const httpStub = simulateLtiLaunchError(http, 401);
        const identitySpy = vi.spyOn(accountService, 'identity').mockReturnValue(Promise.resolve(undefined));
        const authStateSpy = vi.spyOn(accountService, 'getAuthenticationState').mockReturnValue(of(undefined));

        comp.ngOnInit();
        await vi.waitFor(() => {
            expect(httpStub).toHaveBeenCalledWith('/api/lti/public/lti13/auth-login', expect.anything(), expect.anything());
        });
        await fixture.whenStable();

        expect(comp.authenticateUserThenRedirect).toHaveBeenCalled();
        expect(identitySpy).toHaveBeenCalled();
        expect(comp.redirectUserToLoginThenTargetLink).toHaveBeenCalled();
        expect(navigateSpy).toHaveBeenCalledWith(['/sign-in']);
        expect(authStateSpy).not.toHaveBeenCalled();
    });

    it('should redirect user to target link when user is already logged in', async () => {
        const replaceWindowSpy = vi.spyOn(comp, 'replaceWindowLocationWrapper').mockImplementation(() => {});
        vi.spyOn(comp, 'authenticateUserThenRedirect');
        vi.spyOn(comp, 'redirectUserToTargetLink');
        const loggedInUserUser: User = { id: 3, login: 'lti_user', firstName: 'TestUser', lastName: 'Moodle' } as User;
        const httpStub = simulateLtiLaunchError(http, 401);
        const identitySpy = vi.spyOn(accountService, 'identity').mockReturnValue(Promise.resolve(loggedInUserUser));

        comp.ngOnInit();
        await vi.waitFor(() => {
            expect(comp.authenticateUserThenRedirect).toHaveBeenCalled();
        });
        await fixture.whenStable();

        expect(identitySpy).toHaveBeenCalled();
        expect(httpStub).toHaveBeenCalled();
        expect(httpStub).toHaveBeenCalledWith('/api/lti/public/lti13/auth-login', expect.anything(), expect.anything());
        expect(replaceWindowSpy).toHaveBeenCalled();
        expect(comp.redirectUserToTargetLink).toHaveBeenCalled();
    });

    it('stops the launch when a signed-in user gets no target link with the sign-in answer', async () => {
        const replaceWindowSpy = vi.spyOn(comp, 'replaceWindowLocationWrapper').mockImplementation(() => {});
        const captureSpy = vi.spyOn(ErrorReporting, 'captureException').mockImplementation(() => '');
        vi.spyOn(comp, 'handleLtiLaunchError');
        simulateLtiLaunchError(http, 401, {}, { targetLinkUri: undefined });
        vi.spyOn(accountService, 'identity').mockReturnValue(Promise.resolve({ id: 3, login: 'lti_user' } as User));

        comp.ngOnInit();
        await vi.waitFor(() => {
            expect(comp.handleLtiLaunchError).toHaveBeenCalled();
        });

        expect(captureSpy).toHaveBeenCalledWith('No LTI targetLinkUri received for a launch that requires sign-in');
        expect(replaceWindowSpy).not.toHaveBeenCalled();
        expect(comp.isLaunching()).toBe(false);
        expect(sessionStorageService.retrieve('state')).toBeUndefined();
    });

    it.each([undefined, { id: 3, login: 'lti_user' } as User])('stops the launch when the server refuses it without a body, user: %o', async (user) => {
        vi.spyOn(accountService, 'identity').mockResolvedValue(user);

        comp.ngOnInit();
        TestBed.inject(HttpTestingController).expectOne('/api/lti/public/lti13/auth-login').flush(null, { status: 401, statusText: 'Unauthorized' });
        await fixture.whenStable();

        expect(comp.isLaunching()).toBe(false);
        expect(navigateSpy).not.toHaveBeenCalled();
    });

    it('should redirect user to target link after user logged in', async () => {
        vi.spyOn(comp, 'replaceWindowLocationWrapper').mockImplementation(() => {});
        vi.spyOn(comp, 'authenticateUserThenRedirect');
        vi.spyOn(comp, 'redirectUserToTargetLink');
        vi.spyOn(comp, 'redirectUserToLoginThenTargetLink');
        const loggedInUserUser: User = { id: 3, login: 'lti_user', firstName: 'TestUser', lastName: 'Moodle' } as User;
        const httpStub = simulateLtiLaunchError(http, 401);
        const identitySpy = vi.spyOn(accountService, 'identity').mockReturnValue(Promise.resolve(undefined));
        const authStateSpy = vi.spyOn(accountService, 'getAuthenticationState').mockReturnValue(of(loggedInUserUser));

        comp.ngOnInit();
        await vi.waitFor(() => {
            expect(comp.authenticateUserThenRedirect).toHaveBeenCalled();
        });
        await fixture.whenStable();

        expect(identitySpy).toHaveBeenCalled();
        expect(authStateSpy).not.toHaveBeenCalled();
        expect(httpStub).toHaveBeenCalled();
        expect(httpStub).toHaveBeenCalledWith('/api/lti/public/lti13/auth-login', expect.anything(), expect.anything());
        expect(navigateSpy).toHaveBeenCalled();
        expect(comp.redirectUserToLoginThenTargetLink).toHaveBeenCalled();
    });

    function simulateLtiLaunchError(http: HttpClient, status: number, headers: Record<string, unknown> = {}, error = {}) {
        return vi.spyOn(http, 'post').mockReturnValue(
            throwError(() => ({
                status,
                headers: { get: () => 'lti_user', ...headers },
                error: { targetLinkUri: `${window.location.origin}/lti/course/1`, ltiIdToken: 'launch-token', clientRegistrationId: 'moodle', ...error },
            })),
        );
    }

    it('should navigate directly if URL is "/lti/select-course"', () => {
        const setShownViaLtiSpy = vi.spyOn(comp['ltiService'], 'setShownViaLti');
        const applyThemeSpy = vi.spyOn(comp['themeService'], 'applyThemePreference');

        comp.replaceWindowLocationWrapper('/lti/select-course');

        expect(setShownViaLtiSpy).toHaveBeenCalledWith(true);
        expect(applyThemeSpy).toHaveBeenCalled();
        expect(navigateSpy).toHaveBeenCalledWith(['/lti/select-course'], {
            queryParams: {},
            replaceUrl: true,
        });
    });

    it('should parse URL, detect isMultiLaunch, and navigate with query params', () => {
        const setShownViaLtiSpy = vi.spyOn(comp['ltiService'], 'setShownViaLti');
        const setMultiLaunchSpy = vi.spyOn(comp['ltiService'], 'setMultiLaunch');
        const applyThemeSpy = vi.spyOn(comp['themeService'], 'applyThemePreference');

        const testUrl = `https://example.com/some/path?isMultiLaunch=true&foo=bar`;

        comp.replaceWindowLocationWrapper(testUrl);

        expect(setShownViaLtiSpy).toHaveBeenCalledWith(true);
        expect(setMultiLaunchSpy).toHaveBeenCalledWith(true);
        expect(applyThemeSpy).toHaveBeenCalled();
        expect(navigateSpy).toHaveBeenCalledWith(['/some/path'], {
            queryParams: { isMultiLaunch: 'true', foo: 'bar' },
            replaceUrl: true,
        });
    });

    it('should handle successful LTI launch', () => {
        vi.spyOn(comp, 'replaceWindowLocationWrapper').mockImplementation(() => {});
        const targetLink = 'https://example.com/course/1';
        vi.spyOn(http, 'post').mockReturnValue(
            of({
                targetLinkUri: targetLink,
                ltiIdToken: 'test-token',
                clientRegistrationId: 'client-123',
            }),
        );

        comp.ngOnInit();

        expect(comp.replaceWindowLocationWrapper).toHaveBeenCalledWith(targetLink);
    });

    it('should store LTI session data correctly', () => {
        const storeSpy = vi.spyOn(sessionStorageService, 'store');

        comp.storeLtiSessionData('test-lti-token', 'test-client-id');

        expect(storeSpy).toHaveBeenCalledWith('ltiIdToken', 'test-lti-token');
        expect(storeSpy).toHaveBeenCalledWith('clientRegistrationId', 'test-client-id');
    });

    it('should not store session data without ltiIdToken', () => {
        const storeSpy = vi.spyOn(sessionStorageService, 'store');

        comp.storeLtiSessionData('', 'test-client-id');

        expect(storeSpy).not.toHaveBeenCalled();
    });

    it('should not store session data without clientRegistrationId', () => {
        const storeSpy = vi.spyOn(sessionStorageService, 'store');

        comp.storeLtiSessionData('test-lti-token', '');

        expect(storeSpy).not.toHaveBeenCalled();
    });

    it('should handle LTI launch error gracefully', () => {
        const removeSpy = vi.spyOn(sessionStorageService, 'remove');

        comp.handleLtiLaunchError();

        expect(removeSpy).toHaveBeenCalledWith('state');
        expect(comp.isLaunching()).toBe(false);
    });

    it('should send request with proper parameters', () => {
        comp.sendRequest();

        const { request } = TestBed.inject(HttpTestingController).expectOne('/api/lti/public/lti13/auth-login');
        expect(request.method).toBe('POST');
        expect(request.headers.get('Content-Type')).toBe('application/x-www-form-urlencoded');
        expect(request.body).toBe('state=state&id_token=id_token');
    });

    describe('sign-in through the identity provider', () => {
        const launch = { targetLinkUri: 'https://artemis.example/courses/1/exercises/2', ltiIdToken: 'lti-id-token', clientRegistrationId: 'edx' };
        let continuation: LtiLoginContinuationService;

        const answerWithSignInRequired = () =>
            vi.spyOn(http, 'post').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401, error: { ...launch, oidcSignInHandle: 'handle' } })));

        /** Simulates a launch in a frame, whose top window is another one. */
        const launchInFrame = () => Object.defineProperty(window, 'top', { configurable: true, get: () => ({}) });

        const completedMessage = (source: unknown, origin = window.location.origin) =>
            new MessageEvent('message', { origin, source: source as Window, data: { type: LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE, handle: 'handle', launch } });

        beforeEach(() => {
            continuation = TestBed.inject(LtiLoginContinuationService);
        });

        afterEach(() => {
            Reflect.deleteProperty(window, 'top');
        });

        it('sends the browser to the identity provider at the top level', () => {
            const startOidcSignIn = vi.spyOn(continuation, 'startOidcSignIn').mockImplementation(() => {});
            const authenticate = vi.spyOn(comp, 'authenticateUserThenRedirect');
            answerWithSignInRequired();

            fixture.detectChanges();

            expect(startOidcSignIn).toHaveBeenCalledWith('handle', false);
            expect(authenticate).not.toHaveBeenCalled();
        });

        it('asks to sign in in a new window when launched in a frame', async () => {
            const startOidcSignIn = vi.spyOn(continuation, 'startOidcSignIn');
            launchInFrame();
            answerWithSignInRequired();

            fixture.detectChanges();
            // The prompt is deferred, so it renders once its button has loaded
            await fixture.whenStable();

            expect(startOidcSignIn).not.toHaveBeenCalled();
            expect(comp.oidcSignInState()).toBe('required');
            expect(fixture.nativeElement.querySelector('[data-testid="lti-oidc-sign-in-button"]')).not.toBeNull();
        });

        it('opens the sign-in window with the handle', () => {
            const open = vi.spyOn(window, 'open').mockReturnValue({} as Window);
            launchInFrame();
            answerWithSignInRequired();
            fixture.detectChanges();

            comp.openOidcSignInWindow();

            expect(open).toHaveBeenCalledWith(`${window.location.origin}/lti/oidc-sign-in?handle=handle`, '_blank');
            expect(comp.oidcSignInState()).toBe('waiting');
        });

        it('explains a blocked sign-in window', () => {
            vi.spyOn(window, 'open').mockReturnValue(null);
            launchInFrame();
            answerWithSignInRequired();
            fixture.detectChanges();

            comp.openOidcSignInWindow();

            expect(comp.oidcSignInState()).toBe('popupBlocked');
        });

        it('takes over the completed launch when the frame is signed in', async () => {
            const signInWindow = { postMessage: vi.fn() };
            vi.spyOn(window, 'open').mockReturnValue(signInWindow as unknown as Window);
            vi.spyOn(accountService, 'identity').mockResolvedValue({ id: 1, login: 'learner' } as User);
            const showLaunch = vi.spyOn(comp, 'replaceWindowLocationWrapper').mockImplementation(() => {});
            launchInFrame();
            answerWithSignInRequired();
            fixture.detectChanges();
            comp.openOidcSignInWindow();

            window.dispatchEvent(completedMessage(signInWindow));

            await vi.waitFor(() => expect(showLaunch).toHaveBeenCalledWith(launch.targetLinkUri));
            expect(signInWindow.postMessage).toHaveBeenCalledWith({ type: LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE, handle: 'handle' }, window.location.origin);
            expect(sessionStorageService.retrieve('ltiIdToken')).toBe('lti-id-token');
            expect(comp.oidcSignInState()).toBe('none');
        });

        it('leaves the content to the sign-in window when the frame is not signed in', async () => {
            const signInWindow = { postMessage: vi.fn() };
            vi.spyOn(window, 'open').mockReturnValue(signInWindow as unknown as Window);
            vi.spyOn(accountService, 'identity').mockResolvedValue(undefined);
            const showLaunch = vi.spyOn(comp, 'replaceWindowLocationWrapper').mockImplementation(() => {});
            launchInFrame();
            answerWithSignInRequired();
            fixture.detectChanges();
            comp.openOidcSignInWindow();

            window.dispatchEvent(completedMessage(signInWindow));

            await vi.waitFor(() => expect(comp.oidcSignInState()).toBe('continueInNewWindow'));
            expect(signInWindow.postMessage).not.toHaveBeenCalled();
            expect(showLaunch).not.toHaveBeenCalled();
        });

        it('ignores messages of other origins and other windows', () => {
            const signInWindow = { postMessage: vi.fn() };
            vi.spyOn(window, 'open').mockReturnValue(signInWindow as unknown as Window);
            const identity = vi.spyOn(accountService, 'identity');
            launchInFrame();
            answerWithSignInRequired();
            fixture.detectChanges();
            comp.openOidcSignInWindow();

            window.dispatchEvent(completedMessage(signInWindow, 'https://elsewhere.example'));
            window.dispatchEvent(completedMessage({ postMessage: vi.fn() }));

            expect(identity).not.toHaveBeenCalled();
            expect(comp.oidcSignInState()).toBe('waiting');
        });

        it('forgets the account that was signed in before, because the launch is meant for somebody else', () => {
            const authenticate = vi.spyOn(accountService, 'authenticate');
            launchInFrame();
            answerWithSignInRequired();

            fixture.detectChanges();

            expect(authenticate).toHaveBeenCalledWith(undefined);
        });

        it('offers the sign-in again when its window is closed before the sign-in completed', () => {
            vi.useFakeTimers();
            try {
                const signInWindow = { closed: false, postMessage: vi.fn() };
                vi.spyOn(window, 'open').mockReturnValue(signInWindow as unknown as Window);
                launchInFrame();
                answerWithSignInRequired();
                fixture.detectChanges();
                comp.openOidcSignInWindow();

                vi.advanceTimersByTime(1000);
                expect(comp.oidcSignInState()).toBe('waiting');

                signInWindow.closed = true;
                vi.advanceTimersByTime(1000);

                expect(comp.oidcSignInState()).toBe('required');
            } finally {
                vi.useRealTimers();
            }
        });

        it('stops watching the sign-in window once it completed the launch', () => {
            vi.useFakeTimers();
            try {
                const signInWindow = { closed: false, postMessage: vi.fn() };
                vi.spyOn(window, 'open').mockReturnValue(signInWindow as unknown as Window);
                vi.spyOn(accountService, 'identity').mockReturnValue(new Promise(() => {}));
                launchInFrame();
                answerWithSignInRequired();
                fixture.detectChanges();
                comp.openOidcSignInWindow();

                window.dispatchEvent(completedMessage(signInWindow));
                // The frame closes the window once it shows the content, which must not offer the sign-in again in the meantime
                signInWindow.closed = true;
                vi.advanceTimersByTime(1000);

                expect(comp.oidcSignInState()).toBe('waiting');
            } finally {
                vi.useRealTimers();
            }
        });

        it('does not open the launched content once the launch page is gone', async () => {
            const signInWindow = { postMessage: vi.fn() };
            vi.spyOn(window, 'open').mockReturnValue(signInWindow as unknown as Window);
            let resolveIdentity!: (user: User) => void;
            vi.spyOn(accountService, 'identity').mockReturnValue(new Promise<User>((resolve) => (resolveIdentity = resolve)));
            const showLaunch = vi.spyOn(comp, 'replaceWindowLocationWrapper').mockImplementation(() => {});
            launchInFrame();
            answerWithSignInRequired();
            fixture.detectChanges();
            comp.openOidcSignInWindow();
            window.dispatchEvent(completedMessage(signInWindow));

            fixture.destroy();
            resolveIdentity({ id: 1, login: 'learner' } as User);
            await Promise.resolve();
            await Promise.resolve();

            expect(showLaunch).not.toHaveBeenCalled();
            expect(signInWindow.postMessage).not.toHaveBeenCalled();
        });
    });
});

describe('Lti13ExerciseLaunchComponent with the HTTP interceptors', () => {
    const launch = { targetLinkUri: 'https://artemis.example/courses/1/exercises/2', ltiIdToken: 'lti-id-token', clientRegistrationId: 'edx' };
    let fixture: ComponentFixture<Lti13ExerciseLaunchComponent>;
    let httpTesting: HttpTestingController;
    let loginService: { logout: ReturnType<typeof vi.fn>; logoutWithServerSession: ReturnType<typeof vi.fn> };
    let eventManager: EventManager;

    beforeEach(async () => {
        loginService = { logout: vi.fn(), logoutWithServerSession: vi.fn() };
        await TestBed.configureTestingModule({
            imports: [Lti13ExerciseLaunchComponent],
            providers: [
                provideHttpClient(withInterceptorsFromDi()),
                provideHttpClientTesting(),
                { provide: HTTP_INTERCEPTORS, useClass: AuthExpiredInterceptor, multi: true },
                { provide: HTTP_INTERCEPTORS, useClass: ErrorHandlerInterceptor, multi: true },
                { provide: LoginService, useValue: loginService },
                { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ state: 'state', id_token: 'id_token' }) } } },
                // The frame still has the session of another account
                { provide: AccountService, useClass: MockAccountService },
                { provide: Router, useValue: { navigate: vi.fn(() => Promise.resolve(true)), routerState: { snapshot: { url: '/lti/launch' } } } },
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ThemeService, useClass: MockThemeService },
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(Lti13ExerciseLaunchComponent);
        httpTesting = TestBed.inject(HttpTestingController);
        eventManager = TestBed.inject(EventManager);
        Object.defineProperty(window, 'top', { configurable: true, get: () => ({}) });
    });

    afterEach(() => {
        Reflect.deleteProperty(window, 'top');
        httpTesting.verify();
    });

    const answerLaunch = (body: object) =>
        httpTesting.expectOne('/api/lti/public/lti13/auth-login').flush(body, { status: 401, statusText: 'Unauthorized', headers: { ltiSuccessLoginRequired: 'learner' } });

    it('keeps the sign-in prompt in a frame that is signed in as another account', () => {
        const broadcast = vi.spyOn(eventManager, 'broadcast');
        fixture.detectChanges();

        answerLaunch({ ...launch, oidcSignInHandle: 'handle' });

        expect(loginService.logout).not.toHaveBeenCalled();
        expect(broadcast).not.toHaveBeenCalled();
        expect(fixture.componentInstance.oidcSignInState()).toBe('required');
    });

    it('still ends the session of another account for a launch that signs in with a password', () => {
        fixture.detectChanges();

        answerLaunch(launch);

        expect(loginService.logout).toHaveBeenCalledWith(false);
    });
});
