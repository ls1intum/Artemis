import { Service, inject } from '@angular/core';
import { Location } from '@angular/common';
import { AccountService } from 'app/core/auth/account.service';
import { LoginService } from 'app/core/login/login.service';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';
import { PublicUserJwtApi } from 'app/openapi/api/public-user-jwt-api';
import { Login } from 'app/openapi/model/login';

/**
 * The ways to sign in. Only the sign-in page needs them, so they are apart from {@link LoginService}, which every page loads for the logout.
 * Do not inject this service into a part that every page loads.
 */
@Service()
export class SignInService {
    private readonly accountService = inject(AccountService);
    private readonly publicUserJwtApi = inject(PublicUserJwtApi);
    private readonly loginService = inject(LoginService);
    private readonly ltiLoginContinuation = inject(LtiLoginContinuationService);
    private readonly location = inject(Location);

    /**
     * Login the user with the given credentials.
     * @param credentials the login or email address, the password, and whether to remember the user
     */
    login(credentials: Login) {
        return new Promise<void>((resolve, reject) => {
            this.publicUserJwtApi.authenticate(credentials).subscribe({
                next: () => {
                    void this.accountService.identity(true).then(() => {
                        resolve();
                    });
                },
                error: (err) => {
                    this.ltiLoginContinuation.preserveForLoginRetry(() => this.loginService.logout(false));
                    this.loginService.logoutWasForceful = false;
                    reject(err);
                },
            });
        });
    }

    /**
     * Login the user with SAML2.
     * @param rememberMe whether or not to remember the user
     */
    loginSAML2(rememberMe: boolean) {
        return new Promise<void>((resolve, reject) => {
            this.publicUserJwtApi.authorizeSAML(rememberMe.toString()).subscribe({
                next: () => {
                    void this.accountService.identity(true).then(() => {
                        resolve();
                    });
                },
                error: (err) => {
                    this.ltiLoginContinuation.preserveForLoginRetry(() => this.loginService.logout(false));
                    this.loginService.logoutWasForceful = false;
                    reject(err);
                },
            });
        });
    }

    /**
     * Login the user with OIDC.
     * @param rememberMe whether or not to remember the user
     */
    loginOIDC(rememberMe: boolean): Promise<void> {
        return new Promise<void>((resolve, reject) => {
            try {
                const isRememberMeEnabled = rememberMe === true ? 'true' : 'false';
                window.location.href = window.location.origin + this.location.prepareExternalUrl(`/oauth2/authorization/oidc?rememberMe=${isRememberMeEnabled}`);
                resolve();
            } catch (err) {
                this.loginService.logoutWasForceful = false;
                reject(err);
            }
        });
    }
}
