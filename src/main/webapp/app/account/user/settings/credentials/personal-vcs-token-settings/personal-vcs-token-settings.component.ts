import { Component, computed, inject } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';

/**
 * Shows the deprecation notice of the personal VCS access token and lets the user revoke a token that still exists.
 * New personal tokens cannot be created any more; student and staff git tokens replace them.
 */
@Component({
    selector: 'jhi-personal-vcs-token-settings',
    templateUrl: './personal-vcs-token-settings.component.html',
    imports: [
        TranslateDirective,
        FaIconComponent,
        DeleteButtonDirective,
        TumAetUiButtonDirective,
        TumAetUiEmptyStateComponent,
        TumAetUiTableDirective,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
    ],
})
export class PersonalVcsTokenSettingsComponent {
    private accountService = inject(AccountService);
    private alertService = inject(AlertService);

    protected readonly faTrash = faTrash;

    readonly currentUser = this.accountService.userIdentity;
    /** The server only sends the expiry date of the personal token, which is set exactly when the user still has one (even an expired one). */
    readonly hasPersonalToken = computed(() => !!this.currentUser()?.vcsAccessTokenExpiryDate);

    deleteVcsAccessToken() {
        this.accountService.deleteUserVcsAccessToken().subscribe({
            next: () => {
                this.alertService.success('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteSuccess');
            },
            error: () => {
                this.alertService.error('artemisApp.userSettings.vcsAccessTokensSettingsPage.deleteFailure');
            },
        });
    }
}
