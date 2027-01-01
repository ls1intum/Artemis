import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockAuthServerProviderService } from 'test/helpers/mocks/service/mock-auth-server-provider.service';
import { AccountService } from 'app/core/auth/account.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { AuthServerProvider } from 'app/core/auth/auth-jwt.service';
import { LoginService } from 'app/core/login/login.service';
import { TestBed } from '@angular/core/testing';
import { AlertService } from 'app/foundation/service/alert.service';
import { Router } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { of, throwError } from 'rxjs';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';

describe('LoginService', () => {
    let accountService: AccountService;
    let authServerProvider: AuthServerProvider;
    let router: Router;
    let alertService: AlertService;
    let loginService: LoginService;

    let authenticateStub: ReturnType<typeof vi.spyOn>;
    let authServerProviderLogoutStub: ReturnType<typeof vi.spyOn>;
    let authServerProviderClearStub: ReturnType<typeof vi.spyOn>;
    let alertServiceClearStub: ReturnType<typeof vi.spyOn>;
    let navigateByUrlStub: ReturnType<typeof vi.spyOn>;

    beforeEach(async () => {
        TestBed.configureTestingModule({
            providers: [
                { provide: AccountService, useClass: MockAccountService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                { provide: AuthServerProvider, useClass: MockAuthServerProviderService },
                { provide: Router, useClass: MockRouter },
                MockProvider(AlertService),
            ],
        });
        await TestBed.compileComponents();

        accountService = TestBed.inject(AccountService);
        authServerProvider = TestBed.inject(AuthServerProvider);
        router = TestBed.inject(Router);
        alertService = TestBed.inject(AlertService);
        loginService = TestBed.inject(LoginService);

        authenticateStub = vi.spyOn(accountService, 'authenticate');
        authServerProviderLogoutStub = vi.spyOn(authServerProvider, 'logout');
        authServerProviderClearStub = vi.spyOn(authServerProvider, 'clearCaches');
        alertServiceClearStub = vi.spyOn(alertService, 'closeAll');
        navigateByUrlStub = vi.spyOn(router, 'navigateByUrl');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should properly log out when every action is successful', () => {
        navigateByUrlStub.mockReturnValue(Promise.resolve(true));
        loginService.logout(true);

        commonExpects();
        expect(authServerProviderLogoutStub).toHaveBeenCalledOnce();
    });

    it('should logout properly and not call server logout on forceful logout', () => {
        navigateByUrlStub.mockReturnValue(Promise.resolve(true));
        loginService.logout(false);

        commonExpects();
        expect(authServerProviderLogoutStub).not.toHaveBeenCalled();
    });

    it('should call the server logout and still count as forceful when the session is outdated', () => {
        navigateByUrlStub.mockReturnValue(Promise.resolve(true));
        loginService.logoutWithServerSession('/courses');

        commonExpects();
        expect(authServerProviderLogoutStub).toHaveBeenCalledOnce();
        expect(loginService.lastLogoutWasForceful()).toBe(true);
    });

    it('should keep the previous url after the server logout cleared the session storage', () => {
        const sessionStorageService = TestBed.inject(SessionStorageService);
        navigateByUrlStub.mockReturnValue(Promise.resolve(true));
        authServerProviderLogoutStub.mockReturnValue(of(undefined));
        authServerProviderClearStub.mockImplementation(() => {
            sessionStorageService.clear();
            return of(undefined);
        });

        loginService.logoutWithServerSession('/user-settings/ssh/add');

        expect(sessionStorageService.retrieve<string>('previousUrl')).toBe('/user-settings/ssh/add');
    });

    it('should still end the local session and keep the previous url when the server logout fails', () => {
        const sessionStorageService = TestBed.inject(SessionStorageService);
        navigateByUrlStub.mockReturnValue(Promise.resolve(true));
        authServerProviderLogoutStub.mockReturnValue(throwError(() => new Error('network down')));
        authServerProviderClearStub.mockImplementation(() => {
            sessionStorageService.clear();
            return of(undefined);
        });

        loginService.logoutWithServerSession('/courses');

        commonExpects();
        expect(loginService.lastLogoutWasForceful()).toBe(true);
        expect(sessionStorageService.retrieve<string>('previousUrl')).toBe('/courses');
    });

    describe('test lastLogoutWasForceful', () => {
        it('should return true when logout was forceful', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            loginService.logout(false); // wasInitiatedByUser = false means forceful logout

            expect(loginService.lastLogoutWasForceful()).toBe(true);
        });

        it('should return false when logout was initiated by user', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            loginService.logout(true); // wasInitiatedByUser = true means voluntary logout

            expect(loginService.lastLogoutWasForceful()).toBe(false);
        });

        it('should return false initially', () => {
            expect(loginService.lastLogoutWasForceful()).toBe(false);
        });
    });

    function commonExpects() {
        expect(authenticateStub).toHaveBeenCalledOnce();
        expect(authenticateStub).toHaveBeenCalledWith(undefined);
        expect(alertServiceClearStub).toHaveBeenCalledOnce();
        expect(alertServiceClearStub).toHaveBeenCalledWith();
        expect(navigateByUrlStub).toHaveBeenCalledOnce();
        expect(navigateByUrlStub).toHaveBeenCalledWith('/sign-in');
        expect(authServerProviderClearStub).toHaveBeenCalledOnce();
    }
});
