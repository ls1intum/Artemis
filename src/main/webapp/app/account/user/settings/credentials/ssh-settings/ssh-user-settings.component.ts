import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { Subject, Subscription, tap } from 'rxjs';
import { faEye, faTrash } from '@fortawesome/free-solid-svg-icons';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { GetUserSshPublicKeyDTO } from './dto/get-user-ssh-public-key.dto';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TumAetUiButtonDirective, TumAetUiTableDirective, TumAetUiTooltipDirective } from '@tumaet/ui-angular';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { SshUserSettingsService } from 'app/account/user/settings/credentials/ssh-settings/ssh-user-settings.service';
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
        CreateSshKeyDialogComponent,
        ServerFingerprintsDialogComponent,
        ViewSshKeyDialogComponent,
        TumAetUiTableDirective,
        TumAetUiTooltipDirective,
    ],
})
export class SshUserSettingsComponent implements OnInit, OnDestroy {
    private sshUserSettingsService = inject(SshUserSettingsService);
    private alertService = inject(AlertService);
    private deleteDialogService = inject(DeleteDialogService);

    protected readonly faEye = faEye;
    protected readonly faTrash = faTrash;
    private sshKeysRequest?: Subscription;
    private dialogErrorSource = new Subject<string>();

    protected readonly createKeyDialogVisible = signal(false);
    protected readonly serverFingerprintsDialogVisible = signal(false);
    protected readonly selectedKey = signal<GetUserSshPublicKeyDTO | undefined>(undefined);

    readonly sshPublicKeys = signal<GetUserSshPublicKeyDTO[]>([]);
    readonly keyCount = signal(0);
    readonly isLoading = signal(true);

    dialogError$ = this.dialogErrorSource.asObservable();

    ngOnInit() {
        this.refreshSshKeys();
    }

    ngOnDestroy() {
        this.sshKeysRequest?.unsubscribe();
        this.dialogErrorSource.complete();
    }

    confirmDeleteSshKey(key: GetUserSshPublicKeyDTO) {
        this.deleteDialogService.openDeleteDialog({
            deleteQuestion: 'artemisApp.userSettings.sshSettingsPage.deleteSshKeyQuestion',
            translateValues: {},
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            delete: () => this.deleteSshKey(key),
            dialogError: this.dialogError$,
            requireConfirmationOnlyForAdditionalChecks: false,
        });
    }

    deleteSshKey(key: GetUserSshPublicKeyDTO) {
        this.sshUserSettingsService.deleteSshPublicKey(key.id).subscribe({
            next: () => {
                this.alertService.success('artemisApp.userSettings.sshSettingsPage.deleteSuccess');
                this.refreshSshKeys();
            },
            error: () => {
                this.alertService.error('artemisApp.userSettings.sshSettingsPage.deleteFailure');
            },
        });
        this.dialogErrorSource.next('');
    }

    refreshSshKeys() {
        this.sshKeysRequest?.unsubscribe();
        this.sshKeysRequest = this.sshUserSettingsService
            .getSshPublicKeys()
            .pipe(
                tap((publicKeys: GetUserSshPublicKeyDTO[]) => {
                    this.sshUserSettingsService.sshKeys = publicKeys;
                    this.sshPublicKeys.set(publicKeys);
                    this.keyCount.set(publicKeys.length);
                    this.isLoading.set(false);
                }),
            )
            .subscribe({
                error: () => {
                    this.isLoading.set(false);
                    this.alertService.error('artemisApp.userSettings.sshSettingsPage.loadKeyFailure');
                },
            });
    }
}
