import { DOCUMENT } from '@angular/common';
import { DestroyRef, Service, effect, inject, untracked } from '@angular/core';

import { AccountService } from 'app/core/auth/account.service';
import { LoginService } from 'app/core/login/login.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { SandboxPolicyChange } from 'app/openapi/model/sandbox-policy-change';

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
}

/** A save as it is kept, with the login of the account that sent it. */
interface KeptSave extends PendingSave {
    login: string;
}

/**
 * Keeps the saves of suggested changes that are not settled yet, each for the account that sent it. Nothing but the kept request can send that very request
 * again, so a save is sent only once it is kept, see {@link keep}.
 *
 * The session storage holds a save, so that it is still there after the page was loaded again. The client empties that storage whenever a session ends. If the
 * server ended the session, which signs the account out wherever it is in Artemis, the save is put back: the same account is offered it after it signed in
 * again. A save never reaches another account: it is only handed to the account that sent it, and as soon as another account signs in, every save is removed,
 * also one that the session storage still holds from before the page was loaded. An account that signs out itself leaves none behind.
 *
 * The application creates this service when it starts, see `app.config.ts`, and not only once a dialog asks for a save: a session can end anywhere in Artemis,
 * and the saves have to be taken up before the client empties the session storage. While no account is signed in, the service also takes up the saves that wait
 * for their account, and it writes what it keeps once more when the page goes away: a failed attempt to sign in empties the session storage again, of which
 * the service does not learn.
 */
@Service()
export class SandboxPendingSaveService {
    private readonly accountService = inject(AccountService);
    private readonly loginService = inject(LoginService);
    private readonly sessionStorageService = inject(SessionStorageService);

    /** The saves kept since the page was loaded, by the id of their exercise. They outlast the session storage, which is emptied when a session ends. */
    private readonly kept = new Map<number, KeptSave>();
    /** Whether the service has dealt with the sign-out that left no account signed in, so that the saves it still keeps wait for their account. */
    private waiting = false;

    constructor() {
        effect(() => {
            const login = this.accountService.userIdentity()?.login;
            untracked(() => this.onAccountChanged(login));
        });
        const view = inject(DOCUMENT).defaultView;
        const beforeThePageGoes = () => this.writeBeforeThePageGoes();
        view?.addEventListener('pagehide', beforeThePageGoes);
        inject(DestroyRef).onDestroy(() => view?.removeEventListener('pagehide', beforeThePageGoes));
    }

    /**
     * Keeps a save of the account that is signed in until it is settled.
     *
     * @returns whether the session storage holds the request of the save now, be it from before. If it does not, e.g. because it is full or the browser
     *          does not allow it, the save must not be sent: if its answer got lost and the page was loaded again, nothing could send it again. Whether
     *          the storage also took that the server saved the change does not matter for that.
     */
    keep(exerciseId: number, save: PendingSave): boolean {
        const login = this.accountService.userIdentity()?.login;
        if (!login) {
            return false;
        }
        const kept: KeptSave = { change: save.change, startedAt: save.startedAt, saved: save.saved, login };
        if (!this.write(exerciseId, kept)) {
            return false;
        }
        this.kept.set(exerciseId, kept);
        return true;
    }

    /** @returns the save of an exercise that is kept for the account that is signed in; undefined if there is none */
    open(exerciseId: number): PendingSave | undefined {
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
        // The session storage may have been emptied since, e.g. by a failed attempt to sign in.
        this.kept.set(exerciseId, kept);
        this.write(exerciseId, kept);
        return { change: kept.change, startedAt: kept.startedAt, saved: kept.saved };
    }

    /** Forgets the save of an exercise, because the server gave its verdict. */
    settle(exerciseId: number): void {
        this.kept.delete(exerciseId);
        this.remove(PENDING_SAVE_KEY + exerciseId);
    }

    /**
     * Follows who is signed in. By the time an account is signed out, the client has emptied the session storage.
     *
     * @param login the login of the account that is signed in now; undefined if none is
     */
    private onAccountChanged(login: string | undefined): void {
        this.takeUpStoredSaves(login);
        const endedByServer = !login && this.loginService.lastLogoutWasForceful();
        for (const [exerciseId, save] of [...this.kept]) {
            if (endedByServer || save.login === login) {
                // The server ended the session, or the account is back: the save stays for this account, also if the page is loaded again to sign in.
                this.write(exerciseId, save);
            } else if (login) {
                // Another account signed in.
                this.settle(exerciseId);
            } else if (!this.read(exerciseId)) {
                // The account signed out itself, which removed the save. If the save is still there, the client only reads again who is signed in.
                this.kept.delete(exerciseId);
            }
        }
        this.waiting = !login;
    }

    /**
     * Writes the saves again that belong to the account that is signed in or wait for theirs, so that they are in the session storage when the page is loaded
     * anew, whatever emptied the storage meanwhile. Right after a sign-out that this service has not dealt with yet, nothing is written: the account may have
     * signed out itself.
     */
    private writeBeforeThePageGoes(): void {
        const login = this.accountService.userIdentity()?.login;
        for (const [exerciseId, save] of this.kept) {
            if (login ? save.login === login : this.waiting) {
                this.write(exerciseId, save);
            }
        }
    }

    /**
     * Goes through what the session storage holds under the key of a save, e.g. from before the page was loaded. The saves of the account that is signed in
     * are taken up, and everything else is removed, so that nothing of another account stays readable. While no account is signed in, every save is taken up
     * and none is removed: each waits for its account, and the client may empty the session storage again before that one signed in.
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

    private remove(key: string): void {
        try {
            this.sessionStorageService.remove(key);
        } catch {
            // Without the session storage there is nothing to remove.
        }
    }

    /** @returns the save the session storage holds for an exercise; undefined if it holds none or something else */
    private read(exerciseId: number): KeptSave | undefined {
        try {
            const stored = this.sessionStorageService.retrieve<Partial<KeptSave>>(PENDING_SAVE_KEY + exerciseId);
            return stored?.change && stored.login ? { change: stored.change, startedAt: stored.startedAt, saved: stored.saved === true, login: stored.login } : undefined;
        } catch {
            return undefined;
        }
    }

    /** @returns whether the session storage holds the request of the save afterwards: the same change of the same suggestion, sent by the same account */
    private write(exerciseId: number, save: KeptSave): boolean {
        try {
            this.sessionStorageService.store(PENDING_SAVE_KEY + exerciseId, save);
        } catch {
            // What the storage holds decides: it may still hold the same request from before.
        }
        // A browser may also ignore what is written without an error.
        const stored = this.read(exerciseId);
        return !!stored && stored.login === save.login && stored.startedAt === save.startedAt && JSON.stringify(stored.change) === JSON.stringify(save.change);
    }
}
