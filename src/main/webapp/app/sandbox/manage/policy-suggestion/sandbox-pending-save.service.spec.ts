import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { MockRouter } from 'test/helpers/mocks/mock-router';

import { AccountService } from 'app/core/auth/account.service';
import { LoginService } from 'app/core/login/login.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';
import { PENDING_SAVE_KEY, PendingSave, SandboxPendingSaveService } from 'app/sandbox/manage/policy-suggestion/sandbox-pending-save.service';

const EXERCISE_ID = 42;
const LOGIN = 'instructor1';
const SAVE: PendingSave = {
    change: { baseCommitHash: 'a'.repeat(40), policies: [], removedPolicyPaths: [], commitMessage: 'Allow reading the input' },
    startedAt: '2026-12-08T10:00:00Z',
    saved: false,
};

describe('SandboxPendingSaveService', () => {
    let service: SandboxPendingSaveService;

    /** The account that is signed in. */
    const account = signal<{ login: string } | undefined>({ login: LOGIN });
    /** Whether the server ended the session that ended last, and not the account itself. */
    let endedByServer: boolean;

    /** Creates the service anew, as after the page was loaded again: only the session storage is as it was. */
    function create(): void {
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({
            providers: [
                { provide: AccountService, useValue: { userIdentity: account } },
                { provide: LoginService, useValue: { lastLogoutWasForceful: () => endedByServer } },
            ],
        });
        service = TestBed.inject(SandboxPendingSaveService);
        TestBed.tick();
    }

    /** What the client does when a session ends: no account is signed in any more, and the session storage is emptied. */
    function signOut(byServer: boolean): void {
        endedByServer = byServer;
        account.set(undefined);
        sessionStorage.clear();
        TestBed.tick();
    }

    function signIn(login: string): void {
        account.set({ login });
        TestBed.tick();
    }

    function inStorage(exerciseId = EXERCISE_ID): string | null {
        return sessionStorage.getItem(PENDING_SAVE_KEY + exerciseId);
    }

    /** Makes the session storage refuse what is written, as a full one does. */
    function refuseToStore() {
        return vi.spyOn(TestBed.inject(SessionStorageService), 'store').mockImplementation(() => {
            throw new DOMException('The quota has been exceeded.', 'QuotaExceededError');
        });
    }

    beforeEach(() => {
        account.set({ login: LOGIN });
        endedByServer = false;
        create();
    });

    afterEach(() => {
        sessionStorage.clear();
    });

    it('keeps a save for the account that sent it until it is settled, also when the page is loaded again', () => {
        expect(service.open(EXERCISE_ID)).toBeUndefined();

        expect(service.keep(EXERCISE_ID, SAVE)).toBe(true);
        expect(service.keep(EXERCISE_ID + 1, { change: SAVE.change, saved: true })).toBe(true);

        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
        expect(inStorage()).toContain(LOGIN);
        create();
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
        expect(service.open(EXERCISE_ID + 1)).toEqual({ change: SAVE.change, startedAt: undefined, saved: true });

        service.settle(EXERCISE_ID);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).toBeNull();
        expect(service.open(EXERCISE_ID + 1)?.saved).toBe(true);
    });

    it('says that a save is not kept if the session storage refuses it', () => {
        const store = refuseToStore();

        expect(service.keep(EXERCISE_ID, SAVE)).toBe(false);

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

        expect(service.keep(EXERCISE_ID, SAVE)).toBe(false);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('counts a save as kept whose request the session storage still holds, although it refuses to store it again', () => {
        expect(service.keep(EXERCISE_ID, SAVE)).toBe(true);
        const store = refuseToStore();

        expect(service.keep(EXERCISE_ID, SAVE)).toBe(true);
        // That the server saved the change meanwhile is not in the storage then, but the request to send again is, so the save still counts as kept.
        const saved: PendingSave = { change: SAVE.change, startedAt: SAVE.startedAt, saved: true };
        expect(service.keep(EXERCISE_ID, saved)).toBe(true);
        expect(inStorage()).toContain('"saved":false');
        expect(service.open(EXERCISE_ID)).toEqual(saved);
        // Another request is not the one the storage holds.
        expect(service.keep(EXERCISE_ID, { change: { baseCommitHash: 'b'.repeat(40), policies: [], removedPolicyPaths: [] }, startedAt: SAVE.startedAt, saved: false })).toBe(
            false,
        );
        expect(service.keep(EXERCISE_ID, { change: SAVE.change, startedAt: '2026-12-08T11:00:00Z', saved: false })).toBe(false);
        expect(service.open(EXERCISE_ID)).toEqual(saved);

        // After the page was loaded again, the storage only knows the request as it was sent.
        store.mockRestore();
        create();
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
    });

    it('keeps nothing while no account is signed in', () => {
        account.set(undefined);

        expect(service.keep(EXERCISE_ID, SAVE)).toBe(false);
        expect(inStorage()).toBeNull();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('hands a save that the session storage holds to no other account, and does not leave it behind', () => {
        service.keep(EXERCISE_ID, SAVE);

        account.set({ login: 'instructor2' });
        create();

        expect(service.open(EXERCISE_ID)).toBeUndefined();
        expect(inStorage()).toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });

    it('hands out no save of another account, also if the session storage got it after the account signed in', () => {
        sessionStorage.setItem(PENDING_SAVE_KEY + EXERCISE_ID, JSON.stringify({ change: SAVE.change, saved: true, login: 'instructor2' }));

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
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
    });

    it('gives a save back to its account after the server ended the session', () => {
        service.keep(EXERCISE_ID, SAVE);

        signOut(true);

        // The save is in the session storage again, so that it is also there if the page is loaded again to sign in.
        expect(inStorage()).toContain(LOGIN);
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
        create();
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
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
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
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
        signIn('instructor2');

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
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
    });

    it('drops a save once another account signs in after the server ended the session', () => {
        service.keep(EXERCISE_ID, SAVE);
        signOut(true);

        signIn('instructor2');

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

    it('still gives a save back if signing in failed first, which empties the session storage again', () => {
        service.keep(EXERCISE_ID, SAVE);
        signOut(true);

        // The client clears what it kept again after a failed attempt, and no longer says that the server ended the session.
        sessionStorage.clear();
        endedByServer = false;
        TestBed.tick();
        signIn(LOGIN);

        expect(inStorage()).toContain(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
    });

    it('still gives a save back if signing in fails after the page was loaded again while no account was signed in', () => {
        service.keep(EXERCISE_ID, SAVE);
        signOut(true);

        // The page is loaded again on the way to signing in, so the save is only in the session storage, and then a failed attempt empties that storage.
        create();
        sessionStorage.clear();
        endedByServer = false;
        TestBed.tick();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
        signIn(LOGIN);

        expect(inStorage()).toContain(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
    });

    it('writes the saves that wait for their account again when the page goes away, because a failed attempt to sign in emptied the session storage', () => {
        service.keep(EXERCISE_ID, SAVE);
        signOut(true);
        sessionStorage.clear();
        endedByServer = false;

        window.dispatchEvent(new Event('pagehide'));

        expect(inStorage()).toContain(LOGIN);
        create();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
    });

    it('writes nothing when the page goes away right after the account signed out itself or another account signed in', () => {
        service.keep(EXERCISE_ID, SAVE);

        // The client has signed the account out and emptied the session storage, and the page goes away before this service dealt with it.
        endedByServer = false;
        account.set(undefined);
        sessionStorage.clear();
        window.dispatchEvent(new Event('pagehide'));
        expect(inStorage()).toBeNull();

        // The same holds for the saves that wait for their account once another account is signed in.
        account.set({ login: LOGIN });
        TestBed.tick();
        service.keep(EXERCISE_ID, SAVE);
        signOut(true);
        sessionStorage.clear();
        account.set({ login: 'instructor2' });
        window.dispatchEvent(new Event('pagehide'));
        expect(inStorage()).toBeNull();
    });

    it('writes the saves of the account that is signed in again when the page goes away', () => {
        service.keep(EXERCISE_ID, SAVE);
        sessionStorage.clear();

        window.dispatchEvent(new Event('pagehide'));

        expect(inStorage()).toContain(LOGIN);
    });

    it('keeps a save while the client only reads again who is signed in', () => {
        service.keep(EXERCISE_ID, SAVE);

        // Nobody is signed in for a moment, but no session ended, so the session storage is not emptied.
        account.set(undefined);
        TestBed.tick();
        expect(inStorage()).not.toBeNull();
        signIn(LOGIN);
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);

        // The save is still put back if the server ends the session afterwards.
        signOut(true);
        expect(inStorage()).toContain(LOGIN);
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
    });
});

/** The saves with the sign-out of the client itself, which sets who is signed in and empties the storages in its own order. */
describe('SandboxPendingSaveService when the client signs an account out', () => {
    let service: SandboxPendingSaveService;
    let loginService: LoginService;

    const account = signal<{ login: string } | undefined>(undefined);

    function configure(): void {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useValue: { userIdentity: account, authenticate: (identity?: { login: string }) => account.set(identity) } },
                { provide: Router, useClass: MockRouter },
                MockProvider(AlertService),
                // Like the real one without a pending launch: it clears what the client kept of the session.
                { provide: LtiLoginContinuationService, useValue: { preserveForLoginRetry: (clearAuthentication: () => void) => clearAuthentication() } },
            ],
        });
    }

    beforeEach(() => {
        account.set({ login: LOGIN });
        configure();
        service = TestBed.inject(SandboxPendingSaveService);
        loginService = TestBed.inject(LoginService);
        TestBed.tick();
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
        expect(sessionStorage.getItem(PENDING_SAVE_KEY + EXERCISE_ID)).toContain(LOGIN);
        account.set({ login: LOGIN });
        TestBed.tick();
        expect(service.open(EXERCISE_ID)).toEqual(SAVE);
    });

    it('gives a save back to its account after a session that the server no longer accepts', () => {
        loginService.logoutWithServerSession('/course-management');
        TestBed.inject(HttpTestingController).expectOne('api/core/public/logout').flush({});
        TestBed.tick();

        expect(account()).toBeUndefined();
        expect(sessionStorage.getItem(PENDING_SAVE_KEY + EXERCISE_ID)).toContain(LOGIN);
    });

    it('gives a save back that was kept before the page was loaded, although no dialog asked for it since', () => {
        // The page is loaded again: the service is new and knows the save from the session storage only.
        TestBed.resetTestingModule();
        configure();
        TestBed.inject(SandboxPendingSaveService);
        TestBed.tick();

        TestBed.inject(LoginService).logout(false);
        TestBed.tick();

        expect(sessionStorage.getItem(PENDING_SAVE_KEY + EXERCISE_ID)).toContain(LOGIN);
        account.set({ login: LOGIN });
        TestBed.tick();
        expect(TestBed.inject(SandboxPendingSaveService).open(EXERCISE_ID)).toEqual(SAVE);
    });

    it('gives a save back after the page was loaded again while signed out and the first attempt to sign in failed', async () => {
        loginService.logout(false);
        TestBed.tick();
        // The page is loaded again: the service is new and takes up the save that waits in the session storage.
        TestBed.resetTestingModule();
        configure();
        const reloaded = TestBed.inject(SandboxPendingSaveService);
        TestBed.tick();

        // A wrong password: the client clears what it kept, which empties the session storage.
        const attempt = TestBed.inject(LoginService).login({ username: LOGIN, password: 'wrong', rememberMe: false });
        TestBed.inject(HttpTestingController).expectOne('api/core/public/authenticate').flush(null, { status: 401, statusText: 'Unauthorized' });
        await expect(attempt).rejects.toBeDefined();
        TestBed.tick();
        expect(sessionStorage.getItem(PENDING_SAVE_KEY + EXERCISE_ID)).toBeNull();

        account.set({ login: LOGIN });
        TestBed.tick();
        expect(reloaded.open(EXERCISE_ID)).toEqual(SAVE);
        expect(sessionStorage.getItem(PENDING_SAVE_KEY + EXERCISE_ID)).toContain(LOGIN);
    });

    it('keeps no save of an account that signs out itself', () => {
        loginService.logout(true);
        TestBed.inject(HttpTestingController).expectOne('api/core/public/logout').flush({});
        TestBed.tick();

        expect(account()).toBeUndefined();
        expect(sessionStorage.getItem(PENDING_SAVE_KEY + EXERCISE_ID)).toBeNull();
        account.set({ login: LOGIN });
        TestBed.tick();
        expect(service.open(EXERCISE_ID)).toBeUndefined();
    });
});
