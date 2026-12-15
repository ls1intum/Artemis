import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AccountService } from 'app/core/auth/account.service';
import { WebauthnService } from 'app/account/user/settings/credentials/passkey-settings/webauthn.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { faArrowUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faArrowUpRightFromSquare';
import { faKey } from '@fortawesome/free-solid-svg-icons/faKey';
import { faLock } from '@fortawesome/free-solid-svg-icons/faLock';
import { Subscription } from 'rxjs';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';

@Component({
    selector: 'jhi-passkey-required',
    imports: [TranslateDirective, FaIconComponent, ButtonComponent, RouterLink, TumAetUiMessageComponent],
    templateUrl: './passkey-authentication-page.component.html',
})
export class PasskeyAuthenticationPageComponent implements OnInit, OnDestroy {
    private readonly router = inject(Router);
    private readonly route = inject(ActivatedRoute);
    private readonly webauthnService = inject(WebauthnService);
    private readonly alertService = inject(AlertService);
    protected readonly accountService = inject(AccountService);

    protected readonly faKey = faKey;
    protected readonly faLock = faLock;
    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;

    returnUrl: string | undefined = undefined;

    private routeSubscription?: Subscription;

    ngOnInit() {
        void this.initializeUserIdentity().then(() => {
            const redirectDirectlyIfUserIsAlreadyLoggedInWithPasskey = this.accountService.isUserLoggedInWithApprovedPasskey() && this.returnUrl;
            if (redirectDirectlyIfUserIsAlreadyLoggedInWithPasskey) {
                void this.router.navigateByUrl(this.returnUrl!);
            }
        });

        this.routeSubscription = this.route.queryParams.subscribe((params) => {
            this.returnUrl = params['returnUrl'] || '/sign-in';
        });
    }

    ngOnDestroy() {
        this.routeSubscription?.unsubscribe();
        // A sign-in with a passkey that still waits, e.g. for a sign-out, is not sent once the page is left.
        this.webauthnService.abortPendingCredentialRequest();
    }

    /**
     * Ensures the user identity is loaded from the server (important for page reloads)
     */
    private async initializeUserIdentity() {
        await this.accountService.identity();
    }

    async setupPasskey() {
        await this.webauthnService.addNewPasskey(this.accountService.userIdentity());
        this.alertService.success('artemisApp.userSettings.passkeySettingsPage.success.registration');
    }

    async signInWithPasskey() {
        try {
            await this.webauthnService.loginWithPasskey();
        } catch {
            // Error alerts are already handled inside loginWithPasskey().
            // User cancellation (NotAllowedError) is silently re-thrown — just stop here.
            return;
        }
        await this.accountService.identity(true);

        if (this.accountService.isUserLoggedInWithApprovedPasskey()) {
            this.redirectToOriginalUrlOrHome();
        } else {
            this.alertService.error('global.menu.admin.usedPasskeyIsNotSuperAdminApproved');
        }
    }

    redirectToOriginalUrlOrHome() {
        if (this.returnUrl) {
            void this.router.navigateByUrl(this.returnUrl);
        } else {
            void this.router.navigate(['/sign-in']);
        }
    }
}
