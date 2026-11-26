import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { User } from 'app/account/user/user.model';
import { AccountService } from 'app/core/auth/account.service';
import { Subscription, tap } from 'rxjs';
import { faTrash } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiButtonDirective, TumAetUiTableDirective } from '@tumaet/ui-angular';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { CopyToClipboardButtonComponent } from 'app/shared-ui/components/buttons/copy-to-clipboard-button/copy-to-clipboard-button.component';

@Component({
    selector: 'jhi-vcs-access-tokens-settings',
    templateUrl: './vcs-access-tokens-settings.component.html',
    imports: [
        TranslateDirective,
        FaIconComponent,
        DeleteButtonDirective,
        TumAetUiButtonDirective,
        TumAetUiTableDirective,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        CopyToClipboardButtonComponent,
    ],
})
export class VcsAccessTokensSettingsComponent implements OnInit, OnDestroy {
    private accountService = inject(AccountService);
    private alertService = inject(AlertService);

    protected readonly faTrash = faTrash;

    // `equal: () => false` so re-setting the same reference emits after the token fields are assigned in place.
    readonly currentUser = signal<User | undefined>(undefined, { equal: () => false });

    private authStateSubscription!: Subscription; // assigned in ngOnInit(), before ngOnDestroy() unsubscribes

    ngOnInit() {
        this.authStateSubscription = this.accountService
            .getAuthenticationState()
            .pipe(
                tap((user: User | undefined) => {
                    this.currentUser.set(user);
                    return user;
                }),
            )
            .subscribe();
    }

    ngOnDestroy(): void {
        this.authStateSubscription.unsubscribe();
    }

    deleteVcsAccessToken() {
        this.accountService.deleteUserVcsAccessToken().subscribe({
            next: () => {
                this.clearRevokedToken();
                this.alertService.success('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteSuccess');
            },
            error: () => {
                this.alertService.error('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteFailure');
            },
        });
    }

    clearRevokedToken(): void {
        const current = this.currentUser();
        if (current) {
            current.vcsAccessTokenExpiryDate = undefined;
            current.vcsAccessToken = undefined;
            this.currentUser.set(current);
        }
    }
}
