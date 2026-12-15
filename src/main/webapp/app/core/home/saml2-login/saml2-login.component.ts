import { Component, DestroyRef, OnInit, inject, input } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { LoginService, SignOutPendingError } from 'app/core/login/login.service';
import { Saml2Config } from 'app/core/home/saml2-login/saml2.config';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';

@Component({
    selector: 'jhi-saml2-login',
    templateUrl: './saml2-login.component.html',
    imports: [TumAetUiButtonDirective],
})
export class Saml2LoginComponent implements OnInit {
    private readonly loginService = inject(LoginService);
    private readonly eventManager = inject(EventManager);
    private readonly alertService = inject(AlertService);
    private readonly destroyRef = inject(DestroyRef);

    /** Aborted when the page is left, which cancels a sign-in that still waits for a sign-out. */
    private readonly signInCancellation = new AbortController();

    readonly rememberMe = input(true);
    readonly acceptedTerms = input(false);
    readonly saml2Profile = input.required<Saml2Config>();

    ngOnInit(): void {
        this.destroyRef.onDestroy(() => this.signInCancellation.abort());
        // If SAML2 flow was started, retry login.
        if (document.cookie.indexOf('SAML2flow=') >= 0) {
            // remove cookie
            document.cookie = 'SAML2flow=; expires=Thu, 01 Jan 1970 00:00:00 UTC; path=/; SameSite=Lax;';
            this.loginSAML2();
        }
    }

    loginSAML2() {
        this.loginService
            .loginSAML2(this.rememberMe(), this.signInCancellation.signal)
            .then(() => {
                this.eventManager.broadcast({
                    name: 'authenticationSuccess',
                    content: 'Sending Authentication Success',
                });
            })
            .catch((error: HttpErrorResponse) => {
                if (error instanceof SignOutPendingError) {
                    // Not sent, because a sign-out had no answer yet; signing in again a moment later works.
                    this.alertService.error('login.messages.error.signOutPending');
                } else if (error.status === 401) {
                    // (re)set cookie. path=/ matches the deletion in ngOnInit and APP_INITIALIZER so the
                    // cookie can be reliably cleared from the document root after the IdP round-trip.
                    document.cookie = 'SAML2flow=true; max-age=120; path=/; SameSite=Lax;';
                    // arbitrary by SAML2 HTTP Filter Chain secured URL
                    window.location.replace('/saml2/authenticate');
                } else if (error.status === 403) {
                    // for example if user was disabled
                    let message = 'Forbidden';
                    const details = error.headers.get('X-artemisApp-error');
                    if (details?.startsWith('home.errors.')) {
                        // a translation key, e.g. for an account with a password of its own
                        message = details;
                    } else if (details) {
                        message += ': ' + details;
                    }
                    this.alertService.warning(message);
                }
            });
    }
}
