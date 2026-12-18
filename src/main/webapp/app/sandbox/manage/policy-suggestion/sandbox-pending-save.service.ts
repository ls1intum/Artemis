import { DOCUMENT } from '@angular/common';
import { DestroyRef, Service, effect, inject, untracked } from '@angular/core';

import { AccountService } from 'app/core/auth/account.service';
import { LoginService } from 'app/core/login/login.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

/** The session storage keeps the save of an exercise that is not settled yet under this key, followed by the id of the exercise. */
export const PENDING_SAVE_KEY = 'artemis.sandbox.policySuggestion.pendingSave.';

/**
 * A save of a suggested change whose outcome is open: the server did not confirm it, or it saved the change and could not start the builds. Sending the same
 * request again settles both, because the server recognises a change it already committed and then only starts the builds.
 */
export interface PendingSave {
    /** The change as it was sent, with its commit message. */
    change: SandboxPolicyChange;
    /** When the suggestion of the change was started, which tells it from another suggestion for the same commit. */
    startedAt?: string;
    /** Whether the server said that the change is saved, so that only the builds are missing. */
    saved: boolean;
    /**
     * The login of the account that reviewed the change, as far as it is known: a save that is kept always names it, and a new save names the account that
     * had the review open. The server refuses a save that another account sends, see {@link SandboxPendingSaveService.keep}.
     */
    login?: string;
}

/** A save as it is kept, which names the account it is kept for. */
export interface KeptSave extends PendingSave {
    /** The login of the account that reviewed the change and sends the save. */
    login: string;
}

/** What keeping a save ended in: the save as it is kept, or why it is not kept, see {@link SandboxPendingSaveService.keep}. */
export type KeepResult = { kept: KeptSave; notKept?: undefined } | { kept?: undefined; notKept: 'storage' | 'anotherAccount' };

/**
 * Keeps the saves of suggested changes that are not settled yet, each for the account that sent it. Nothing but the kept request can send that very request
 * again, so a save is sent only once it is kept, see {@link keep}.
 *
 * The session storage holds a save, so that it is still there after the page was loaded again. The client empties that storage with every sign-out, of
 * which the service learns from the {@link LoginService}:
 * - If the sign-out was forced, because the server ended the session wherever the account was in Artemis or because an attempt to sign in failed, the saves
 *   are put back. They wait for their account, which is offered them after it signed in again.
 * - If the account signed out itself, nothing of it is kept, from the moment it asks for the sign-out: the page may be loaded again before the server
 *   answered it.
 *
 * A save never reaches another account: it is only handed to the account that sent it, and as soon as another account is signed in, every save is removed,
 * also one that the session storage still holds from before the page was loaded.
 *
 * The application creates this service when it starts, see `app.config.ts`, and not only once a dialog asks for a save: a session can end anywhere in Artemis,
 * and the saves have to be taken up before the client empties the session storage.
 */
@Service()
export class SandboxPendingSaveService {
    private readonly accountService = inject(AccountService);
    private readonly loginService = inject(LoginService);
    private readonly sessionStorageService = inject(SessionStorageService);

    /** The saves kept since the page was loaded, by the id of their exercise. They outlast the session storage, which is emptied when a session ends. */
    private readonly kept = new Map<number, KeptSave>();
    /**
     * The saves that were settled while the session storage could not remove them, by the id of their exercise. The storage may still hold them once it
     * can be read again, and a settled save must not be offered again.
     */
    private readonly settledButStored = new Map<number, KeptSave>();
    /** The sign-out of the client that the service dealt with last. */
    private signOutDealtWith?: object;
    /** The request of an account to sign out that the service dealt with last. */
    private signOutRequestDealtWith?: object;

    constructor() {
        effect(() => {
            const request = this.loginService.signOutRequested();
            untracked(() => this.onSignOutRequested(request));
        });
        effect(() => {
            const signOut = this.loginService.lastLogout();
            const login = this.accountService.userIdentity()?.login;
            untracked(() => {
                this.onSignOut(signOut);
                this.onAccount(login);
            });
        });
        // The page may go away right after a sign-out, before the service dealt with it. The saves that are put back then have to be in the session storage
        // for the page that is loaded next.
        const view = inject(DOCUMENT).defaultView;
        const beforeThePageGoes = () => {
            this.onSignOutRequested(this.loginService.signOutRequested());
            this.onSignOut(this.loginService.lastLogout());
        };
        view?.addEventListener('pagehide', beforeThePageGoes);
        inject(DestroyRef).onDestroy(() => view?.removeEventListener('pagehide', beforeThePageGoes));
    }

    /**
     * Keeps a save of the account that is signed in until it is settled.
     *
     * @param save a save that names the account which reviewed its change; a save that names none is of the account that is signed in
     * @returns the save as it is kept; otherwise why it is not kept, which says that the session storage does not hold its request ('storage'), e.g.
     *          because it is full or the browser does not allow it, or that it is of another account than the one signed in ('anotherAccount'). The save
     *          must not be sent then: without its request, a lost answer could not be followed by the same request after the page was loaded again, and a
     *          save of another account would be committed under the account that is signed in. Whether the storage also took that the server saved the
     *          change does not matter for the request.
     */
    keep(exerciseId: number, save: PendingSave): KeepResult {
        const login = this.accountService.userIdentity()?.login;
        // A save stays with the account that reviewed its change, however often it is sent again.
        const owner = save.login ?? login;
        if (!login || !owner) {
            return { notKept: 'storage' };
        }
        if (owner !== login) {
            return { notKept: 'anotherAccount' };
        }
        const kept: KeptSave = { change: save.change, startedAt: save.startedAt, saved: save.saved, login: owner };
        if (!this.write(exerciseId, kept)) {
            return { notKept: 'storage' };
        }
        this.kept.set(exerciseId, kept);
        return { kept };
    }

    /** @returns the save of an exercise that is kept for the account that is signed in; undefined if there is none */
    open(exerciseId: number): KeptSave | undefined {
        const login = this.accountService.userIdentity()?.login;
        // What this service keeps is never older than what the session storage holds, which may have refused the latest state of a save.
        const kept = this.kept.get(exerciseId) ?? this.read(exerciseId);
        if (!kept || !login) {
            return undefined;
        }
        if (kept.login !== login) {
            // The save of another account is neither offered nor left behind.
            this.settle(exerciseId);
            return undefined;
        }
        this.kept.set(exerciseId, kept);
        this.write(exerciseId, kept);
        return kept;
    }

    /**
     * Records that the server committed the change of a kept save, so that only its builds are missing. Only the save that is still kept is changed, also
     * while the client reads the identity of the account again and no account is signed in for a moment; a save that a sign-out or another account removed
     * meanwhile is not kept again.
     *
     * @param save the save as it was sent
     * @returns the save as it is kept now; undefined if the same request is no longer kept
     */
    markSaved(exerciseId: number, save: KeptSave): KeptSave | undefined {
        const current = this.kept.get(exerciseId) ?? this.read(exerciseId);
        if (!current || !isSameRequest(current, save)) {
            return undefined;
        }
        const marked = cloneWith(current, { saved: true });
        this.kept.set(exerciseId, marked);
        const stored = this.read(exerciseId);
        if (stored && isSameRequest(stored, marked)) {
            // The storage holds the same request, which now says that the change is saved; nothing new is written for an account that is not signed in.
            this.write(exerciseId, marked);
        }
        return marked;
    }

    /** Forgets the save of an exercise, because the server gave its verdict. */
    settle(exerciseId: number): void {
        const settled = this.kept.get(exerciseId) ?? this.read(exerciseId);
        this.kept.delete(exerciseId);
        if (this.remove(PENDING_SAVE_KEY + exerciseId)) {
            this.settledButStored.delete(exerciseId);
        } else if (settled) {
            this.settledButStored.set(exerciseId, settled);
        }
    }

    /**
     * Deals with a sign-out of the client, once. By then the client has emptied the session storage.
     *
     * @param signOut the latest sign-out; undefined if there was none since the page was loaded
     */
    private onSignOut(signOut: { forceful: boolean } | undefined): void {
        if (!signOut || signOut === this.signOutDealtWith) {
            return;
        }
        this.signOutDealtWith = signOut;
        // A Map may lose entries while it is iterated: the entries that settle removes are not visited again.
        for (const [exerciseId, save] of this.kept) {
            if (signOut.forceful) {
                // The account did not ask for this: its save waits for it, also if the page is loaded again to sign in.
                this.write(exerciseId, save);
            } else {
                // The account signed out itself.
                this.settle(exerciseId);
            }
        }
    }

    /**
     * Deals with the request of an account to sign out, once: nothing of it is kept from then on, also if the page is loaded again before the server answered
     * the sign-out. The saves that are kept are those of the account that is signed in, see {@link onAccount}.
     *
     * @param request the latest request to sign out; undefined if there was none since the page was loaded
     */
    private onSignOutRequested(request: object | undefined): void {
        if (!request || request === this.signOutRequestDealtWith) {
            return;
        }
        this.signOutRequestDealtWith = request;
        for (const exerciseId of this.kept.keys()) {
            this.settle(exerciseId);
        }
        for (const key of this.storedKeys()) {
            this.settle(Number(key.substring(PENDING_SAVE_KEY.length)));
        }
    }

    /**
     * Follows who is signed in. While no account is, the saves wait for theirs: the client also reads again who is signed in now and then, during which no
     * account is signed in for a moment although no session ended.
     *
     * @param login the login of the account that is signed in now; undefined if none is
     */
    private onAccount(login: string | undefined): void {
        this.takeUpStoredSaves(login);
        if (!login) {
            return;
        }
        for (const [exerciseId, save] of this.kept) {
            if (save.login === login) {
                // The account is back, or it was signed in all the time.
                this.write(exerciseId, save);
            } else {
                // Another account signed in.
                this.settle(exerciseId);
            }
        }
    }

    /**
     * Goes through what the session storage holds under the key of a save, e.g. from before the page was loaded. The saves of the account that is signed in
     * are taken up, and everything else is removed, so that nothing of another account stays readable. While no account is signed in, every save is taken up
     * and none is removed: each waits for its account, and the client empties the session storage again if an attempt to sign in fails.
     */
    private takeUpStoredSaves(login: string | undefined): void {
        for (const key of this.storedKeys()) {
            const exerciseId = Number(key.substring(PENDING_SAVE_KEY.length));
            const stored = this.read(exerciseId);
            if (stored && (!login || stored.login === login)) {
                if (!this.kept.has(exerciseId)) {
                    this.kept.set(exerciseId, stored);
                }
            } else if (login) {
                this.remove(key);
            }
        }
    }

    /** @returns the keys of the session storage that are the key of a save */
    private storedKeys(): string[] {
        const keys: string[] = [];
        try {
            for (let index = 0; index < sessionStorage.length; index++) {
                const key = sessionStorage.key(index);
                if (key?.startsWith(PENDING_SAVE_KEY)) {
                    keys.push(key);
                }
            }
        } catch {
            // Without the session storage there are no keys.
        }
        return keys;
    }

    /** @returns whether the session storage no longer holds the key */
    private remove(key: string): boolean {
        try {
            this.sessionStorageService.remove(key);
            return true;
        } catch {
            // Without the session storage nothing can be removed now; a settled save is remembered, see settledButStored.
            return false;
        }
    }

    /** @returns the save the session storage holds for an exercise; undefined if it holds none or something else */
    private read(exerciseId: number): KeptSave | undefined {
        let save: KeptSave | undefined;
        try {
            const stored = this.sessionStorageService.retrieve<Partial<KeptSave>>(PENDING_SAVE_KEY + exerciseId);
            save = stored?.change && stored.login ? { change: stored.change, startedAt: stored.startedAt, saved: stored.saved === true, login: stored.login } : undefined;
        } catch {
            return undefined;
        }
        const settled = this.settledButStored.get(exerciseId);
        if (save && settled && isSameRequest(save, settled)) {
            // The save was settled while the storage could not remove it; it is removed now instead of being offered again.
            if (this.remove(PENDING_SAVE_KEY + exerciseId)) {
                this.settledButStored.delete(exerciseId);
            }
            return undefined;
        }
        return save;
    }

    /** @returns whether the session storage holds the request of the save afterwards: the same change of the same suggestion, sent by the same account */
    private write(exerciseId: number, save: KeptSave): boolean {
        // The save written now is open, even if it is the same request as one that was settled before.
        const settled = this.settledButStored.get(exerciseId);
        this.settledButStored.delete(exerciseId);
        try {
            this.sessionStorageService.store(PENDING_SAVE_KEY + exerciseId, save);
        } catch {
            // What the storage holds decides: it may still hold the same request from before.
        }
        // A browser may also ignore what is written without an error.
        const stored = this.read(exerciseId);
        const written = !!stored && isSameRequest(stored, save);
        if (!written && settled) {
            // The storage may still hold the settled save, which must not be offered again because this write did not replace it.
            this.settledButStored.set(exerciseId, settled);
        }
        return written;
    }
}

/** Whether two saves are the same request: the same change of the same suggestion, sent by the same account. */
function isSameRequest(save: KeptSave, other: KeptSave): boolean {
    return save.login === other.login && save.startedAt === other.startedAt && JSON.stringify(save.change) === JSON.stringify(other.change);
}
