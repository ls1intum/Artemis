import { Injector, Service, inject } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { LtiService } from 'app/foundation/service/lti.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { AuthServerProvider } from 'app/core/auth/auth-jwt.service';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';

interface PendingLtiLaunch {
    url: string;
    ltiIdToken: string;
    clientRegistrationId: string;
}

/** A launch that the server keeps until the person has signed in through the identity provider. */
interface PendingOidcSignIn {
    handle: string;
    /** Whether the sign-in runs in a window that the launch in a frame opened, which hands the completed launch back to the frame. */
    openedFromFrame: boolean;
}

/** What the server answers for a launch, and for the completion of a launch after the sign-in through the identity provider. */
export interface LtiLaunchResponse {
    targetLinkUri: string;
    ltiIdToken: string;
    clientRegistrationId: string;
    /** Set when the person has to sign in through the identity provider before the launch is completed. */
    oidcSignInHandle?: string;
}

/** Sent by the sign-in window to the frame that opened it, with the completed launch. */
export const LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE = 'artemisLtiOidcSignInCompleted';

/** Sent back by the frame once it shows the launched content, so the sign-in window can close. */
export const LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE = 'artemisLtiOidcSignInContinued';

export interface LtiOidcSignInCompletedMessage {
    type: typeof LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE;
    handle: string;
    launch: LtiLaunchResponse;
}

const PENDING_LTI_LAUNCH = 'ltiPendingLaunch';

const PENDING_OIDC_SIGN_IN = 'ltiPendingOidcSignIn';

/** How long the sign-in window waits for the frame to take over before it shows the content itself. */
const FRAME_HANDOVER_TIMEOUT_MS = 3000;

/** Keeps an interactive LTI launch across password login and external identity-provider round trips. */
@Service()
export class LtiLoginContinuationService {
    private readonly storage = inject(SessionStorageService);
    private readonly router = inject(Router);
    private readonly ltiService = inject(LtiService);
    private readonly injector = inject(Injector);
    private readonly http = inject(HttpClient);
    private readonly alertService = inject(AlertService);
    private readonly authServerProvider = inject(AuthServerProvider);

    private navigation?: Promise<void>;

    /** Save launch context before leaving the page for interactive authentication. */
    prepare(targetLinkUri: string, ltiIdToken: string, clientRegistrationId: string): boolean {
        const url = this.localTarget(targetLinkUri);
        if (!url || !ltiIdToken || !clientRegistrationId) {
            captureException(new Error('Invalid interactive LTI launch continuation'));
            return false;
        }
        this.storage.store<PendingLtiLaunch>(PENDING_LTI_LAUNCH, { url, ltiIdToken, clientRegistrationId });
        return true;
    }

    /**
     * Sends the browser to the identity provider. After the sign-in, the home page calls {@link resume}, which completes the launch that the server kept under the handle.
     *
     * @param handle the handle from the launch response
     * @param openedFromFrame whether this window was opened by a launch in a frame, which then takes over the completed launch
     */
    startOidcSignIn(handle: string, openedFromFrame: boolean): void {
        this.storage.remove(PENDING_LTI_LAUNCH);
        this.storage.store<PendingOidcSignIn>(PENDING_OIDC_SIGN_IN, { handle, openedFromFrame });
        // A launch signs in for longer than one browser session, like the launches that sign in without a round trip
        this.authServerProvider.loginOIDC(true);
    }

    hasPendingLaunch(): boolean {
        return !!this.storage.retrieve<PendingLtiLaunch>(PENDING_LTI_LAUNCH) || !!this.storage.retrieve<PendingOidcSignIn>(PENDING_OIDC_SIGN_IN);
    }

    /** A new launch supersedes an abandoned login continuation, including launches that authenticate directly. */
    clearPendingLaunch(): void {
        this.storage.remove(PENDING_LTI_LAUNCH);
        this.storage.remove(PENDING_OIDC_SIGN_IN);
    }

    /** Rejected credentials must clear authentication caches while retaining the launch for another login attempt. */
    preserveForLoginRetry(clearAuthentication: () => void): void {
        const pending = this.storage.retrieve<PendingLtiLaunch>(PENDING_LTI_LAUNCH);
        clearAuthentication();
        if (pending) {
            this.prepare(pending.url, pending.ltiIdToken, pending.clientRegistrationId);
        }
    }

    /**
     * Owns the post-login redirect when a launch is pending. Cancelled navigation leaves it available to retry;
     * successful navigation consumes it once, ahead of the ordinary previous-URL or course-list redirect.
     */
    resume(): boolean {
        if (this.navigation) {
            return true;
        }
        const pendingOidcSignIn = this.storage.retrieve<PendingOidcSignIn>(PENDING_OIDC_SIGN_IN);
        if (pendingOidcSignIn) {
            return this.completeOidcSignIn(pendingOidcSignIn);
        }
        const pending = this.storage.retrieve<PendingLtiLaunch>(PENDING_LTI_LAUNCH);
        if (!pending) {
            return false;
        }
        const url = this.localTarget(pending.url);
        if (!url || typeof pending.ltiIdToken !== 'string' || !pending.ltiIdToken || typeof pending.clientRegistrationId !== 'string' || !pending.clientRegistrationId) {
            this.storage.remove(PENDING_LTI_LAUNCH);
            captureException(new Error('Invalid stored LTI launch continuation'));
            return false;
        }

        this.navigation = this.openLaunch(url, pending.ltiIdToken, pending.clientRegistrationId)
            .then((navigated) => {
                const current = this.storage.retrieve<PendingLtiLaunch>(PENDING_LTI_LAUNCH);
                if (navigated && current?.ltiIdToken === pending.ltiIdToken && current?.url === pending.url && current?.clientRegistrationId === pending.clientRegistrationId) {
                    this.storage.remove(PENDING_LTI_LAUNCH);
                }
            })
            .catch((error: unknown) => {
                captureException(error);
            })
            .finally(() => {
                this.navigation = undefined;
            });
        return true;
    }

    /**
     * Completes the launch that the server kept until the sign-in, and shows its content: in the frame that opened this window if the frame can take over, and here otherwise.
     */
    private completeOidcSignIn(pending: PendingOidcSignIn): boolean {
        // The server accepts a handle once only, so a failed completion must not be repeated on the next visit of the home page
        this.storage.remove(PENDING_OIDC_SIGN_IN);
        if (typeof pending.handle !== 'string' || !pending.handle) {
            captureException(new Error('Invalid stored LTI identity provider sign-in'));
            return false;
        }
        this.navigation = firstValueFrom(this.http.post<LtiLaunchResponse>('api/lti/lti13/oidc-sign-in/complete', { handle: pending.handle }))
            .then(async (launch) => {
                if (pending.openedFromFrame && (await this.handOverToFrame(pending.handle, launch))) {
                    window.close();
                    return;
                }
                const url = this.localTarget(launch.targetLinkUri);
                if (!url) {
                    throw new Error('Invalid target of the LTI launch completed after the identity provider sign-in');
                }
                if (!(await this.openLaunch(url, launch.ltiIdToken, launch.clientRegistrationId))) {
                    // The handle is used up, so a cancelled navigation is retried by the next resume from the completed launch, as after a sign-in with a password
                    this.prepare(launch.targetLinkUri, launch.ltiIdToken, launch.clientRegistrationId);
                }
            })
            .catch((error: unknown) => {
                this.reportOidcSignInFailure(error);
            })
            .finally(() => {
                this.navigation = undefined;
            });
        return true;
    }

    /**
     * Offers the completed launch to the frame that opened this window. The frame takes it over only if it is signed in as well, which depends on whether the browser sends
     * the sign-in cookie to it, so the window waits for its answer and shows the content itself if none comes.
     *
     * @returns whether the frame took over the launch
     */
    private handOverToFrame(handle: string, launch: LtiLaunchResponse): Promise<boolean> {
        const opener = window.opener as Window | null;
        if (!opener || opener.closed) {
            return Promise.resolve(false);
        }
        return new Promise<boolean>((resolve) => {
            const onMessage = (event: MessageEvent) => {
                if (
                    event.origin === window.location.origin &&
                    event.source === opener &&
                    event.data?.type === LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE &&
                    event.data?.handle === handle
                ) {
                    finish(true);
                }
            };
            const timeout = setTimeout(() => finish(false), FRAME_HANDOVER_TIMEOUT_MS);
            const finish = (handedOver: boolean) => {
                clearTimeout(timeout);
                window.removeEventListener('message', onMessage);
                resolve(handedOver);
            };
            window.addEventListener('message', onMessage);
            const message: LtiOidcSignInCompletedMessage = { type: LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE, handle, launch };
            // Only a window of this origin receives the message, because it carries the ID token of the launch
            opener.postMessage(message, window.location.origin);
        });
    }

    private reportOidcSignInFailure(error: unknown): void {
        let reason = 'failed';
        if (error instanceof HttpErrorResponse && error.status === 403) {
            reason = 'emailMismatch';
        } else if (error instanceof HttpErrorResponse && error.status === 400) {
            reason = 'expired';
        } else {
            captureException(error);
        }
        this.alertService.error(`artemisApp.lti13.oidcSignIn.${reason}`);
        void this.router.navigate(['courses']);
    }

    /** Shows the launched content the way a launch does, and stores what the rest of the session needs of the launch. */
    private openLaunch(url: string, ltiIdToken: string, clientRegistrationId: string): Promise<boolean> {
        this.storage.store('ltiIdToken', ltiIdToken);
        this.storage.store('clientRegistrationId', clientRegistrationId);
        this.ltiService.setShownViaLti(true);
        this.ltiService.setMultiLaunch(new URL(url, window.location.origin).searchParams.get('isMultiLaunch') === 'true');
        this.injector.get(ThemeService).applyThemePreference(Theme.LIGHT);
        return this.router.navigateByUrl(url, { replaceUrl: true }).then((navigated) => {
            if (navigated) {
                this.storage.remove('previousUrl');
                this.storage.remove('state');
            }
            return navigated;
        });
    }

    private localTarget(target: string): string | undefined {
        if (typeof target !== 'string' || !target) {
            return undefined;
        }
        try {
            const url = new URL(target, window.location.origin);
            if (url.origin !== window.location.origin || url.username || url.password || !url.pathname.startsWith('/') || url.pathname.startsWith('//')) {
                return undefined;
            }
            return url.pathname + url.search + url.hash;
        } catch {
            return undefined;
        }
    }
}
