import { Service, inject, signal } from '@angular/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { Router } from '@angular/router';
import { Observable } from 'rxjs';
import { finalize } from 'rxjs/operators';

import { AuthServerProvider, Credentials } from 'app/core/auth/auth-jwt.service';
import { AccountService } from 'app/core/auth/account.service';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';

/**
 * How long a sign-in waits at most for the answer to a sign-out that is still under way. The answer expires the authentication cookie, so a sign-in that
 * finishes before it would lose its cookie; a server that does not answer at all must not keep the account from signing in, though.
 */
export const LOGOUT_ANSWER_WAIT_MS = 10_000;

/**
 * Rejects a sign-in that waited for a sign-out and was not sent, because the user went elsewhere meanwhile: the page that started it was left or went back,
 * or the user chose another way to sign in, which took its place. Nothing is wrong, so nothing is shown.
 */
export class SignInCancelledError extends Error {
    constructor() {
        super('The sign-in was cancelled while it waited for a sign-out, because the user went elsewhere or signed in another way');
        this.name = 'SignInCancelledError';
    }
}

/**
 * Rejects a sign-in that waited {@link LOGOUT_ANSWER_WAIT_MS} for the answer to a sign-out in vain. It is not sent: the late answer could still expire the
 * cookie of the new session. Signing in again a moment later works once the answer arrived.
 */
export class SignOutPendingError extends Error {
    constructor() {
        super('The sign-in was not sent, because the server has not answered a sign-out yet');
        this.name = 'SignOutPendingError';
    }
}

@Service()
export class LoginService {
    private accountService = inject(AccountService);
    private authServerProvider = inject(AuthServerProvider);
    private router = inject(Router);
    private alertService = inject(AlertService);
    private readonly ltiLoginContinuation = inject(LtiLoginContinuationService);
    private sessionStorageService = inject(SessionStorageService);

    logoutWasForceful = false;

    /**
     * The latest sign-out of this client and whether it was forced, which also holds for the sign-out that follows a failed attempt to sign in; undefined
     * until the first one. It changes with every sign-out, after the client has cleared what it kept of the session. A service that keeps something for an
     * account beyond a session that the server ended learns from it that a session ended, and whether the account asked for that. It cannot learn this
     * from who is signed in alone: no account is signed in either while the client reads the identity again.
     *
     * Each sign-out reports its own reason, whatever {@link logoutWasForceful} says by the time it has finished. While a sign-out that the account asked
     * for is under way, a sign-out that the server forces meanwhile counts as asked for as well: the account is leaving either way. A sign-out whose answer
     * arrives once an account has signed in again ends nothing and reports nothing.
     */
    readonly lastLogout = signal<{ forceful: boolean } | undefined>(undefined);
    /**
     * The latest request of an account to sign out, set as soon as it asks and before the server answered; undefined until the first one. The page may be
     * loaded again before that answer arrives, so what an account keeps only until it signs out itself is dropped already now.
     */
    readonly signOutRequested = signal<object | undefined>(undefined);
    /** The session this client is in. A sign-out belongs to the session it started in, whatever session the client is in once the server answers it. */
    private session = {};
    /** Whether the session this client was in has ended, so that the next account that signs in starts a new one. */
    private sessionEnded = false;
    /** The login of the account whose session this client is in; undefined while it does not know of one. */
    private sessionLogin?: string;
    /** How many sign-outs of this session that the account asked for wait for the answer of the server. */
    private ownLogoutsUnderWay = 0;
    /** The sign-outs, of any session, whose request to the server has not been answered yet. Each one settles once its answer or its failure arrived. */
    private readonly serverLogoutsUnderWay = new Set<Promise<void>>();
    /** The sign-in that waits for those sign-outs. A later sign-in, by whatever method, takes its place: only the one the user chose last is sent. */
    private waitingSignIn?: AbortController;

    /**
     * Resolves once every sign-out that waits for the server has its answer, or after {@link LOGOUT_ANSWER_WAIT_MS} at most. The answer to a sign-out
     * expires the authentication cookie, which a sign-in sets anew, so a sign-in waits for it before it asks the server: otherwise the answer of a sign-out
     * that started before could expire the cookie of the new session, which then looks signed in to the client while the server refuses its requests.
     */
    async logoutsSettled(): Promise<boolean> {
        const deadline = Date.now() + LOGOUT_ANSWER_WAIT_MS;
        // A sign-out that starts while this waits would expire the cookie of the sign-in as well, so the sign-outs are read again until none is left.
        while (this.serverLogoutsUnderWay.size) {
            const remaining = deadline - Date.now();
            if (remaining <= 0) {
                return false;
            }
            let timeout: ReturnType<typeof setTimeout> | undefined;
            const settled = await Promise.race([
                Promise.all([...this.serverLogoutsUnderWay]).then(() => true),
                new Promise<boolean>((resolve) => (timeout = setTimeout(() => resolve(false), remaining))),
            ]);
            clearTimeout(timeout);
            if (!settled) {
                return false;
            }
        }
        return true;
    }

    /**
     * Waits until a sign-in may be sent: once every sign-out that waits for the server has its answer. A sign-in that waits here takes the place of one that
     * waited before, which is then not sent; a sign-in that goes through this service waits here itself, and one that only reads the identity of the
     * account, like signing in with a passkey, calls this before it sends its credential.
     *
     * @param cancelled aborted when the page that started the sign-in is left or goes back
     * @throws SignInCancelledError if the sign-in was cancelled or a later sign-in took its place while it waited
     * @throws SignOutPendingError if a sign-out still had no answer after {@link LOGOUT_ANSWER_WAIT_MS}
     */
    async readyToSignIn(cancelled?: AbortSignal): Promise<void> {
        this.waitingSignIn?.abort();
        this.waitingSignIn = undefined;
        if (!this.serverLogoutsUnderWay.size) {
            return;
        }
        const own = new AbortController();
        this.waitingSignIn = own;
        const settled = await this.logoutsSettled();
        if (this.waitingSignIn === own) {
            this.waitingSignIn = undefined;
        }
        if (own.signal.aborted || cancelled?.aborted) {
            throw new SignInCancelledError();
        }
        if (!settled) {
            throw new SignOutPendingError();
        }
    }

    /**
     * Login the user with the given credentials. The request is sent once the sign-outs that wait for the server have their answer.
     * @param credentials {Credentials} Credentials of the user to login.
     * @param cancelled aborted when the page that started the sign-in is left or goes back; a sign-in that still waits is then not sent, see
     *                  {@link SignInCancelledError}
     */
    login(credentials: Credentials, cancelled?: AbortSignal): Promise<void> {
        return this.afterLogouts(() => this.signInWith(this.authServerProvider.login(credentials)), cancelled);
    }

    /**
     * Login the user with SAML2. The request is sent once the sign-outs that wait for the server have their answer.
     * @param rememberMe whether or not to remember the user
     * @param cancelled aborted when the page that started the sign-in is left or goes back; a sign-in that still waits is then not sent, see
     *                  {@link SignInCancelledError}
     */
    loginSAML2(rememberMe: boolean, cancelled?: AbortSignal): Promise<void> {
        return this.afterLogouts(() => this.signInWith(this.authServerProvider.loginSAML2(rememberMe)), cancelled);
    }

    /**
     * Login the user with OIDC. The browser leaves the page once the sign-outs that wait for the server have their answer.
     * @param rememberMe whether or not to remember the user
     * @param cancelled aborted when the page that started the sign-in is left or goes back; a sign-in that still waits then does not leave the page, see
     *                  {@link SignInCancelledError}
     */
    loginOIDC(rememberMe: boolean, cancelled?: AbortSignal): Promise<void> {
        return this.afterLogouts(
            () =>
                new Promise<void>((resolve, reject) => {
                    try {
                        this.authServerProvider.loginOIDC(rememberMe);
                        resolve();
                    } catch (err) {
                        this.logoutWasForceful = false;
                        reject(err);
                    }
                }),
            cancelled,
        );
    }

    /**
     * Runs a sign-in at once if no sign-out waits for the server, and otherwise once those sign-outs have their answer (see {@link readyToSignIn}). A
     * sign-in that was cancelled meanwhile is not run: it would sign in after the user went elsewhere, e.g. to the registration, or chose another way.
     *
     * @param cancelled aborted when the page that started the sign-in is left or goes back
     * @throws SignInCancelledError if the sign-in waited and was cancelled meanwhile
     * @throws SignOutPendingError if a sign-out still had no answer after {@link LOGOUT_ANSWER_WAIT_MS}
     */
    private afterLogouts(signIn: () => Promise<void>, cancelled?: AbortSignal): Promise<void> {
        if (!this.serverLogoutsUnderWay.size) {
            // A sign-in that still waits from before is not sent once another one is.
            this.waitingSignIn?.abort();
            this.waitingSignIn = undefined;
            return signIn();
        }
        return this.readyToSignIn(cancelled).then(signIn);
    }

    /**
     * Signs in with the request of a sign-in method and reads the identity of the account afterwards.
     * @param request the request of the sign-in method, sent when this is called
     */
    private signInWith(request: Observable<unknown>): Promise<void> {
        return new Promise<void>((resolve, reject) => {
            request.subscribe({
                next: () => {
                    this.signedIn();
                    void this.accountService.identity(true).then(() => {
                        resolve();
                    });
                },
                error: (err) => {
                    this.ltiLoginContinuation.preserveForLoginRetry(() => this.logout(false));
                    this.logoutWasForceful = false;
                    reject(err);
                },
            });
        });
    }

    /**
     * Tells this service that an account has signed in, which starts a session: a sign-out of the session before it, however late its answer arrives, no
     * longer ends it or says anything about it. A sign-in that goes through this service reports itself; one that only reads the identity of the account,
     * like signing in with a passkey, has to say so, unless it is of another account than the session's, which this service sees itself.
     */
    signedIn(): void {
        this.startSession(undefined);
    }

    /**
     * Log out the user and remove all traces of the login from the browser:
     * Tokens, Alerts, User object in memory.
     * Will redirect to home when done.
     */
    logout(wasInitiatedByUser: boolean) {
        this.currentSession();
        this.logoutWasForceful = !wasInitiatedByUser;

        if (wasInitiatedByUser) {
            this.signOutRequested.set({});
            this.ownLogoutsUnderWay++;
            this.logoutOnServer(false);
        } else {
            this.onLogout(true);
        }
    }

    /**
     * Log out a user whose session was ended by the server although the token itself is still valid (credentials changed after the session started).
     * Unlike a forceful logout without server call, this also asks the server to clear the token cookie, otherwise the old cookie would still
     * authenticate the user on the sign-in page. The logout still counts as forceful, so the sign-in page explains that the session ended.
     * @param previousUrl the url to return to after signing in again. It is stored only once the logout finished, because the logout clears the session storage.
     */
    logoutWithServerSession(previousUrl: string) {
        this.currentSession();
        this.logoutWasForceful = true;
        this.logoutOnServer(true, () => this.sessionStorageService.store('previousUrl', previousUrl));
    }

    /**
     * Asks the server to end the session and then removes the local traces of it. The local logout runs even if the request fails: the browser must not keep presenting
     * a user as signed in whose session the server just rejected or who asked to leave. What an outdated session may do is decided by the server on every request that
     * creates a credential, not by the cookie, so a cookie that stays after a failed request grants nothing new and the next refused request ends the session again.
     *
     * The answer may arrive once an account has signed in again. The session this sign-out ends was then left long ago, and ending the one the client is in now is
     * not what it was asked to do, so nothing of it is done any more.
     */
    private logoutOnServer(forceful: boolean, afterLogout?: () => void): void {
        const session = this.session;
        let answered!: () => void;
        const underWay = new Promise<void>((resolve) => (answered = resolve));
        this.serverLogoutsUnderWay.add(underWay);
        this.authServerProvider
            .logout()
            .pipe(
                finalize(() => {
                    this.serverLogoutsUnderWay.delete(underWay);
                    answered();
                    if (session !== this.currentSession()) {
                        return;
                    }
                    this.onLogout(forceful);
                    afterLogout?.();
                }),
            )
            .subscribe({
                error: () => {
                    // the local logout in finalize is the handling, a failed request is not rethrown as an unhandled error
                },
            });
    }

    /**
     * Ends the session this client is in.
     *
     * @param forceful whether this sign-out was forced, as it was when it started; the answer of the server to a sign-out may arrive after another one
     */
    private onLogout(forceful: boolean): void {
        if (!forceful) {
            this.ownLogoutsUnderWay--;
        }
        this.sessionEnded = true;
        this.sessionLogin = undefined;
        this.accountService.authenticate(undefined);
        this.alertService.closeAll();
        void this.router.navigateByUrl('/sign-in');
        this.authServerProvider.clearCaches().subscribe();
        // Another sign-out that the account asked for may still be under way, so it is leaving in any case.
        this.lastLogout.set({ forceful: forceful && this.ownLogoutsUnderWay === 0 });
    }

    /**
     * The session this client is in, read at this moment. An account that is signed in after the session before it ended starts a new one, and so does an
     * account that is signed in in place of another one. Which way it signed in does not matter: with a passkey, for instance, this service is not called
     * at all, so only the identity of the account tells it that a session started. That the client reads the identity of the same account again, which
     * clears it and sets it anew, starts none: a sign-out that is under way still ends the session it was asked to end.
     *
     * @returns the session this client is in now
     */
    private currentSession(): object {
        const login = this.accountService.userIdentity()?.login;
        if (login && (this.sessionEnded || (this.sessionLogin !== undefined && login !== this.sessionLogin))) {
            this.startSession(login);
        } else if (login && this.sessionLogin === undefined) {
            // The session this client was in when it learnt of it, e.g. the one it was started in.
            this.sessionLogin = login;
        }
        return this.session;
    }

    /**
     * A new session starts: no sign-out of the session before it, however late its answer arrives, ends it or says anything about it.
     *
     * @param login the login of the account of the new session; undefined while the client is still reading it
     */
    private startSession(login: string | undefined): void {
        this.session = {};
        this.sessionEnded = false;
        this.sessionLogin = login;
        this.ownLogoutsUnderWay = 0;
    }

    lastLogoutWasForceful(): boolean {
        return this.logoutWasForceful;
    }
}
