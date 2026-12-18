import { HttpErrorResponse, HttpStatusCode } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { WebauthnApiService } from 'app/account/user/settings/credentials/passkey-settings/webauthn-api.service';
import { decodeBase64url } from 'app/foundation/util/base64.util';
import { InvalidCredentialError } from 'app/account/user/settings/credentials/passkey-settings/entities/errors/invalid-credential.error';
import {
    getLoginCredentialWithGracefullyHandlingAuthenticatorIssues,
    getRegistrationCredentialWithGracefullyHandlingAuthenticatorIssues,
} from 'app/account/user/settings/credentials/passkey-settings/util/credential.util';
import { AlertService } from 'app/foundation/service/alert.service';
import { User } from 'app/account/user/user.model';
import { createCredentialOptions } from 'app/account/user/settings/credentials/passkey-settings/util/credential-option.util';
import { getOS } from 'app/foundation/util/os-detector.util';
import { UserAbortedPasskeyCreationError } from 'app/account/user/settings/credentials/passkey-settings/entities/errors/user-aborted-passkey-creation.error';
import { InvalidStateError } from 'app/account/user/settings/credentials/passkey-settings/entities/errors/invalid-state.error';
import { AccountService } from 'app/core/auth/account.service';
import { LoginService, SignInCancelledError, SignOutPendingError } from 'app/core/login/login.service';
import { PasskeyAbortError } from 'app/account/user/settings/credentials/passkey-settings/entities/errors/passkey-abort.error';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

/**
 * Should be aligned and a bit lower than DistributedPublicKeyCredentialRequestOptionsRepository#AUTH_OPTIONS_TIME_TO_LIVE_SECONDS
 * As the interval is 5 minutes there currently, until the challenge expires we refresh the challenge every 4m45s.
 */
const CONDITIONAL_MEDIATION_REFRESH_INTERVAL_MS = 4 * 60 * 1000 + 45 * 1000;

@Service()
export class WebauthnService {
    private readonly alertService = inject(AlertService);
    private readonly accountService = inject(AccountService);
    private readonly loginService = inject(LoginService);
    private readonly webauthnApiService = inject(WebauthnApiService);

    private authAbortController = new AbortController();

    /**
     * Tracks the in-flight credential request (HTTP fetch + navigator.credentials.get)
     * to prevent overlapping requests. Only one navigator.credentials.get() can be
     * active per origin, so we must wait for the previous one to fully resolve/reject
     * before starting a new one.
     */
    private pendingCredentialRequest: Promise<unknown> | undefined;

    /**
     * Prevents infinite retry loops when re-enabling passkey autocomplete after a user cancellation.
     */
    private isRetryingConditionalMediation = false;

    /**
     * Callback invoked once `navigator.credentials.get()` has been called for conditional
     * mediation. This allows the caller (e.g., the login component) to re-focus the username
     * field so the browser shows the passkey autofill dropdown.
     */
    private onConditionalMediationActive: (() => void) | undefined;
    private conditionalMediationActiveCallback: (() => void) | undefined;
    private conditionalMediationSuccessCallback: (() => void) | undefined;
    private conditionalMediationRefreshIntervalId: ReturnType<typeof setInterval> | undefined;

    /**
     * Aborts any pending credential request (e.g., a conditional mediation request)
     * and prepares a fresh AbortController for the next request.
     *
     * Only one `navigator.credentials.get()` call can be active at a time per origin.
     * This must be called before starting a new credential request.
     */
    abortPendingCredentialRequest(): void {
        this.authAbortController.abort(new PasskeyAbortError());
        this.authAbortController = new AbortController();
    }

    /**
     * Starts conditional mediation so that the browser shows passkey suggestions
     * in the username/password autocomplete dropdown.
     *
     * This is managed at the service level (not the component level) to avoid
     * lifecycle issues when the HomeComponent is destroyed and recreated during
     * logout navigation. The service ensures only one conditional mediation
     * request is active at a time and refreshes the background challenge before
     * the server-side challenge TTL (5 minutes) expires.
     *
     * @param onSuccess callback invoked when the user selects a passkey and login succeeds
     */
    startConditionalMediation(onSuccess: () => void, onMediationActive?: () => void): void {
        this.stopConditionalMediation();
        this.isRetryingConditionalMediation = false;
        this.conditionalMediationSuccessCallback = onSuccess;
        this.conditionalMediationActiveCallback = onMediationActive;
        void this.runConditionalMediation();
        this.startConditionalMediationRefreshTimer();
    }

    /**
     * Stops any active conditional mediation request.
     * Safe to call even if no conditional mediation is active.
     */
    stopConditionalMediation(): void {
        this.stopConditionalMediationRefreshTimer();
        this.abortPendingCredentialRequest();
        this.isRetryingConditionalMediation = false;
        this.onConditionalMediationActive = undefined;
        this.conditionalMediationActiveCallback = undefined;
        this.conditionalMediationSuccessCallback = undefined;
    }

    /**
     * Retrieves a credential from the authenticator.
     *
     * Waits for any pending credential request (including `navigator.credentials.get()`)
     * to fully resolve or reject before starting a new one, because only one
     * `navigator.credentials.get()` can be active per origin.
     *
     * Captures the abort signal before any async work so that an abort during the
     * HTTP fetch still correctly cancels the subsequent `navigator.credentials.get()`.
     *
     * @param isConditional when true, uses conditional mediation (required for passkey autofill).
     *        The browser will show passkey suggestions in the username/password autocomplete dropdown
     *        and the returned promise will stay pending until the user selects a passkey.
     * @returns the credential or undefined if no credential was selected
     */
    async getCredential(isConditional: boolean = false): Promise<PublicKeyCredential | undefined> {
        // Capture the abort signal BEFORE any async work. If abortPendingCredentialRequest()
        // is called while getAuthenticationOptions() is in-flight, it replaces authAbortController
        // with a fresh one. Reading this.authAbortController.signal after the await would get the
        // new (non-aborted) signal, creating a dangling navigator.credentials.get() that nobody
        // can cancel. By capturing up front, the abort correctly propagates.
        const signal = this.authAbortController.signal;

        // Wait for any previous credential request to fully complete/abort.
        // This prevents overlapping navigator.credentials.get() calls which
        // browsers reject (only one can be active per origin).
        if (this.pendingCredentialRequest) {
            await this.pendingCredentialRequest.catch(() => {});
        }

        const credentialPromise = this.doGetCredential(signal, isConditional);
        this.pendingCredentialRequest = credentialPromise;

        try {
            return await credentialPromise;
        } finally {
            this.pendingCredentialRequest = undefined;
        }
    }

    async addNewPasskey(user: User | undefined) {
        try {
            if (!user) {
                // noinspection ExceptionCaughtLocallyJS - intended to be caught locally
                throw new Error('User or Username is not defined');
            }
            const registrationOptions = await this.webauthnApiService.getRegistrationOptions();
            const credentialOptions = createCredentialOptions(registrationOptions, user);

            const authenticatorCredential = await navigator.credentials.create({
                publicKey: credentialOptions,
            });
            const credential = getRegistrationCredentialWithGracefullyHandlingAuthenticatorIssues(authenticatorCredential ?? undefined);

            await this.webauthnApiService.registerPasskey({
                publicKey: {
                    credential: credential,
                    label: `${user.email} - ${getOS()}`,
                },
            });

            // Guarding on the current identity is a behaviour fix: the previous `{ ...userIdentity(), … }` spread
            // produced a bogus User carrying only these two fields when no one was signed in.
            this.accountService.userIdentity.update((currentUserIdentity) =>
                currentUserIdentity ? cloneWith(currentUserIdentity, { askToSetupPasskey: false, internal: currentUserIdentity.internal ?? false }) : currentUserIdentity,
            );
        } catch (error) {
            const domError = error as DOMException;
            // A standard DOMException's name uniquely determines its (deprecated) legacy `code`, so matching on
            // `name` alone is equivalent to also checking `code` — and avoids the deprecated DOMException.code API.
            const userPressedCancelInPasskeyCreationDialog = domError.name === UserAbortedPasskeyCreationError.name;
            if (userPressedCancelInPasskeyCreationDialog) {
                return;
            }

            if (error instanceof InvalidCredentialError) {
                this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.invalidCredential');
            } else if (domError.name === InvalidStateError.name) {
                this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.passkeyAlreadyRegistered');
            } else {
                this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.registration');
            }

            throw error;
        }
    }

    /**
     * Logs in a user using passkey authentication.
     *
     * @param isConditional when true, uses conditional mediation for passkey autofill
     * @throws InvalidCredentialError if the credential is invalid
     * @throws Error for other authentication errors
     */
    async loginWithPasskey(isConditional: boolean = false) {
        try {
            if (!isConditional) {
                this.stopConditionalMediation();
            }
            // Aborted when the application cancels this attempt, e.g. because the sign-in page was left; see abortPendingCredentialRequest.
            const cancelled = this.authAbortController.signal;
            const authenticatorCredential = await this.getCredential(isConditional);

            if (!authenticatorCredential || authenticatorCredential.type !== 'public-key') {
                // noinspection ExceptionCaughtLocallyJS - intended to be caught locally
                throw new InvalidCredentialError();
            }

            const credential = getLoginCredentialWithGracefullyHandlingAuthenticatorIssues(authenticatorCredential);
            if (!credential) {
                // noinspection ExceptionCaughtLocallyJS - intended to be caught locally
                throw new InvalidCredentialError();
            }

            // The answer to a sign-out that is still under way expires the cookie that this sign-in sets, so it has to arrive first. A sign-in by another
            // method that waits for it is not sent once the user chose the passkey.
            try {
                await this.loginService.readyToSignIn(cancelled);
            } catch (waitError) {
                if (waitError instanceof SignInCancelledError) {
                    // The attempt was cancelled while it waited, so the credential is not sent: the user went elsewhere, e.g. to the registration, or
                    // chose another way to sign in.
                    // noinspection ExceptionCaughtLocallyJS - intended to be caught locally
                    throw new PasskeyAbortError();
                }
                throw waitError;
            }
            await this.webauthnApiService.loginWithPasskey(credential);
            // The session of the account that signed in here begins now, whatever the client was doing with the session before it.
            this.loginService.signedIn();
            await this.accountService.identity(true);
        } catch (error) {
            if (error instanceof PasskeyAbortError) {
                // The application cancelled the attempt itself, so there is nothing to report.
                throw error;
            }
            if (isConditional && this.isConditionalMediationAbortError(error)) {
                // Abort/cancel errors during conditional mediation are expected
                // (e.g., user dismissed autofill, or we aborted to start a modal request).
                // Let the caller decide how to handle them.
                throw error;
            }
            if (this.isUserCancelledPasskeyError(error)) {
                // User cancelled the authenticator dialog (e.g., closed the passkey prompt).
                // No error alert needed — just re-throw so callers can handle it.
                throw error;
            }
            if (error instanceof SignOutPendingError) {
                // The credential was not sent; signing in again a moment later works.
                this.alertService.addErrorAlert('login.messages.error.signOutPending');
                throw error;
            }
            if (error instanceof InvalidCredentialError) {
                this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.invalidCredential');
            } else if ((error as HttpErrorResponse).status === HttpStatusCode.Forbidden) {
                this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.loginDeactivated');
            } else if ((error as HttpErrorResponse).status === HttpStatusCode.NotFound) {
                this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.noPasskeyFound');
            } else {
                this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.login');
            }
            if (!isConditional) {
                // A conditional flow is reported by its caller, with the context of the autofill.
                this.reportFailure(error);
            }
            throw error;
        }
    }

    /**
     * Runs the conditional mediation flow: calls loginWithPasskey(true) and handles
     * all expected errors (aborts, user cancellations) internally.
     * Retries once after user cancellation (NotAllowedError) so the browser
     * re-shows passkey suggestions.
     */
    private async runConditionalMediation(): Promise<void> {
        const onSuccess = this.conditionalMediationSuccessCallback;
        if (!onSuccess) {
            return;
        }

        this.onConditionalMediationActive = this.conditionalMediationActiveCallback;

        try {
            await this.loginWithPasskey(true);
            onSuccess();
            this.isRetryingConditionalMediation = false;
        } catch (error) {
            this.handleConditionalMediationError(error);
        }
    }

    /**
     * Handles errors from the conditional mediation passkey flow.
     * Silently ignores abort errors from our own AbortController.
     * Re-enables autocomplete after user cancellation (once, to prevent infinite loops).
     */
    private handleConditionalMediationError(error: unknown): void {
        if (error instanceof PasskeyAbortError) {
            return;
        }

        if (error instanceof DOMException && error.name === 'AbortError') {
            return;
        }

        if (this.isUserCancelledPasskeyError(error) && !this.isRetryingConditionalMediation) {
            this.isRetryingConditionalMediation = true;
            void this.runConditionalMediation();
            return;
        }

        this.reportFailure(error, new Error('Passkey autocomplete error', { cause: error }));
    }

    /**
     * Reports the failure of a passkey flow. When the browser or the system of the user ended the flow, nothing in the application can change that, so it is reported as
     * information only: the user dismissed the dialog or it timed out (`NotAllowedError`), the browser could not reach a passkey provider or does not support the request
     * (`NotSupportedError`), or the application replaced the request itself (`PasskeyAbortError` and `AbortError`).
     *
     * @param failure the error that ended the flow
     * @param report what is reported, the failure itself unless it is wrapped to add context
     */
    private reportFailure(failure: unknown, report: unknown = failure): void {
        const endedByBrowserOrSystem =
            failure instanceof PasskeyAbortError || (failure instanceof DOMException && ['NotAllowedError', 'NotSupportedError', 'AbortError'].includes(failure.name));
        if (endedByBrowserOrSystem) {
            captureException(report, { severity: 'INFO' });
        } else {
            captureException(report);
        }
    }

    private isUserCancelledPasskeyError(error: unknown): boolean {
        return error instanceof DOMException && error.name === 'NotAllowedError';
    }

    /**
     * Checks whether the error is an expected abort or cancellation during conditional mediation.
     * These errors should not trigger user-visible error alerts.
     */
    private isConditionalMediationAbortError(error: unknown): boolean {
        if (error instanceof PasskeyAbortError) {
            return true;
        }
        if (error instanceof DOMException) {
            return error.name === 'AbortError' || error.name === 'NotAllowedError';
        }
        return false;
    }

    /**
     * Refreshes conditional mediation before the 5-minute challenge expires by
     * aborting the current background request and starting a fresh one.
     */
    private refreshConditionalMediation(): void {
        if (!this.conditionalMediationSuccessCallback) {
            return;
        }

        this.isRetryingConditionalMediation = false;
        this.abortPendingCredentialRequest();
        void this.runConditionalMediation();
    }

    private startConditionalMediationRefreshTimer(): void {
        this.stopConditionalMediationRefreshTimer();
        this.conditionalMediationRefreshIntervalId = setInterval(() => {
            this.refreshConditionalMediation();
        }, CONDITIONAL_MEDIATION_REFRESH_INTERVAL_MS);
    }

    private stopConditionalMediationRefreshTimer(): void {
        if (!this.conditionalMediationRefreshIntervalId) {
            return;
        }

        clearInterval(this.conditionalMediationRefreshIntervalId);
        this.conditionalMediationRefreshIntervalId = undefined;
    }

    /**
     * Performs the actual credential retrieval (HTTP fetch + navigator.credentials.get).
     * Separated from getCredential() so the full promise can be tracked.
     */
    private async doGetCredential(signal: AbortSignal, isConditional: boolean): Promise<PublicKeyCredential | undefined> {
        const publicKeyCredentialOptions = await this.webauthnApiService.getAuthenticationOptions();

        const assertionOptions: PublicKeyCredentialRequestOptions = {
            challenge: decodeBase64url(publicKeyCredentialOptions.challenge),
            timeout: publicKeyCredentialOptions.timeout,
            rpId: publicKeyCredentialOptions.rpId,
            allowCredentials: publicKeyCredentialOptions.allowCredentials
                ? publicKeyCredentialOptions.allowCredentials.map((credential) => {
                      return {
                          type: credential.type,
                          id: decodeBase64url(credential.id),
                          transports: credential.transports,
                      };
                  })
                : undefined,
            userVerification: publicKeyCredentialOptions.userVerification,
            extensions: publicKeyCredentialOptions.extensions,
        };

        const credentialRequestOptions: CredentialRequestOptions = {
            publicKey: assertionOptions,
            signal,
            // An explicitly undefined dictionary member is treated as absent by WebIDL, so this is equivalent to
            // the conditional spread it replaces.
            mediation: isConditional ? 'conditional' : undefined,
        };

        const credentialPromise = navigator.credentials.get(credentialRequestOptions);

        // Notify that conditional mediation is now active so the caller can
        // re-trigger the autofill UI (e.g., by re-focusing the username field).
        if (isConditional && this.onConditionalMediationActive) {
            const callback = this.onConditionalMediationActive;
            this.onConditionalMediationActive = undefined;
            callback();
        }

        const credential = (await credentialPromise) ?? undefined;
        return credential as PublicKeyCredential | undefined;
    }
}
