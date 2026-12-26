import { Component, inject, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { faBolt } from '@fortawesome/free-solid-svg-icons/faBolt';
import { faFingerprint } from '@fortawesome/free-solid-svg-icons/faFingerprint';
import { faKey } from '@fortawesome/free-solid-svg-icons/faKey';
import { faLock } from '@fortawesome/free-solid-svg-icons/faLock';
import { faShieldHalved } from '@fortawesome/free-solid-svg-icons/faShieldHalved';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { AlertService } from 'app/foundation/service/alert.service';
import { EARLIEST_SETUP_PASSKEY_REMINDER_DATE_LOCAL_STORAGE_KEY, LocalStorageService } from 'app/foundation/service/local-storage.service';
import { WebauthnService } from 'app/account/user/settings/credentials/passkey-settings/webauthn.service';
import { AccountService } from 'app/core/auth/account.service';
import { UserNudgeCoordinatorService } from 'app/core/user-nudges/user-nudge-coordinator.service';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';

@Component({
    selector: 'jhi-setup-passkey-nudge-dialog',
    imports: [TranslateDirective, FontAwesomeModule, TumAetUiDialogComponent, TumAetUiButtonComponent, TranslatePipe],
    templateUrl: './setup-passkey-nudge-dialog.component.html',
})
export class SetupPasskeyNudgeDialogComponent {
    private readonly webauthnService = inject(WebauthnService);
    private readonly alertService = inject(AlertService);
    private readonly accountService = inject(AccountService);
    private readonly localStorageService = inject(LocalStorageService);
    private readonly userNudgeCoordinatorService = inject(UserNudgeCoordinatorService);

    protected readonly faKey = faKey;
    protected readonly faShieldHalved = faShieldHalved;
    protected readonly faFingerprint = faFingerprint;
    protected readonly faBolt = faBolt;
    protected readonly faLock = faLock;

    readonly visible = signal(true);

    async setupPasskey() {
        await this.webauthnService.addNewPasskey(this.accountService.userIdentity());
        this.alertService.success('artemisApp.userSettings.passkeySettingsPage.success.registration');
        this.closeModal();
    }

    remindMeIn30Days() {
        const currentDate = new Date();
        const futureDate = new Date(currentDate.setDate(currentDate.getDate() + 30));
        this.localStorageService.store<Date>(EARLIEST_SETUP_PASSKEY_REMINDER_DATE_LOCAL_STORAGE_KEY, futureDate);
        this.closeModal();
    }

    closeModal(): void {
        this.visible.set(false);
        this.userNudgeCoordinatorService.dismissActiveNudge();
    }
}
