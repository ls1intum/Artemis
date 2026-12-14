import { Component, computed, inject, resource, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { AccountService } from 'app/core/auth/account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faPencil } from '@fortawesome/free-solid-svg-icons/faPencil';
import { faSave } from '@fortawesome/free-solid-svg-icons/faSave';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { PasskeyDTO } from 'app/account/user/settings/credentials/passkey-settings/dto/passkey.dto';
import { PasskeySettingsApiService } from 'app/account/user/settings/credentials/passkey-settings/passkey-settings-api.service';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { FormsModule } from '@angular/forms';
import { CommonModule } from '@angular/common';
import { CustomMaxLengthDirective } from 'app/foundation/validators/custom-max-length-validator/custom-max-length-validator.directive';
import { WebauthnService } from 'app/account/user/settings/credentials/passkey-settings/webauthn.service';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { Authority, IS_AT_LEAST_ADMIN } from 'app/foundation/constants/authority.constants';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';

export interface DisplayedPasskey extends PasskeyDTO {
    isEditingLabel?: boolean;
    labelBeforeEdit?: string;
}

@Component({
    selector: 'jhi-passkey-settings',
    imports: [
        TranslateDirective,
        FaIconComponent,
        ArtemisDatePipe,
        CommonModule,
        FormsModule,
        CustomMaxLengthDirective,
        ArtemisTranslatePipe,
        TumAetUiButtonComponent,
        TumAetUiButtonDirective,
        TumAetUiEmptyStateActionsDirective,
        TumAetUiEmptyStateComponent,
        TumAetUiInputDirective,
        TumAetUiTableDirective,
        TumAetUiTagComponent,
    ],
    templateUrl: './passkey-settings.component.html',
})
export class PasskeySettingsComponent {
    protected readonly alertService = inject(AlertService);
    protected readonly webauthnService = inject(WebauthnService);
    private readonly accountService = inject(AccountService);
    private readonly passkeySettingsApiService = inject(PasskeySettingsApiService);
    private readonly deleteDialogService = inject(DeleteDialogService);

    protected readonly faCircleExclamation = faCircleExclamation;
    protected readonly faCircleNotch = faCircleNotch;
    protected readonly faSave = faSave;
    protected readonly faTrash = faTrash;
    protected readonly faPencil = faPencil;
    protected readonly faTimes = faTimes;
    protected readonly MAX_PASSKEY_LABEL_LENGTH = 64;

    readonly isAdmin = computed(() => this.computeIsAdmin());
    readonly isDeletingPasskey = signal(false);

    readonly currentUserResource = rxResource({ stream: () => this.accountService.getAuthenticationState() });
    readonly registeredPasskeys = resource({
        params: () => (this.currentUserResource.hasValue() ? this.currentUserResource.value().id : undefined),
        loader: ({ params: userId }) => this.loadPasskeys(userId),
    });

    async addPasskey() {
        if (this.currentUserResource.hasValue()) {
            await this.webauthnService.addNewPasskey(this.currentUserResource.value());
            this.reloadRegisteredPasskeys();
        }
    }

    reloadRegisteredPasskeys(): void {
        this.registeredPasskeys.reload();
    }

    editPasskeyLabel(passkey: DisplayedPasskey) {
        passkey.labelBeforeEdit = passkey.label ?? '';
        passkey.isEditingLabel = true;
    }

    async savePasskeyLabel(passkey: DisplayedPasskey) {
        passkey.isEditingLabel = false;

        try {
            passkey = await this.passkeySettingsApiService.updatePasskeyLabel(passkey.credentialId, passkey);
        } catch (error) {
            this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.save');
            passkey.label = passkey.labelBeforeEdit ?? '';
        }
    }

    cancelEditPasskeyLabel(passkey: DisplayedPasskey) {
        passkey.isEditingLabel = false;
        passkey.label = passkey.labelBeforeEdit ?? '';
    }

    confirmDeletePasskey(passkey: PasskeyDTO) {
        this.deleteDialogService.openDeleteDialog({
            deleteQuestion: 'artemisApp.userSettings.passkeySettingsPage.deletePasskeyQuestion',
            translateValues: {},
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            delete: () => this.deletePasskey(passkey),
            requireConfirmationOnlyForAdditionalChecks: false,
        });
    }

    async deletePasskey(passkey: PasskeyDTO) {
        this.isDeletingPasskey.set(true);
        try {
            await this.passkeySettingsApiService.deletePasskey(passkey.credentialId);
            this.reloadRegisteredPasskeys();
        } catch (error) {
            this.alertService.addErrorAlert('artemisApp.userSettings.passkeySettingsPage.error.delete');
        }
        this.isDeletingPasskey.set(false);
    }

    private computeIsAdmin(): boolean {
        const currentUser = this.currentUserResource.hasValue() ? this.currentUserResource.value() : undefined;
        const authorities = currentUser?.authorities ?? [];
        return authorities.some((authority) => IS_AT_LEAST_ADMIN.includes(authority as Authority));
    }

    private async loadPasskeys(userId: number): Promise<DisplayedPasskey[]> {
        const passkeys = await this.passkeySettingsApiService.getRegisteredPasskeys();
        if (passkeys.length === 0) {
            this.accountService.userIdentity.update((user) =>
                user?.id === userId && !user.askToSetupPasskey ? cloneWith(user, { askToSetupPasskey: true, internal: user.internal ?? false }) : user,
            );
        }
        return passkeys;
    }
}
