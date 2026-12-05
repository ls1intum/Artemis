import { Component, computed, inject, signal } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { rxResource } from '@angular/core/rxjs-interop';
import { tap } from 'rxjs';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { GetUserSshPublicKeyDTO } from './dto/get-user-ssh-public-key.dto';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { SshService } from 'app/account/user/settings/credentials/ssh-settings/ssh.service';
import { CreateSshKeyDialogComponent } from './dialog/create-ssh-key-dialog.component';
import { ServerFingerprintsDialogComponent } from './dialog/server-fingerprints-dialog.component';
import { ViewSshKeyDialogComponent } from './dialog/view-ssh-key-dialog.component';

@Component({
    selector: 'jhi-ssh-user-settings',
    templateUrl: './ssh-user-settings.component.html',
    imports: [
        TranslateDirective,
        FaIconComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        TumAetUiEmptyStateActionsDirective,
        TumAetUiEmptyStateComponent,
        CreateSshKeyDialogComponent,
        ServerFingerprintsDialogComponent,
        ViewSshKeyDialogComponent,
        TumAetUiTableDirective,
        TumAetUiTooltipDirective,
    ],
})
export class SshUserSettingsComponent {
    private readonly accountService = inject(AccountService);
    private sshService = inject(SshService);
    private alertService = inject(AlertService);
    private deleteDialogService = inject(DeleteDialogService);

    protected readonly faCircleExclamation = faCircleExclamation;
    protected readonly faCircleNotch = faCircleNotch;
    protected readonly faEye = faEye;
    protected readonly faTrash = faTrash;

    protected readonly gitAuthenticationGuideUrl = computed(() => {
        const guide = this.accountService.isAtLeastTutor() ? 'instructor/integrations' : 'student/tools-reference';
        return `https://docs.artemis.tum.de/${guide}/integrated-code-lifecycle`;
    });

    protected readonly createKeyDialogVisible = signal(false);
    protected readonly serverFingerprintsDialogVisible = signal(false);
    protected readonly selectedKey = signal<GetUserSshPublicKeyDTO | undefined>(undefined);

    protected readonly sshKeysResource = rxResource({
        stream: () =>
            this.sshService.getUserSshPublicKeys().pipe(
                tap((keys) => {
                    this.sshService.setCachedUserSshPublicKeys(keys);
                }),
            ),
    });

    confirmDeleteSshKey(key: GetUserSshPublicKeyDTO) {
        this.deleteDialogService.openDeleteDialog({
            deleteQuestion: 'artemisApp.userSettings.sshSettingsPage.deleteSshKeyQuestion',
            translateValues: {},
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            delete: () => this.deleteSshKey(key),
            requireConfirmationOnlyForAdditionalChecks: false,
        });
    }

    deleteSshKey(key: GetUserSshPublicKeyDTO) {
        this.sshService.deleteUserSshPublicKey(key.id).subscribe({
            next: () => {
                this.alertService.success('artemisApp.userSettings.sshSettingsPage.deleteSuccess');
                this.refreshSshKeys();
            },
            error: () => {
                this.alertService.error('artemisApp.userSettings.sshSettingsPage.deleteFailure');
            },
        });
    }

    refreshSshKeys() {
        this.sshKeysResource.reload();
    }
}
