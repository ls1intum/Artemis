import { inject } from '@angular/core';
import { Router, UrlTree } from '@angular/router';
import { AccountService } from 'app/core/auth/account.service';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';

/**
 * Guards the landing page, which only users who are not signed in see. Identity is already resolved by the APP_INITIALIZER, so it is checked synchronously. When returning
 * from a SAML2 identity provider, the initializer also completes the second-step JWT exchange before this guard runs, so no SAML-specific branch is needed here.
 *
 * An OIDC sign-in returns to the root. When it was started for an LTI launch, the sign-in page takes over, because it completes the launch, see
 * {@link LtiLoginContinuationService}. Every other signed-in user goes to the course overview.
 */
export const landingRouteGuard = (): boolean | UrlTree => {
    const router = inject(Router);
    if (!inject(AccountService).userIdentity()) {
        return true;
    }
    if (inject(LtiLoginContinuationService).hasPendingLaunch()) {
        return router.parseUrl('/sign-in');
    }
    return router.parseUrl('/courses');
};
