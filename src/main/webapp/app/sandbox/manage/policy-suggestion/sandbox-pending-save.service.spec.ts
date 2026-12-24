import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { MockRouter } from 'test/helpers/mocks/mock-router';

import { AccountService } from 'app/core/auth/account.service';
import { LOGOUT_ANSWER_WAIT_MS, LoginService, SignOutPendingError } from 'app/core/login/login.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';
import { KeptSave, PENDING_SAVE_KEY, PendingSave, SandboxPendingSaveService } from 'app/sandbox/manage/policy-suggestion/sandbox-pending-save.service';

const EXERCISE_ID = 42;
const LOGIN = 'instructor1';
const OTHER_LOGIN = 'instructor2';
const SAVE: PendingSave = {
    change: { baseCommitHash: 'a'.repeat(40), policies: [], removedPolicyPaths: [], commitMessage: 'Allow reading the input' },
    startedAt: '2026-12-08T10:00:00Z',
    saved: false,
};
/** The save as the service keeps it for the account that sent it. */
const KEPT: KeptSave = { ...SAVE, login: LOGIN };

/** The account that is signed in. */
const account = signal<{ login: string } | undefined>(undefined);
/** The latest sign-out of the client, as its login service reports it. */
const lastSignOut = signal<{ forceful: boolean } | undefined>(undefined);
const signOutRequested = signal<object | undefined>(undefined);
let service: SandboxPendingSaveService;

/** Creates the service anew, as after the page was loaded again: only the session storage and who is signed in are as they were. */
function create(): void {
    TestBed.resetTestingModule();
    lastSignOut.set(undefined);
    signOutRequested.set(undefined);
    TestBed.configureTestingModule({
        providers: [
            { provide: AccountService, useValue: { userIdentity: account } },
            { provide: LoginService, useValue: { lastLogout: lastSignOut, signOutRequested } },
        ],
    });
    service = TestBed.inject(SandboxPendingSaveService);
    TestBed.tick();
}

/** What the client does at once when a session ends: no account is signed in any more, the session storage is emptied, and the sign-out is reported. */
function endSession(byServer: boolean): void {
    account.set(undefined);
    sessionStorage.clear();
    lastSignOut.set({ forceful: byServer });
}

function signOut(byServer: boolean): void {
    endSession(byServer);
    TestBed.tick();
}

/** A failed attempt to sign in: the client clears what it kept once more, which it reports like a sign-out that the account did not ask for. */
function failToSignIn(): void {
    endSession(true);
    TestBed.tick();
}

function signIn(login: string): void {
    account.set({ login });
    TestBed.tick();
}

function inStorage(exerciseId = EXERCISE_ID): string | null {
    return sessionStorage.getItem(PENDING_SAVE_KEY + exerciseId);
}

function thePageGoesAway(): void {
    window.dispatchEvent(new Event('pagehide'));
}

describe('SandboxPendingSaveService', () => {
    /** Makes the session storage refuse what is written, as a full one does. */
    function refuseToStore() {
        return vi.spyOn(TestBed.inject(SessionStorageService), 'store').mockImplementation(() => {
            throw new DOMException('The quota has been exceeded.', 'QuotaExceededError');
        });
    }

    beforeEach(() => {
        account.set({ login: LOGIN });
        create();
    });

    afterEach(() => {
        sessionStorage.clear();
    });

    it('keeps a save for the account that sent it until it is settled, also when the page is loaded again', () => {
        expect(service.open(EXERCISE_ID)).toBeUndefined();

        expect(service.keep(EXERCISE_ID, SAVE)).toEqual({ kept: KEPT });
        expect(service.keep(EXERCISE_ID + 1, { change: SAVE.change, saved: true })).toEqual({ kept: { change: SAVE.change, startedAt: undefined, saved: true, login: LOGIN } });

        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
        expect(inStorage()).toContain(LOGIN);
        create();
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
        expect(service.open(EXERCISE_ID + 1)).toEqual({ change: SAVE.change, startedAt: undefined, saved: true, login: LOGIN });

        service.settle(EXERCISE_ID);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).toBeNull();
        expect(service.open(EXERCISE_ID + 1)?.saved).toBe(true);
    });

    it('says that a save is not kept if the session storage refuses it', () => {
        const store = refuseToStore();

        expect(service.keep(EXERCISE_ID, SAVE)).toEqual({ notKept: 'storage' });

        expect(store).toHaveBeenCalledOnce();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        // Nothing is put back for it either when the server ends the session.
        signOut(true);
        signIn(LOGIN);
        store.mockRestore();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('says that a save is not kept if the session storage ignores it', () => {
        vi.spyOn(TestBed.inject(SessionStorageService), 'store').mockImplementation(() => undefined);

        expect(service.keep(EXERCISE_ID, SAVE)).toEqual({ notKept: 'storage' });
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('counts a save as kept whose request the session storage still holds, although it refuses to store it again', () => {
        expect(service.keep(EXERCISE_ID, SAVE)).toEqual({ kept: KEPT });
        const store = refuseToStore();

        expect(service.keep(EXERCISE_ID, SAVE)).toEqual({ kept: KEPT });
        // That the server saved the change meanwhile is not in the storage then, but the request to send again is, so the save still counts as kept.
        const saved: PendingSave = { change: SAVE.change, startedAt: SAVE.startedAt, saved: true };
        expect(service.keep(EXERCISE_ID, saved)).toEqual({ kept: { ...saved, login: LOGIN } });
        expect(inStorage()).toContain('"saved":false');
        expect(service.open(EXERCISE_ID)).toEqual({ ...saved, login: LOGIN });
        // Another request is not the one the storage holds.
        expect(service.keep(EXERCISE_ID, { change: { baseCommitHash: 'b'.repeat(40), policies: [], removedPolicyPaths: [] }, startedAt: SAVE.startedAt, saved: false })).toEqual({
            notKept: 'storage',
        });
        expect(service.keep(EXERCISE_ID, { change: SAVE.change, startedAt: '2026-12-08T11:00:00Z', saved: false })).toEqual({ notKept: 'storage' });
        expect(service.open(EXERCISE_ID)).toEqual({ ...saved, login: LOGIN });

        // After the page was loaded again, the storage only knows the request as it was sent.
        store.mockRestore();
        create();
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('keeps a save that was kept before for the account that reviewed its change, and no other one', () => {
        const kept = service.keep(EXERCISE_ID, SAVE).kept!;

        // The client reads another account in this tab, e.g. after a confirmation that refreshes the identity.
        account.set({ login: OTHER_LOGIN });

        expect(service.keep(EXERCISE_ID, kept)).toEqual({ notKept: 'anotherAccount' });
        expect(service.keep(EXERCISE_ID, { ...kept, saved: true })).toEqual({ notKept: 'anotherAccount' });
        // A new save of the account that is signed in is kept as its own.
        expect(service.keep(EXERCISE_ID + 1, SAVE).kept?.login).toBe(OTHER_LOGIN);
        account.set({ login: LOGIN });
        expect(service.keep(EXERCISE_ID, kept)).toEqual({ kept });
    });

    it('keeps a new save that names its reviewing account only for that one', () => {
        // The dialog names the account that had the review open, which may not be the one that is signed in by the time the save is sent.
        expect(service.keep(EXERCISE_ID, { ...SAVE, login: OTHER_LOGIN })).toEqual({ notKept: 'anotherAccount' });
        expect(inStorage()).toBeNull();

        expect(service.keep(EXERCISE_ID, { ...SAVE, login: LOGIN }).kept?.login).toBe(LOGIN);
    });

    it('keeps nothing while no account is signed in', () => {
        account.set(undefined);

        expect(service.keep(EXERCISE_ID, SAVE)).toEqual({ notKept: 'storage' });
        expect(inStorage()).toBeNull();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('hands a save that the session storage holds to no other account, and does not leave it behind', () => {
        service.keep(EXERCISE_ID, SAVE);

        account.set({ login: OTHER_LOGIN });
        create();

        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('hands out no save of another account, also if the session storage got it after the account signed in', () => {
        sessionStorage.setItem(PENDING_SAVE_KEY + EXERCISE_ID, JSON.stringify({ change: SAVE.change, saved: true, login: OTHER_LOGIN }));

        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).toBeNull();
    });

    it('does not hand out a save while no account is signed in, and leaves it for its account', () => {
        service.keep(EXERCISE_ID, SAVE);

        account.set(undefined);
        create();

        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).not.toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('gives a save back to its account after the server ended the session', () => {
        service.keep(EXERCISE_ID, SAVE);

        signOut(true);

        // The save is in the session storage again, so that it is also there if the page is loaded again to sign in.
        expect(inStorage()).toContain(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
        create();
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('takes up the saves that the session storage holds when the page is loaded, so that they outlast a session the server ends before a dialog asks for them', () => {
        service.keep(EXERCISE_ID, SAVE);
        service.keep(EXERCISE_ID + 1, { change: SAVE.change, saved: true });

        // The page is loaded again, and a request anywhere in Artemis learns that the session ended.
        create();
        signOut(true);

        expect(inStorage()).toContain(LOGIN);
        expect(inStorage(EXERCISE_ID + 1)).toContain(LOGIN);
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
        expect(service.open(EXERCISE_ID + 1)?.saved).toBe(true);
    });

    it('removes the saves of the account from before when another account signs in after the page was loaded again', () => {
        service.keep(EXERCISE_ID, SAVE);
        service.keep(EXERCISE_ID + 1, SAVE);
        signOut(true);
        sessionStorage.setItem('previousUrl', '"/course-management"');

        // The page is loaded again while no account is signed in, so only the session storage knows the saves, which wait for their account.
        create();
        expect(inStorage()).toContain(LOGIN);
        signIn(OTHER_LOGIN);

        // Nothing of them is left before any dialog asks for a save, and nothing else is touched.
        expect(inStorage()).toBeNull();
        expect(inStorage(EXERCISE_ID + 1)).toBeNull();
        expect(sessionStorage.getItem('previousUrl')).toBe('"/course-management"');
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        signOut(true);
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('removes what is not a save under the key of a save when an account signs in', () => {
        sessionStorage.setItem(PENDING_SAVE_KEY + 7, '{ "saved": true }');
        sessionStorage.setItem(PENDING_SAVE_KEY + 'x', 'no JSON');
        service.keep(EXERCISE_ID, SAVE);

        create();

        expect(sessionStorage.getItem(PENDING_SAVE_KEY + 7)).toBeNull();
        expect(sessionStorage.getItem(PENDING_SAVE_KEY + 'x')).toBeNull();
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('drops a save once another account signs in after the server ended the session', () => {
        service.keep(EXERCISE_ID, SAVE);
        signOut(true);

        signIn(OTHER_LOGIN);

        expect(inStorage()).toBeNull();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        signOut(true);
        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('keeps no save of an account that signed out itself', () => {
        service.keep(EXERCISE_ID, SAVE);

        signOut(false);

        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).toBeNull();
    });

    it('puts a save back again after a failed attempt to sign in, which empties the session storage once more', () => {
        service.keep(EXERCISE_ID, SAVE);
        signOut(true);

        failToSignIn();

        expect(inStorage()).toContain(LOGIN);
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('puts a save back after a failed attempt to sign in, although the page was loaded again while no account was signed in', () => {
        service.keep(EXERCISE_ID, SAVE);
        signOut(true);

        // The page is loaded again on the way to signing in, so the save is only in the session storage, which the failed attempt empties.
        create();
        failToSignIn();

        expect(inStorage()).toContain(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        create();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('puts a save back if the page goes away right after the server ended the session, before the service dealt with that', () => {
        service.keep(EXERCISE_ID, SAVE);

        endSession(true);
        thePageGoesAway();

        expect(inStorage()).toContain(LOGIN);
        create();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('puts nothing back if the page goes away right after the account signed out itself', () => {
        service.keep(EXERCISE_ID, SAVE);

        endSession(false);
        thePageGoesAway();

        expect(inStorage()).toBeNull();
        create();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('writes nothing when the page goes away without a sign-out', () => {
        service.keep(EXERCISE_ID, SAVE);
        const store = vi.spyOn(TestBed.inject(SessionStorageService), 'store');

        thePageGoesAway();
        expect(store).not.toHaveBeenCalled();

        // A sign-out that the service dealt with is not dealt with again either.
        signOut(true);
        store.mockClear();
        thePageGoesAway();
        expect(store).not.toHaveBeenCalled();
    });

    it('keeps a save while the client only reads again who is signed in', () => {
        service.keep(EXERCISE_ID, SAVE);

        // No account is signed in for a moment, but no session ended, so the session storage is not emptied.
        account.set(undefined);
        TestBed.tick();
        expect(inStorage()).not.toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);

        // The save is still put back if the server ends the session afterwards.
        signOut(true);
        expect(inStorage()).toContain(LOGIN);
    });

    it('leaves no save behind if the account signs out itself while the client reads again who is signed in', () => {
        service.keep(EXERCISE_ID, SAVE);

        // No account is signed in for a moment, although no session ended. Then the sign-out of the account completes.
        account.set(undefined);
        TestBed.tick();
        expect(inStorage()).not.toBeNull();
        signOut(false);

        expect(inStorage()).toBeNull();
        thePageGoesAway();
        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(inStorage()).toBeNull();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('keeps a save if the client finds no account signed in when it reads the identity again, also through a failed attempt to sign in', () => {
        service.keep(EXERCISE_ID, SAVE);

        // The session ended at the server, which the client learns without a sign-out: the server only answers that no account is signed in.
        account.set(undefined);
        TestBed.tick();
        failToSignIn();

        expect(inStorage()).toContain(LOGIN);
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('does not bring a settled save back', () => {
        service.keep(EXERCISE_ID, SAVE);
        service.settle(EXERCISE_ID);

        signOut(true);

        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it.each(['no JSON', '{ "saved": true }', '"a text"', '{ "change": { "policies": [] } }'])('takes what the session storage holds for a save only if it is one: %s', (stored) => {
        sessionStorage.setItem(PENDING_SAVE_KEY + EXERCISE_ID, stored);

        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('settles a save although the session storage cannot be reached', () => {
        service.keep(EXERCISE_ID, SAVE);
        vi.spyOn(TestBed.inject(SessionStorageService), 'remove').mockImplementation(() => {
            throw new DOMException('The operation is insecure.', 'SecurityError');
        });
        vi.spyOn(TestBed.inject(SessionStorageService), 'retrieve').mockImplementation(() => {
            throw new DOMException('The operation is insecure.', 'SecurityError');
        });

        expect(() => service.settle(EXERCISE_ID)).not.toThrow();
        expect(service.open(EXERCISE_ID)).toBeUndefined();

        // The storage could not remove the save, so it still holds it once it can be reached again; the settled save is not offered again.
        vi.mocked(TestBed.inject(SessionStorageService).remove).mockRestore();
        vi.mocked(TestBed.inject(SessionStorageService).retrieve).mockRestore();
        expect(inStorage()).not.toBeNull();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).toBeNull();
        // A save that is kept afterwards is offered as usual.
        service.keep(EXERCISE_ID, SAVE);
        expect(service.open(EXERCISE_ID)).toEqual(expect.objectContaining({ change: SAVE.change, login: LOGIN }));
    });

    it('does not offer a settled save again after the storage refused the save that was to replace it', () => {
        service.keep(EXERCISE_ID, SAVE);
        const remove = vi.spyOn(TestBed.inject(SessionStorageService), 'remove').mockImplementation(() => {
            throw new DOMException('The operation is insecure.', 'SecurityError');
        });
        service.settle(EXERCISE_ID);
        // Another save of the exercise, which the storage refuses as well.
        const store = refuseToStore();
        expect(service.keep(EXERCISE_ID, { ...SAVE, startedAt: '2026-12-08T11:00:00Z' })).toEqual({ notKept: 'storage' });

        remove.mockRestore();
        store.mockRestore();
        // The storage still holds the settled save, which must not come back.
        expect(inStorage()).toContain(SAVE.startedAt!);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('marks a kept save as saved by the server, also while no account is signed in for a moment, and keeps no save anew', () => {
        const { kept } = service.keep(EXERCISE_ID, SAVE);
        // The client reads the identity of the account again.
        account.set(undefined);
        TestBed.tick();

        expect(service.markSaved(EXERCISE_ID, kept!)).toEqual({ ...KEPT, saved: true });
        expect(JSON.parse(inStorage()!)).toEqual({ ...KEPT, saved: true });
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual({ ...KEPT, saved: true });

        // A save that was settled meanwhile, e.g. by a sign-out, is not kept again.
        service.settle(EXERCISE_ID);
        expect(service.markSaved(EXERCISE_ID, kept!)).toBeUndefined();
        expect(inStorage()).toBeNull();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });
});

/** The saves with the sign-out of the client itself, which sets who is signed in, empties the storages and reports the sign-out in its own order. */
describe('SandboxPendingSaveService when the client signs an account out', () => {
    let loginService: LoginService;

    function configure(): void {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: AccountService,
                    useValue: {
                        userIdentity: account,
                        authenticate: (identity?: { login: string }) => account.set(identity),
                        identity: () => Promise.resolve(account()),
                    },
                },
                { provide: Router, useClass: MockRouter },
                MockProvider(AlertService),
                // Like the real one without a pending launch: it clears what the client kept of the session.
                { provide: LtiLoginContinuationService, useValue: { preserveForLoginRetry: (clearAuthentication: () => void) => clearAuthentication() } },
            ],
        });
        service = TestBed.inject(SandboxPendingSaveService);
        loginService = TestBed.inject(LoginService);
        TestBed.tick();
    }

    /** The page is loaded again: the service and the login service are new, and only the session storage and who is signed in are as they were. */
    function loadThePageAgain(): void {
        thePageGoesAway();
        TestBed.resetTestingModule();
        configure();
    }

    function signedOutAtServer(): void {
        TestBed.inject(HttpTestingController).expectOne('api/core/public/logout').flush({});
    }

    beforeEach(() => {
        account.set({ login: LOGIN });
        configure();
        service.keep(EXERCISE_ID, SAVE);
    });

    afterEach(() => {
        sessionStorage.clear();
    });

    it('gives a save back to its account after a session that the server ended', () => {
        // What the client does when a request is answered with 401.
        loginService.logout(false);
        TestBed.tick();

        expect(account()).toBeUndefined();
        expect(inStorage()).toContain(LOGIN);
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('gives a save back to its account after a session that the server no longer accepts', () => {
        loginService.logoutWithServerSession('/course-management');
        signedOutAtServer();
        TestBed.tick();

        expect(account()).toBeUndefined();
        expect(inStorage()).toContain(LOGIN);
    });

    it('hands a save to no other account that signs in after a session that the server ended', () => {
        loginService.logout(false);
        TestBed.tick();
        signIn(OTHER_LOGIN);

        expect(inStorage()).toBeNull();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('gives a save back that was kept before the page was loaded, although no dialog asked for it since', () => {
        loadThePageAgain();

        loginService.logout(false);
        TestBed.tick();

        expect(inStorage()).toContain(LOGIN);
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('puts a save back if the page goes away right after a session that the server ended', () => {
        loginService.logout(false);
        loadThePageAgain();

        expect(inStorage()).toContain(LOGIN);
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('gives a save back after the page was loaded again while signed out and the first attempt to sign in failed, in either order', async () => {
        loginService.logout(false);
        TestBed.tick();
        loadThePageAgain();

        // A wrong password: the client clears what it kept, which empties the session storage.
        const emptied = vi.spyOn(TestBed.inject(SessionStorageService), 'clear');
        const attempt = loginService.login({ username: LOGIN, password: 'wrong', rememberMe: false });
        TestBed.inject(HttpTestingController).expectOne('api/core/public/authenticate').flush(null, { status: 401, statusText: 'Unauthorized' });
        await expect(attempt).rejects.toBeDefined();
        TestBed.tick();
        expect(emptied).toHaveBeenCalledOnce();
        expect(inStorage()).toContain(LOGIN);

        loadThePageAgain();
        signIn(LOGIN);
        expect(inStorage()).toContain(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(KEPT);
    });

    it('keeps the save of a session that began once the sign-out of the session before it was answered', async () => {
        vi.useFakeTimers();
        try {
            // The account asks to leave and signs in again. The sign-in waits for the answer to the sign-out, which the server does not give in time, so it
            // is not sent: the late answer would end the new session.
            loginService.logout(true);
            const refused = expect(loginService.login({ username: LOGIN, password: 'password', rememberMe: false })).rejects.toBeInstanceOf(SignOutPendingError);
            await vi.advanceTimersByTimeAsync(LOGOUT_ANSWER_WAIT_MS);
            await refused;
            TestBed.inject(HttpTestingController).expectNone('api/core/public/authenticate');

            signedOutAtServer();
            TestBed.tick();
            const signingIn = loginService.login({ username: LOGIN, password: 'password', rememberMe: false });
            TestBed.inject(HttpTestingController).expectOne('api/core/public/authenticate').flush({});
            account.set({ login: LOGIN });
            await signingIn;
            TestBed.tick();
            service.keep(EXERCISE_ID, SAVE);

            expect(inStorage()).toContain(LOGIN);
            expect(service.open(EXERCISE_ID)).toEqual(KEPT);
            // A forced sign-out of this session keeps the save for its account, as it does in any other session.
            loginService.logout(false);
            TestBed.tick();
            expect(inStorage()).toContain(LOGIN);
            signIn(LOGIN);
            expect(service.open(EXERCISE_ID)).toEqual(KEPT);
        } finally {
            vi.useRealTimers();
        }
    });

    it('keeps no save once the account asks to sign out, also if the page is loaded again before the server answered', () => {
        expect(inStorage()).toContain(LOGIN);

        loginService.logout(true);
        TestBed.tick();

        // The server has not answered the sign-out yet.
        expect(inStorage()).toBeNull();
        loadThePageAgain();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('keeps no save of an account that signs out itself while the client reads again who is signed in', () => {
        // The account service clears the identity before it fetches it again, and the sign-out completes meanwhile.
        account.set(undefined);
        TestBed.tick();
        loginService.logout(true);
        signedOutAtServer();
        TestBed.tick();

        expect(inStorage()).toBeNull();
        thePageGoesAway();
        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).toBeNull();
    });

    it('keeps no save of an account that signs out itself', () => {
        loginService.logout(true);
        signedOutAtServer();
        TestBed.tick();

        expect(account()).toBeUndefined();
        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('keeps no save of an account that signs out itself if the page goes away right afterwards', () => {
        loginService.logout(true);
        signedOutAtServer();
        loadThePageAgain();

        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });
});

/**
 * Every sequence of the events below, up to a length, with the rules that must hold after each event. A save is kept for the first account at the start.
 * The service only learns who is signed in, which sign-outs happened and what the session storage holds, so the order of sign-outs, failed attempts and
 * pages that are loaded again is where it can go wrong.
 */
describe('SandboxPendingSaveService in every short sequence of sign-ins and sign-outs', () => {
    const LENGTH = 4;
    const EVENTS = [
        'forcedSignOut',
        'forcedSignOutAndThePageGoesAtOnce',
        'ownSignOut',
        'ownSignOutAndThePageGoesAtOnce',
        'identityIsReadAgain',
        'identityIsBack',
        'identityTurnsOutToBeGone',
        'failedSignIn',
        'signIn',
        'otherSignsIn',
        'pageIsLoadedAgain',
    ] as const;
    type Step = (typeof EVENTS)[number];

    /** What the test knows that the service does not. */
    interface World {
        /** The login of the account that is signed in. */
        signedIn?: string;
        /** The login of the account whose identity the client reads again, during which no account is signed in. */
        readAgain?: string;
        /** Whether the first account must get its save back; it must not once it signed out itself or another account was signed in. */
        givenBack: boolean;
    }

    function start(): World {
        sessionStorage.clear();
        account.set({ login: LOGIN });
        create();
        service.keep(EXERCISE_ID, SAVE);
        return { signedIn: LOGIN, givenBack: true };
    }

    function possible(world: World, step: Step): boolean {
        switch (step) {
            case 'forcedSignOut':
            case 'forcedSignOutAndThePageGoesAtOnce':
            case 'identityIsReadAgain':
                return !!world.signedIn;
            case 'ownSignOut':
            case 'ownSignOutAndThePageGoesAtOnce':
                // The sign-out may complete while the client reads again who is signed in.
                return !!world.signedIn || !!world.readAgain;
            case 'identityIsBack':
            case 'identityTurnsOutToBeGone':
                return !!world.readAgain;
            case 'pageIsLoadedAgain':
                return !world.readAgain;
            default:
                return !world.signedIn && !world.readAgain;
        }
    }

    function loadThePageAgain(): void {
        thePageGoesAway();
        create();
    }

    function take(world: World, step: Step): void {
        switch (step) {
            case 'forcedSignOut':
                signOut(true);
                world.signedIn = undefined;
                break;
            case 'forcedSignOutAndThePageGoesAtOnce':
                endSession(true);
                loadThePageAgain();
                world.signedIn = undefined;
                break;
            case 'ownSignOut':
            case 'ownSignOutAndThePageGoesAtOnce':
                if ((world.signedIn ?? world.readAgain) === LOGIN) {
                    world.givenBack = false;
                }
                if (step === 'ownSignOut') {
                    signOut(false);
                } else {
                    endSession(false);
                    loadThePageAgain();
                }
                world.signedIn = world.readAgain = undefined;
                break;
            case 'identityIsReadAgain':
                account.set(undefined);
                TestBed.tick();
                world.readAgain = world.signedIn;
                world.signedIn = undefined;
                break;
            case 'identityIsBack':
                signIn(world.readAgain!);
                world.signedIn = world.readAgain;
                world.readAgain = undefined;
                break;
            case 'identityTurnsOutToBeGone':
                // The session ended at the server, which answers that no account is signed in; the client signs nobody out for that.
                world.readAgain = undefined;
                break;
            case 'failedSignIn':
                failToSignIn();
                break;
            case 'signIn':
            case 'otherSignsIn':
                world.signedIn = step === 'signIn' ? LOGIN : OTHER_LOGIN;
                if (world.signedIn === OTHER_LOGIN) {
                    world.givenBack = false;
                }
                signIn(world.signedIn);
                break;
            default:
                loadThePageAgain();
        }
    }

    function check(world: World, steps: string): void {
        const stored = inStorage();
        if (world.signedIn === OTHER_LOGIN) {
            expect(stored, `${steps}: the session storage holds nothing for another account`).toBeNull();
            expect(service.open(EXERCISE_ID), `${steps}: another account is handed no save`).toBeUndefined();
        } else if (world.givenBack) {
            if (world.signedIn) {
                // Checked first, because handing the save out would also write it.
                expect(stored, `${steps}: the save is in the session storage again for its account`).toContain(LOGIN);
                expect(service.open(EXERCISE_ID), `${steps}: the account gets its save back`).toEqual(KEPT);
            } else {
                // While no account is signed in, the save waits in the session storage, so that it is still there if the page is loaded again before the
                // account signs in; a later sign-in must not be what restores it.
                expect(stored ? JSON.parse(stored) : stored, `${steps}: the session storage holds the very request while its account is signed out`).toEqual(KEPT);
            }
        } else if (!world.readAgain) {
            expect(stored, `${steps}: the session storage holds nothing after the account signed out itself or another one signed in`).toBeNull();
            expect(service.open(EXERCISE_ID), `${steps}: no save is handed out after the account signed out itself or another one signed in`).toBeUndefined();
        }
    }

    afterEach(() => {
        sessionStorage.clear();
    });

    it('gives a save back to its account, hands it to no other one and keeps none of an account that signed out itself', () => {
        let sequences = 0;
        const extend = (steps: Step[], world: World) => {
            if (steps.length === LENGTH) {
                return;
            }
            for (const step of EVENTS.filter((candidate) => possible(world, candidate))) {
                const longer = [...steps, step];
                // The service has state, so the sequence is taken from the start.
                const replayed = start();
                longer.forEach((taken, index) => {
                    take(replayed, taken);
                    check(replayed, longer.slice(0, index + 1).join(' > '));
                });
                sequences++;
                extend(longer, replayed);
            }
        };

        extend([], start());

        expect(sequences).toBeGreaterThan(700);
    });
});
