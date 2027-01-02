import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { Location } from '@angular/common';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { User } from 'app/account/user/user.model';
import { AccountService } from 'app/core/auth/account.service';
import { LoginService } from 'app/core/login/login.service';
import { SignInService } from 'app/core/login/sign-in.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';

describe('SignInService', () => {
    const loginUrl = '/api/core/public/authenticate';
    const saml2Url = '/api/core/public/saml2';
    const credentials = { username: 'Test user', password: 'password1234', rememberMe: true };

    let signInService: SignInService;
    let loginService: LoginService;
    let accountService: AccountService;
    let httpMock: HttpTestingController;
    let logoutSpy: ReturnType<typeof vi.spyOn>;
    let preserveSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                { provide: AccountService, useClass: MockAccountService },
                { provide: Router, useClass: MockRouter },
                MockProvider(AlertService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        signInService = TestBed.inject(SignInService);
        loginService = TestBed.inject(LoginService);
        accountService = TestBed.inject(AccountService);
        httpMock = TestBed.inject(HttpTestingController);
        logoutSpy = vi.spyOn(loginService, 'logout');
        preserveSpy = vi.spyOn(TestBed.inject(LtiLoginContinuationService), 'preserveForLoginRetry');
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
        window.location.hash = '';
    });

    /** Keeps the user from being loaded until the returned function is called. */
    function delayIdentity(): { identitySpy: ReturnType<typeof vi.spyOn>; finish: () => void } {
        let finish = () => {};
        const identitySpy = vi.spyOn(accountService, 'identity').mockReturnValue(new Promise((resolve) => (finish = () => resolve({ id: 1 } as User))));
        return { identitySpy, finish: () => finish() };
    }

    /** A refused sign-in ends the local session inside the step that keeps a pending LTI launch, and does not count as a forceful logout. */
    function expectLocalLogoutThatIsNotForceful(): void {
        expect(preserveSpy).toHaveBeenCalledOnce();
        expect(logoutSpy).toHaveBeenCalledExactlyOnceWith(false);
        expect(loginService.lastLogoutWasForceful()).toBe(false);
    }

    describe('login', () => {
        it.each([true, false])('should send the credentials with rememberMe=%s and finish once the user is loaded', async (rememberMe) => {
            const { identitySpy, finish } = delayIdentity();
            const signedIn = vi.fn();

            const login = signInService.login({ username: 'Test user', password: 'password1234', rememberMe }).then(signedIn);

            const req = httpMock.expectOne({ method: 'POST', url: loginUrl });
            expect(req.request.serializeBody()).toBe(`{"username":"Test user","password":"password1234","rememberMe":${rememberMe}}`);
            req.flush({});
            await Promise.resolve();
            expect(identitySpy).toHaveBeenCalledExactlyOnceWith(true);
            expect(signedIn).not.toHaveBeenCalled();

            finish();
            await login;
            expect(signedIn).toHaveBeenCalledOnce();
        });

        it('should end the local session and pass on the whole answer of a refused login', async () => {
            const login = signInService.login(credentials);

            httpMock.expectOne(loginUrl).flush(null, { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '30' } });

            const error = await login.catch((refusal: HttpErrorResponse) => refusal);
            expect(error).toBeInstanceOf(HttpErrorResponse);
            expect(error).toMatchObject({ status: 429, error: null });
            expect((error as HttpErrorResponse).headers.get('Retry-After')).toBe('30');
            expectLocalLogoutThatIsNotForceful();
        });
    });

    describe('loginSAML2', () => {
        it.each([true, false])('should send as plain text whether the login should be remembered: %s', async (rememberMe) => {
            const { identitySpy, finish } = delayIdentity();
            const signedIn = vi.fn();

            const login = signInService.loginSAML2(rememberMe).then(signedIn);

            const req = httpMock.expectOne({ method: 'POST', url: saml2Url });
            // the server reads the body as it is, and only the bare word true remembers the user
            expect(req.request.serializeBody()).toBe(String(rememberMe));
            expect(req.request.headers.get('Content-Type') ?? req.request.detectContentTypeHeader()).toBe('text/plain');
            req.flush(null);
            await Promise.resolve();
            expect(identitySpy).toHaveBeenCalledExactlyOnceWith(true);
            expect(signedIn).not.toHaveBeenCalled();

            finish();
            await login;
            expect(signedIn).toHaveBeenCalledOnce();
        });

        it('should end the local session and pass on the reason of a refused SAML2 login', async () => {
            const login = signInService.loginSAML2(false);

            httpMock.expectOne(saml2Url).flush(null, { status: 403, statusText: 'Forbidden', headers: { 'X-artemisApp-error': 'home.errors.internalAccount' } });

            const error = await login.catch((refusal: HttpErrorResponse) => refusal);
            expect(error).toBeInstanceOf(HttpErrorResponse);
            expect((error as HttpErrorResponse).status).toBe(403);
            expect((error as HttpErrorResponse).headers.get('X-artemisApp-error')).toBe('home.errors.internalAccount');
            expectLocalLogoutThatIsNotForceful();
        });
    });

    describe('loginOIDC', () => {
        it.each([true, false])('should open the OIDC authorization endpoint with rememberMe=%s', async (rememberMe) => {
            // jsdom cannot open another page, but it follows a link within the page
            vi.spyOn(TestBed.inject(Location), 'prepareExternalUrl').mockImplementation((url) => `/#${url}`);

            await signInService.loginOIDC(rememberMe);

            expect(window.location.href).toBe(`${window.location.origin}/#/oauth2/authorization/oidc?rememberMe=${rememberMe}`);
        });

        it('should reject and reset the forceful flag if the redirect fails', async () => {
            loginService.logoutWasForceful = true;
            vi.spyOn(TestBed.inject(Location), 'prepareExternalUrl').mockImplementation(() => {
                throw new Error('OIDC handshake protocol failed');
            });

            await expect(signInService.loginOIDC(true)).rejects.toThrow('OIDC handshake protocol failed');
            expect(loginService.lastLogoutWasForceful()).toBe(false);
            expect(logoutSpy).not.toHaveBeenCalled();
        });
    });
});
