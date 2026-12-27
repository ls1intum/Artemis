import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { AccountService } from 'app/core/auth/account.service';
import { EXPECTED_AUTHENTICATION_CHALLENGE } from 'app/core/interceptor/auth-expired.interceptor';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { LtiService } from 'app/foundation/service/lti.service';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import {
    LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE,
    LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE,
    LtiLoginContinuationService,
    LtiOidcSignInCompletedMessage,
} from './lti-login-continuation.service';
import { LtiApi } from 'app/openapi/api/lti-api';
import { Lti13AuthenticationResponse } from 'app/openapi/model/lti13authentication-response';

/**
 * Where a launch in a frame stands with the sign-in through the identity provider, which runs in a separate window because identity providers refuse to be shown in a frame.
 */
type OidcSignInState = 'none' | 'required' | 'popupBlocked' | 'waiting' | 'continueInNewWindow';

/** How often the launch in a frame checks whether the sign-in window was closed before the sign-in completed. */
const SIGN_IN_WINDOW_CHECK_INTERVAL_MS = 500;

/** The launch answers with this challenge when the person has to sign in through the identity provider, which the launch handles itself. */
const isOidcSignInChallenge = (error: HttpErrorResponse) => !!(error.error as Lti13AuthenticationResponse | null)?.oidcSignInHandle;

@Component({
    selector: 'jhi-lti-exercise-launch',
    templateUrl: './lti13-exercise-launch.component.html',
    imports: [TranslateDirective, TumAetUiButtonDirective],
})
export class Lti13ExerciseLaunchComponent implements OnInit {
    private route = inject(ActivatedRoute);
    private ltiApi = inject(LtiApi);
    private accountService = inject(AccountService);
    private router = inject(Router);
    private sessionStorageService = inject(SessionStorageService);
    private ltiService = inject(LtiService);
    private themeService = inject(ThemeService);
    private loginContinuation = inject(LtiLoginContinuationService);
    private destroyRef = inject(DestroyRef);

    readonly isLaunching = signal(true);
    readonly oidcSignInState = signal<OidcSignInState>('none');

    private oidcSignInHandle?: string;
    private oidcSignInWindow?: Window;
    private oidcSignInWindowCheck?: ReturnType<typeof setInterval>;
    private destroyed = false;

    /**
     * perform an LTI launch with state and id_token query parameters
     */
    ngOnInit(): void {
        this.destroyRef.onDestroy(() => {
            this.destroyed = true;
            this.stopWatchingOidcSignInWindow();
        });
        this.sendRequest();
    }

    sendRequest(): void {
        const state = this.route.snapshot.queryParamMap.get('state');
        const idToken = this.route.snapshot.queryParamMap.get('id_token');

        if (!state || !idToken) {
            captureException('Required parameter for LTI launch missing');
            this.isLaunching.set(false);
            return;
        }

        this.loginContinuation.clearPendingLaunch();

        // The sign-in through the identity provider is handled here, so the challenge must not send the person to the sign-in page of Artemis
        const context = new HttpContext().set(EXPECTED_AUTHENTICATION_CHALLENGE, isOidcSignInChallenge);
        this.ltiApi.lti13AuthLogin(state, idToken, { context }).subscribe({
            next: (data) => {
                this.handleLtiLaunchSuccess(data);
            },
            error: (error) => {
                const oidcSignInHandle = (error.error as Lti13AuthenticationResponse | null)?.oidcSignInHandle;
                if (error.status === 401 && oidcSignInHandle) {
                    this.signInThroughIdentityProvider(oidcSignInHandle);
                } else if (error.status === 401) {
                    this.authenticateUserThenRedirect(error);
                } else {
                    this.handleLtiLaunchError();
                }
            },
        });
    }

    /**
     * The platform signs its people in through the identity provider, and the server keeps the launch until then. At the top level the browser goes to the identity provider
     * right away. In a frame, the sign-in needs a window of its own, which a browser only opens on a click, so the person is asked to start it.
     */
    signInThroughIdentityProvider(handle: string): void {
        // The server ended the session of any other account, because the launch is meant for somebody else
        if (this.accountService.isAuthenticated()) {
            this.accountService.authenticate(undefined);
        }
        if (!this.isInFrame()) {
            this.loginContinuation.startOidcSignIn(handle, false);
            return;
        }
        this.oidcSignInHandle = handle;
        this.isLaunching.set(false);
        this.oidcSignInState.set('required');
        const onMessage = (event: MessageEvent) => this.onOidcSignInMessage(event);
        window.addEventListener('message', onMessage);
        this.destroyRef.onDestroy(() => window.removeEventListener('message', onMessage));
    }

    /** Opens the window in which the person signs in. It completes the launch and hands it back to this frame, see {@link LtiLoginContinuationService}. */
    openOidcSignInWindow(): void {
        if (!this.oidcSignInHandle) {
            return;
        }
        const signInUrl = new URL('/lti/oidc-sign-in', window.location.origin);
        signInUrl.searchParams.set('handle', this.oidcSignInHandle);
        // The window must keep its opener, which receives the completed launch
        const signInWindow = window.open(signInUrl.toString(), '_blank');
        if (!signInWindow) {
            this.oidcSignInState.set('popupBlocked');
            return;
        }
        this.oidcSignInWindow = signInWindow;
        this.oidcSignInState.set('waiting');
        this.watchOidcSignInWindow(signInWindow);
    }

    /** Offers the sign-in again if the person closes its window before the sign-in completed the launch. */
    private watchOidcSignInWindow(signInWindow: Window): void {
        this.stopWatchingOidcSignInWindow();
        this.oidcSignInWindowCheck = setInterval(() => {
            if (!signInWindow.closed) {
                return;
            }
            this.stopWatchingOidcSignInWindow();
            if (this.oidcSignInState() === 'waiting') {
                this.oidcSignInWindow = undefined;
                this.oidcSignInState.set('required');
            }
        }, SIGN_IN_WINDOW_CHECK_INTERVAL_MS);
    }

    private stopWatchingOidcSignInWindow(): void {
        clearInterval(this.oidcSignInWindowCheck);
        this.oidcSignInWindowCheck = undefined;
    }

    /**
     * Takes over the launch that the sign-in window completed. This frame shows the content only if it is signed in as well: the browser may keep the sign-in cookie from a
     * frame of another site, and the sign-in window then shows the content itself.
     */
    private onOidcSignInMessage(event: MessageEvent): void {
        const message = event.data as LtiOidcSignInCompletedMessage | undefined;
        if (
            event.origin !== window.location.origin ||
            !this.oidcSignInWindow ||
            event.source !== this.oidcSignInWindow ||
            message?.type !== LTI_OIDC_SIGN_IN_COMPLETED_MESSAGE ||
            message.handle !== this.oidcSignInHandle
        ) {
            return;
        }
        const signInWindow = this.oidcSignInWindow;
        // The window has completed the launch, so it stays open from now on: either it shows the content itself or this frame closes it
        this.stopWatchingOidcSignInWindow();
        void this.accountService.identity(true).then((user) => {
            // The person may have left the launch page in the meantime, and the launch must not take them back to its content
            if (this.destroyed) {
                return;
            }
            if (!user) {
                this.oidcSignInState.set('continueInNewWindow');
                return;
            }
            signInWindow.postMessage({ type: LTI_OIDC_SIGN_IN_CONTINUED_MESSAGE, handle: message.handle }, window.location.origin);
            this.oidcSignInState.set('none');
            this.isLaunching.set(true);
            this.handleLtiLaunchSuccess(message.launch);
        });
    }

    private isInFrame(): boolean {
        try {
            return window.self !== window.top;
        } catch {
            // A frame of another origin cannot read the top window
            return true;
        }
    }

    authenticateUserThenRedirect(error: HttpErrorResponse): void {
        // Without a body the server refused the launch, so signing in would not continue it.
        if (!error.error) {
            this.handleLtiLaunchError();
            return;
        }
        const loginName = error.headers.get('ltiSuccessLoginRequired');
        void this.accountService.identity().then((user) => {
            if (user) {
                this.redirectUserToTargetLink(error);
            } else {
                if (loginName) {
                    this.accountService.setPrefilledUsername(loginName);
                }
                this.redirectUserToLoginThenTargetLink(error);
            }
        });
    }

    redirectUserToTargetLink(data: HttpErrorResponse): void {
        // A 401 carries the same body as a successful launch: the user has to sign in before it continues.
        const errorBody = data.error as Lti13AuthenticationResponse;
        const ltiIdToken = errorBody['ltiIdToken'];
        const clientRegistrationId = errorBody['clientRegistrationId'];

        this.storeLtiSessionData(ltiIdToken, clientRegistrationId);

        const targetLinkUri = errorBody['targetLinkUri'];
        if (!targetLinkUri) {
            captureException('No LTI targetLinkUri received for a launch that requires sign-in');
            this.handleLtiLaunchError();
            return;
        }
        // Redirect to target link since the user is already logged in
        this.replaceWindowLocationWrapper(targetLinkUri);
    }

    redirectUserToLoginThenTargetLink(error: HttpErrorResponse): void {
        const body = error.error as Lti13AuthenticationResponse;
        // prepare rejects and reports a missing value.
        if (!this.loginContinuation.prepare(body.targetLinkUri ?? '', body.ltiIdToken ?? '', body.clientRegistrationId ?? '')) {
            this.handleLtiLaunchError();
            return;
        }
        // Home owns the continuation after authentication, including a full-page identity-provider round trip.
        void this.router.navigate(['/sign-in']);
    }

    handleLtiLaunchSuccess(data: Lti13AuthenticationResponse): void {
        const targetLinkUri = data.targetLinkUri;
        const ltiIdToken = data.ltiIdToken;
        const clientRegistrationId = data.clientRegistrationId;

        this.sessionStorageService.remove('state');
        this.storeLtiSessionData(ltiIdToken, clientRegistrationId);

        if (targetLinkUri) {
            this.replaceWindowLocationWrapper(targetLinkUri);
        } else {
            this.isLaunching.set(false);
            captureException('No LTI targetLinkUri received for a successful launch');
        }
    }

    handleLtiLaunchError(): void {
        this.sessionStorageService.remove('state');
        this.isLaunching.set(false);
    }

    storeLtiSessionData(ltiIdToken: string | undefined, clientRegistrationId: string | undefined): void {
        if (!ltiIdToken) {
            captureException(new Error('LTI ID token required to store session data.'));
            return;
        }

        if (!clientRegistrationId) {
            captureException(new Error('LTI client registration ID required to store session data.'));
            return;
        }

        try {
            this.sessionStorageService.store<string>('ltiIdToken', ltiIdToken);
            this.sessionStorageService.store<string>('clientRegistrationId', clientRegistrationId);
        } catch (error) {
            captureException('Failed to store session data: ' + String(error));
        }
    }

    replaceWindowLocationWrapper(url: string): void {
        this.ltiService.setShownViaLti(true);
        this.themeService.applyThemePreference(Theme.LIGHT);

        let path;
        const queryParams: { [key: string]: string } = {};

        if (url === '/lti/select-course') {
            path = url;
        } else {
            const urlObj = new URL(url);
            if (urlObj.searchParams.get('isMultiLaunch') === 'true') {
                this.ltiService.setMultiLaunch(true);
            }

            path = urlObj.pathname;
            urlObj.searchParams.forEach((value, key) => {
                queryParams[key] = value;
            });
        }

        void this.router.navigate([path], { queryParams: queryParams, replaceUrl: true });
    }
}
