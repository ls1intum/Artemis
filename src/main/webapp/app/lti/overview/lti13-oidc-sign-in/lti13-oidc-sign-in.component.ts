import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { LtiLoginContinuationService } from 'app/lti/overview/lti13-exercise-launch/lti-login-continuation.service';

/**
 * Opened by a launch in a frame to sign in through the identity provider, which refuses to be shown in a frame. After the sign-in, the home page of this window completes
 * the launch and hands it back to the frame, see {@link LtiLoginContinuationService}.
 */
@Component({
    selector: 'jhi-lti13-oidc-sign-in',
    templateUrl: './lti13-oidc-sign-in.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [TranslateDirective],
})
export class Lti13OidcSignInComponent implements OnInit {
    private readonly route = inject(ActivatedRoute);
    private readonly loginContinuation = inject(LtiLoginContinuationService);

    readonly failed = signal(false);

    ngOnInit(): void {
        const handle = this.route.snapshot.queryParamMap.get('handle');
        if (!handle) {
            this.failed.set(true);
            return;
        }
        this.loginContinuation.startOidcSignIn(handle, true);
    }
}
