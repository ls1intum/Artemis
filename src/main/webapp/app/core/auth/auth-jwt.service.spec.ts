import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Location } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { AuthServerProvider } from 'app/core/auth/auth-jwt.service';
import { Login } from 'app/openapi/model/login';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { firstValueFrom } from 'rxjs';

describe('AuthServerProvider', () => {
    let service: AuthServerProvider;
    let localStorageService: LocalStorageService;
    let sessionStorageService: SessionStorageService;
    let httpMock: HttpTestingController;
    let sessionStorageClearSpy: ReturnType<typeof vi.spyOn>;
    let localStorageClearSpy: ReturnType<typeof vi.spyOn>;

    const tokenKey = 'authenticationToken';
    const storedToken = 'test token with some length';
    const respPayload = { id_token: storedToken };

    const loginUrl = '/api/core/public/authenticate';
    const saml2Url = '/api/core/public/saml2';
    const logoutUrl = '/api/core/public/logout';

    beforeEach(async () => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        await TestBed.compileComponents();
        service = TestBed.inject(AuthServerProvider);
        localStorageService = TestBed.inject(LocalStorageService);
        sessionStorageService = TestBed.inject(SessionStorageService);
        httpMock = TestBed.inject(HttpTestingController);

        sessionStorageClearSpy = vi.spyOn(sessionStorageService, 'clear');
        localStorageClearSpy = vi.spyOn(localStorageService, 'clear');
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    describe('test login', () => {
        let credentials: Login;

        it('should login with credentials if they should be remembered', async () => {
            credentials = { username: 'Test user', password: 'password1234', rememberMe: true };

            const loginPromise = firstValueFrom(service.login(credentials));

            const req = httpMock.expectOne({ method: 'POST', url: loginUrl });
            expect(req.request.serializeBody()).toBe('{"username":"Test user","password":"password1234","rememberMe":true}');
            req.flush(respPayload);

            await loginPromise;
        });

        it('should login with credentials if they should not be remembered', async () => {
            credentials = { username: 'Test user', password: 'password1234', rememberMe: false };

            const loginPromise = firstValueFrom(service.login(credentials));

            const req = httpMock.expectOne({ method: 'POST', url: loginUrl });
            expect(req.request.serializeBody()).toBe('{"username":"Test user","password":"password1234","rememberMe":false}');
            req.flush(respPayload);

            await loginPromise;
        });

        it('should pass on the whole answer of a refused login', async () => {
            const loginPromise = firstValueFrom(service.login({ username: 'Test user', password: 'wrong-password', rememberMe: false }));

            httpMock.expectOne(loginUrl).flush(null, { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '30' } });

            const error = await loginPromise.catch((refusal: HttpErrorResponse) => refusal);
            expect(error).toBeInstanceOf(HttpErrorResponse);
            expect(error).toMatchObject({ status: 429, error: null });
            expect((error as HttpErrorResponse).headers.get('Retry-After')).toBe('30');
        });
    });

    it('should logout', async () => {
        const logoutPromise = firstValueFrom(service.logout());

        const req = httpMock.expectOne({ method: 'POST', url: logoutUrl });
        expect(req.request.body).toBeNull();
        req.flush(respPayload);

        await logoutPromise;
    });

    describe('test login with SAML2', () => {
        it.each([true, false])('should send as plain text whether the login should be remembered: %s', async (rememberMe) => {
            const loginPromise = firstValueFrom(service.loginSAML2(rememberMe));

            const req = httpMock.expectOne({ method: 'POST', url: saml2Url });
            // the server reads the body as it is, and only the bare word true remembers the user
            expect(req.request.serializeBody()).toBe(String(rememberMe));
            expect(req.request.headers.get('Content-Type') ?? req.request.detectContentTypeHeader()).toBe('text/plain');
            req.flush(null);

            await loginPromise;
        });

        it('should pass on the reason of a refused SAML2 login', async () => {
            const loginPromise = firstValueFrom(service.loginSAML2(false));

            httpMock.expectOne(saml2Url).flush(null, { status: 403, statusText: 'Forbidden', headers: { 'X-artemisApp-error': 'home.errors.internalAccount' } });

            const error = await loginPromise.catch((refusal: HttpErrorResponse) => refusal);
            expect(error).toBeInstanceOf(HttpErrorResponse);
            expect((error as HttpErrorResponse).status).toBe(403);
            expect((error as HttpErrorResponse).headers.get('X-artemisApp-error')).toBe('home.errors.internalAccount');
        });
    });

    describe('test login with OIDC', () => {
        afterEach(() => {
            window.location.hash = '';
        });

        it('should redirect browser to OIDC authorization endpoint', async () => {
            // jsdom cannot open another page, but it follows a link within the page
            vi.spyOn(TestBed.inject(Location), 'prepareExternalUrl').mockImplementation((url) => `/#${url}`);

            const loginPromise = firstValueFrom(service.loginOIDC(true));

            expect(window.location.href).toBe(`${window.location.origin}/#/oauth2/authorization/oidc?rememberMe=true`);

            const resp = await loginPromise;
            expect(resp).toEqual({});
        });
    });

    it('should clear caches', async () => {
        localStorageService.store(tokenKey, storedToken);
        sessionStorageService.store(tokenKey, storedToken);

        const resp = await firstValueFrom(service.clearCaches());

        expect(resp).toBeUndefined();
        expect(sessionStorageClearSpy).toHaveBeenCalledOnce();
        expect(sessionStorageClearSpy).toHaveBeenCalledWith();
        expect(localStorageClearSpy).toHaveBeenCalledOnce();
        expect(localStorageClearSpy).toHaveBeenCalledWith();
    });
});
