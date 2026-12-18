import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockAuthServerProviderService } from 'test/helpers/mocks/service/mock-auth-server-provider.service';
import { AccountService } from 'app/core/auth/account.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { AuthServerProvider, Credentials } from 'app/core/auth/auth-jwt.service';
import { LOGOUT_ANSWER_WAIT_MS, LoginService, SignInCancelledError, SignOutPendingError } from 'app/core/login/login.service';
import { TestBed } from '@angular/core/testing';
import { AlertService } from 'app/foundation/service/alert.service';
import { Router } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { Subject, of, throwError } from 'rxjs';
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
        authServerProviderLogoutStub.mockReturnValue(of({}));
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

    describe('lastLogout', () => {
        /**
         * An account signs in again after the session before it ended. Which way it signed in does not matter: with a passkey, for instance, this service
         * is not called at all, and only the identity of the account tells it that a session started.
         */
        function signInAgain(login = 'testuser'): void {
            accountService.userIdentity.set({ id: 1, login } as any);
        }

        /** What ending a session does to the identity of the account; the account service of these specs keeps it, the real one clears it. */
        function noAccountSignedIn(): void {
            accountService.userIdentity.set(undefined);
        }

        it('should be undefined before any logout', () => {
            expect(loginService.lastLogout()).toBeUndefined();
        });

        it('should report every logout with whether it was forceful, once the caches are cleared', () => {
            const reportedWhenClearing: unknown[] = [];
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            authServerProviderLogoutStub.mockReturnValue(of({}));
            authServerProviderClearStub.mockImplementation(() => {
                reportedWhenClearing.push(loginService.lastLogout());
                return of(undefined);
            });

            loginService.logout(false);
            const forceful = loginService.lastLogout();
            loginService.logout(true);
            const initiatedByUser = loginService.lastLogout();
            loginService.logout(true);

            expect(forceful).toEqual({ forceful: true });
            expect(initiatedByUser).toEqual({ forceful: false });
            // Two logouts of the same kind are two changes of the signal.
            expect(loginService.lastLogout()).toEqual({ forceful: false });
            expect(loginService.lastLogout()).not.toBe(initiatedByUser);
            expect(reportedWhenClearing).toEqual([undefined, forceful, initiatedByUser]);
        });

        it('should report a logout the user asked for as such although a forced one happens while it waits for the server', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const serverLogout = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(serverLogout);

            loginService.logout(true);
            // Another request is answered with 401 meanwhile, so the interceptor signs the user out.
            loginService.logout(false);
            const duringTheOwnLogout = loginService.lastLogout();
            serverLogout.complete();

            expect(duringTheOwnLogout).toEqual({ forceful: false });
            expect(loginService.lastLogout()).toEqual({ forceful: false });
            // The forced logout that follows a finished one is reported as forced again.
            loginService.logout(false);
            expect(loginService.lastLogout()).toEqual({ forceful: true });
        });

        it('should report a forced logout as forced while another forced one waits for the server', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const serverLogout = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(serverLogout);

            loginService.logoutWithServerSession('/courses');
            loginService.logout(false);

            // The forced sign-out reports itself as forced right away, and not only once the answer to the one before it arrives.
            expect(loginService.lastLogout()).toEqual({ forceful: true });
            serverLogout.complete();
            expect(loginService.lastLogout()).toEqual({ forceful: true });
        });

        it('should leave a new session alone when the answer to a sign-out of the session before arrives', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const beforeTheSignIn = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(beforeTheSignIn);

            loginService.logout(true);
            loginService.logout(false);
            noAccountSignedIn();
            signInAgain();
            authenticateStub.mockClear();
            navigateByUrlStub.mockClear();
            authServerProviderClearStub.mockClear();
            const reportedBefore = loginService.lastLogout();

            beforeTheSignIn.complete();

            // The new session is neither signed out nor reported as ended.
            expect(authenticateStub).not.toHaveBeenCalled();
            expect(navigateByUrlStub).not.toHaveBeenCalled();
            expect(authServerProviderClearStub).not.toHaveBeenCalled();
            expect(loginService.lastLogout()).toBe(reportedBefore);
            // A forced sign-out of the new session is reported as forced, because that session asked for nothing.
            loginService.logout(false);
            expect(loginService.lastLogout()).toEqual({ forceful: true });
        });

        it('should keep the previous url of a new session when the answer to a sign-out of the session before arrives', () => {
            const sessionStorageService = TestBed.inject(SessionStorageService);
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const beforeTheSignIn = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(beforeTheSignIn);

            loginService.logoutWithServerSession('/courses');
            // Another request learns that the session ended before the server answers the first sign-out, and an account signs in again.
            loginService.logout(false);
            noAccountSignedIn();
            signInAgain();
            sessionStorageService.store('previousUrl', '/lectures');
            beforeTheSignIn.complete();

            expect(sessionStorageService.retrieve<string>('previousUrl')).toBe('/lectures');
        });

        it('should report a logout the new session asked for as such although a logout of the session before arrives meanwhile', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const beforeTheSignIn = new Subject<object>();
            const ofTheNewSession = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(beforeTheSignIn);

            loginService.logout(true);
            // A forced sign-out ends that session before the server answers it, and an account signs in again and asks to leave as well.
            loginService.logout(false);
            noAccountSignedIn();
            signInAgain();
            authServerProviderLogoutStub.mockReturnValue(ofTheNewSession);
            loginService.logout(true);
            // The answer of the sign-out from before the sign-in arrives while the new session waits for its own.
            beforeTheSignIn.complete();
            loginService.logout(false);
            const forcedWhileTheNewOneWaits = loginService.lastLogout();
            noAccountSignedIn();
            ofTheNewSession.complete();

            expect(forcedWhileTheNewOneWaits).toEqual({ forceful: false });
            expect(loginService.lastLogout()).toEqual({ forceful: false });
            loginService.logout(false);
            expect(loginService.lastLogout()).toEqual({ forceful: true });
        });

        it('should start a new session whichever way an account signs in, e.g. with a passkey', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const beforeTheSignIn = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(beforeTheSignIn);

            loginService.logout(true);
            loginService.logout(false);
            noAccountSignedIn();
            // A passkey signs the account in without this service: only the identity of the account says that a session started, and it says so at once.
            signInAgain('instructor2');
            loginService.logout(false);
            const ofTheNewSession = loginService.lastLogout();
            authenticateStub.mockClear();
            beforeTheSignIn.complete();

            expect(ofTheNewSession).toEqual({ forceful: true });
            expect(authenticateStub).not.toHaveBeenCalled();
        });

        it('should sign in only after the answer to a sign-out from before, which ends the session it was asked to end', async () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const beforeTheSignIn = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(beforeTheSignIn);
            const loginStub = vi.spyOn(authServerProvider, 'login').mockReturnValue(of({}));
            vi.spyOn(accountService, 'identity').mockImplementation(async () => {
                signInAgain();
                return undefined;
            });
            signInAgain();

            // The account asks to leave and signs in again before the server answers that.
            loginService.logout(true);
            const signIn = loginService.login(new Credentials('testuser', 'password', true));
            await Promise.resolve();

            // The answer expires the authentication cookie, so the sign-in waits for it instead of setting a cookie that the answer would expire.
            expect(loginStub).not.toHaveBeenCalled();
            beforeTheSignIn.complete();
            await signIn;

            // The sign-out ended the session it was asked to end, then the account signed in to a new one, which a forced sign-out ends as forced.
            expect(loginStub).toHaveBeenCalledOnce();
            expect(authenticateStub).toHaveBeenCalledWith(undefined);
            expect(authenticateStub.mock.invocationCallOrder[0]).toBeLessThan(loginStub.mock.invocationCallOrder[0]);
            loginService.logout(false);
            expect(loginService.lastLogout()).toEqual({ forceful: true });
        });

        it('should wait for every sign-out that waits for the server before signing in, and send only the sign-in chosen last', async () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const first = new Subject<object>();
            const second = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValueOnce(first).mockReturnValueOnce(second);
            const samlStub = vi.spyOn(authServerProvider, 'loginSAML2').mockReturnValue(of({}));
            authServerProvider.loginOIDC ??= () => of({});
            const oidcStub = vi.spyOn(authServerProvider, 'loginOIDC').mockReturnValue(of({}));
            vi.spyOn(accountService, 'identity').mockResolvedValue(undefined);
            signInAgain();

            loginService.logout(true);
            loginService.logoutWithServerSession('/courses');
            const saml = loginService.loginSAML2(true);
            // The user chose OIDC after SAML2 while both waited, so the SAML2 sign-in is not sent.
            const samlCancelled = expect(saml).rejects.toBeInstanceOf(SignInCancelledError);
            const oidc = loginService.loginOIDC(true);
            first.complete();
            // Everything the first answer set off runs before the next task, so a sign-in that waited only for that answer would have been sent by then.
            await new Promise<void>((resolve) => setTimeout(resolve, 0));
            expect(samlStub).not.toHaveBeenCalled();
            expect(oidcStub).not.toHaveBeenCalled();

            second.complete();
            await oidc;
            expect(oidcStub).toHaveBeenCalledOnce();
            await samlCancelled;
            expect(samlStub).not.toHaveBeenCalled();
        });

        it('should wait also for a sign-out that starts while a sign-in waits, and give up after the wait of the first one', async () => {
            vi.useFakeTimers();
            try {
                navigateByUrlStub.mockReturnValue(Promise.resolve(true));
                const first = new Subject<object>();
                const second = new Subject<object>();
                authServerProviderLogoutStub.mockReturnValueOnce(first).mockReturnValueOnce(second);
                const loginStub = vi.spyOn(authServerProvider, 'login').mockReturnValue(of({}));
                vi.spyOn(accountService, 'identity').mockResolvedValue(undefined);
                signInAgain();

                loginService.logout(true);
                const signIn = loginService.login(new Credentials('testuser', 'password', true));
                const refused = expect(signIn).rejects.toBeInstanceOf(SignOutPendingError);
                await vi.advanceTimersByTimeAsync(LOGOUT_ANSWER_WAIT_MS / 2);
                // Another sign-out starts while the sign-in waits; its answer would expire the cookie of the sign-in as well.
                loginService.logoutWithServerSession('/courses');
                first.complete();
                await vi.advanceTimersByTimeAsync(0);
                expect(loginStub).not.toHaveBeenCalled();

                // The sign-in waits no longer than it would have for the first sign-out alone.
                await vi.advanceTimersByTimeAsync(LOGOUT_ANSWER_WAIT_MS / 2);
                await refused;
                expect(loginStub).not.toHaveBeenCalled();
            } finally {
                vi.useRealTimers();
            }
        });

        it('should sign in once a sign-out that started while it waited has its answer as well', async () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const first = new Subject<object>();
            const second = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValueOnce(first).mockReturnValueOnce(second);
            const loginStub = vi.spyOn(authServerProvider, 'login').mockReturnValue(of({}));
            vi.spyOn(accountService, 'identity').mockResolvedValue(undefined);
            signInAgain();

            loginService.logout(true);
            const signIn = loginService.login(new Credentials('testuser', 'password', true));
            await Promise.resolve();
            loginService.logoutWithServerSession('/courses');
            first.complete();
            await new Promise<void>((resolve) => setTimeout(resolve, 0));
            expect(loginStub).not.toHaveBeenCalled();

            second.complete();
            await signIn;
            expect(loginStub).toHaveBeenCalledOnce();
        });

        it('should not send a waiting sign-in once a passkey sign-in takes its place', async () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const answer = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(answer);
            authServerProvider.loginOIDC ??= () => of({});
            const oidcStub = vi.spyOn(authServerProvider, 'loginOIDC').mockReturnValue(of({}));
            signInAgain();

            loginService.logout(true);
            const oidc = loginService.loginOIDC(true);
            const oidcCancelled = expect(oidc).rejects.toBeInstanceOf(SignInCancelledError);
            // The user chooses a passkey while OIDC waits for the sign-out.
            const passkey = loginService.readyToSignIn();
            answer.complete();

            await passkey;
            await oidcCancelled;
            expect(oidcStub).not.toHaveBeenCalled();
        });

        it('should say that a sign-out is requested before the server answers it, and only for one the account asked for', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            authServerProviderLogoutStub.mockReturnValue(new Subject<object>());
            signInAgain();

            loginService.logout(false);
            expect(loginService.signOutRequested()).toBeUndefined();

            signInAgain();
            loginService.logout(true);
            const first = loginService.signOutRequested();
            expect(first).toBeDefined();
            // The server has not answered yet.
            expect(loginService.lastLogout()).toEqual({ forceful: true });

            loginService.logout(true);
            expect(loginService.signOutRequested()).not.toBe(first);
        });

        it('should not send a sign-in that waited for a sign-out once the page that started it was left', async () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const answer = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(answer);
            const loginStub = vi.spyOn(authServerProvider, 'login').mockReturnValue(of({}));
            const samlStub = vi.spyOn(authServerProvider, 'loginSAML2').mockReturnValue(of({}));
            authServerProvider.loginOIDC ??= () => of({});
            const oidcStub = vi.spyOn(authServerProvider, 'loginOIDC').mockReturnValue(of({}));
            signInAgain();

            loginService.logout(true);
            const page = new AbortController();
            const signIns = [
                loginService.login(new Credentials('testuser', 'password', true), page.signal),
                loginService.loginSAML2(true, page.signal),
                loginService.loginOIDC(true, page.signal),
            ];
            page.abort();
            answer.complete();

            for (const signIn of signIns) {
                await expect(signIn).rejects.toBeInstanceOf(SignInCancelledError);
            }
            expect(loginStub).not.toHaveBeenCalled();
            expect(samlStub).not.toHaveBeenCalled();
            expect(oidcStub).not.toHaveBeenCalled();
        });

        it('should send a sign-in at once when no sign-out waits, whatever happens to its page afterwards', async () => {
            const loginStub = vi.spyOn(authServerProvider, 'login').mockReturnValue(of({}));
            vi.spyOn(accountService, 'identity').mockResolvedValue(undefined);
            const page = new AbortController();

            const signIn = loginService.login(new Credentials('testuser', 'password', true), page.signal);
            page.abort();

            await signIn;
            expect(loginStub).toHaveBeenCalledOnce();
        });

        it('should not send a sign-in, and say why, once the server took too long to answer a sign-out', async () => {
            vi.useFakeTimers();
            try {
                navigateByUrlStub.mockReturnValue(Promise.resolve(true));
                authServerProviderLogoutStub.mockReturnValue(new Subject<object>());
                const loginStub = vi.spyOn(authServerProvider, 'login').mockReturnValue(of({}));
                vi.spyOn(accountService, 'identity').mockResolvedValue(undefined);
                signInAgain();

                loginService.logout(true);
                const signIn = loginService.login(new Credentials('testuser', 'password', true));
                // Sent now, the late answer could still expire the cookie of the new session; signing in again later works.
                const refused = expect(signIn).rejects.toBeInstanceOf(SignOutPendingError);
                await vi.advanceTimersByTimeAsync(LOGOUT_ANSWER_WAIT_MS - 1);
                expect(loginStub).not.toHaveBeenCalled();

                await vi.advanceTimersByTimeAsync(1);
                await refused;
                expect(loginStub).not.toHaveBeenCalled();
            } finally {
                vi.useRealTimers();
            }
        });

        it('should sign in at once when no sign-out waits for the server', async () => {
            const loginStub = vi.spyOn(authServerProvider, 'login').mockReturnValue(of({}));
            vi.spyOn(accountService, 'identity').mockResolvedValue(undefined);

            const signIn = loginService.login(new Credentials('testuser', 'password', true));
            await Promise.resolve();

            expect(loginStub).toHaveBeenCalledOnce();
            await signIn;
        });

        it('should start a new session when another account is signed in before the sign-out from before has finished', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const beforeTheSignIn = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(beforeTheSignIn);
            signInAgain('instructor1');

            loginService.logout(true);
            // Another account is signed in, e.g. with a passkey, which does not go through this service.
            signInAgain('instructor2');
            authenticateStub.mockClear();
            beforeTheSignIn.complete();

            expect(authenticateStub).not.toHaveBeenCalled();
            loginService.logout(false);
            expect(loginService.lastLogout()).toEqual({ forceful: true });
        });

        it('should start a new session when the same account signs in without this service, e.g. with a passkey', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const beforeTheSignIn = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(beforeTheSignIn);
            signInAgain();

            loginService.logout(true);
            // A passkey signs the same account in and says so; only the identity of the account would not tell this service of it.
            loginService.signedIn();
            signInAgain();
            authenticateStub.mockClear();
            beforeTheSignIn.complete();

            expect(authenticateStub).not.toHaveBeenCalled();
            loginService.logout(false);
            expect(loginService.lastLogout()).toEqual({ forceful: true });
        });

        it('should keep the session while the client only reads the identity of the account again', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const ownLogout = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(ownLogout);
            signInAgain();

            loginService.logout(true);
            // The client reads the identity again, which clears it and sets it anew, while the sign-out waits for the server.
            accountService.userIdentity.set(undefined);
            signInAgain();
            ownLogout.complete();

            // The sign-out still ends the session it was asked to end.
            expect(authenticateStub).toHaveBeenCalledWith(undefined);
            expect(loginService.lastLogout()).toEqual({ forceful: false });
        });

        it('should end the session of a sign-out whose answer arrives while the client reads no account', () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            const ownLogout = new Subject<object>();
            authServerProviderLogoutStub.mockReturnValue(ownLogout);
            signInAgain();

            loginService.logout(true);
            // The client is reading the identity again, so it has no account when the answer to the sign-out arrives.
            accountService.userIdentity.set(undefined);
            ownLogout.complete();

            // The session the sign-out was asked to end is ended, and not taken for another one that began meanwhile.
            expect(authenticateStub).toHaveBeenCalledWith(undefined);
            expect(loginService.lastLogout()).toEqual({ forceful: false });
            // The account that is read afterwards is in the session the sign-out ended, so a sign-out of its own is its own again.
            signInAgain();
            authServerProviderLogoutStub.mockReturnValue(of({}));
            loginService.logout(true);
            expect(loginService.lastLogout()).toEqual({ forceful: false });
        });

        it('should report the logout after a failed login as forceful, although the forceful flag is reset afterwards', async () => {
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));
            vi.spyOn(authServerProvider, 'login').mockReturnValue(throwError(() => new Error('bad credentials')));

            await expect(loginService.login(new Credentials('testuser', 'wrong', true))).rejects.toBeDefined();

            expect(loginService.lastLogout()).toEqual({ forceful: true });
            expect(loginService.lastLogoutWasForceful()).toBe(false);
        });
    });

    describe('test login', () => {
        it('should login successfully with valid credentials', async () => {
            const credentials = new Credentials('testuser', 'password', true);
            const loginSpy = vi.spyOn(authServerProvider, 'login').mockReturnValue(of({}));
            const identitySpy = vi.spyOn(accountService, 'identity').mockResolvedValue({ id: 1 } as any);

            await loginService.login(credentials);

            expect(loginSpy).toHaveBeenCalledWith(credentials);
            expect(identitySpy).toHaveBeenCalledWith(true);
        });

        it('should reject and logout on login error', async () => {
            const credentials = new Credentials('testuser', 'wrongpassword', false);
            const loginError = new Error('Invalid credentials');
            vi.spyOn(authServerProvider, 'login').mockReturnValue(throwError(() => loginError));
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));

            await expect(loginService.login(credentials)).rejects.toThrow('Invalid credentials');

            // Verify logout was called (forceful = false)
            expect(loginService.lastLogoutWasForceful()).toBe(false);
            expect(authServerProviderClearStub).toHaveBeenCalled();
        });
    });

    describe('test loginSAML2', () => {
        it('should login via SAML2 successfully with rememberMe true', async () => {
            const loginSpy = vi.spyOn(authServerProvider, 'loginSAML2').mockReturnValue(of({}));
            const identitySpy = vi.spyOn(accountService, 'identity').mockResolvedValue({ id: 1 } as any);

            await loginService.loginSAML2(true);

            expect(loginSpy).toHaveBeenCalledWith(true);
            expect(identitySpy).toHaveBeenCalledWith(true);
        });

        it('should login via SAML2 successfully with rememberMe false', async () => {
            const loginSpy = vi.spyOn(authServerProvider, 'loginSAML2').mockReturnValue(of({}));
            const identitySpy = vi.spyOn(accountService, 'identity').mockResolvedValue({ id: 1 } as any);

            await loginService.loginSAML2(false);

            expect(loginSpy).toHaveBeenCalledWith(false);
            expect(identitySpy).toHaveBeenCalledWith(true);
        });

        it('should reject and logout on SAML2 login error', async () => {
            const loginError = new Error('SAML2 authentication failed');
            vi.spyOn(authServerProvider, 'loginSAML2').mockReturnValue(throwError(() => loginError));
            navigateByUrlStub.mockReturnValue(Promise.resolve(true));

            await expect(loginService.loginSAML2(true)).rejects.toThrow('SAML2 authentication failed');

            // Verify logout was called (forceful = false)
            expect(authenticateStub).toHaveBeenCalledWith(undefined);
        });
    });

    describe('test loginOIDC', () => {
        beforeEach(() => {
            if (!authServerProvider.loginOIDC) {
                authServerProvider.loginOIDC = () => of({});
            }
        });
        it('should login via OIDC successfully and resolve identity profile', async () => {
            const loginSpy = vi.spyOn(authServerProvider, 'loginOIDC').mockReturnValue(of({}));

            await loginService.loginOIDC(true);
            // Verify that loginService firtly calls AuthServerProvider
            expect(loginSpy).toHaveBeenCalledWith(true);
        });

        it('should reject and reset forceful flag on OIDC login error', async () => {
            const loginError = new Error('OIDC handshake protocol failed');
            vi.spyOn(authServerProvider, 'loginOIDC').mockImplementation(() => {
                throw loginError;
            });

            await expect(loginService.loginOIDC(true)).rejects.toThrow('OIDC handshake protocol failed');
            expect(loginService.lastLogoutWasForceful()).toBe(false);
        });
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
