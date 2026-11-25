import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { Subject, tap } from 'rxjs';
import { faEllipsis, faPlus } from '@fortawesome/free-solid-svg-icons';
import { DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { GetUserSshPublicKeyDTO } from './dto/get-user-ssh-public-key.dto';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import {
    TumAetUiButtonDirective,
    TumAetUiListComponent,
    TumAetUiListItemDirective,
    TumAetUiMenuComponent,
    TumAetUiMenuItemDirective,
    TumAetUiMenuTriggerDirective,
    TumAetUiTableDirective,
} from '@tumaet/ui-angular';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { DocumentationLinkComponent } from 'app/shared-ui/components/documentation-link/documentation-link.component';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { SshUserSettingsService } from 'app/account/user/settings/credentials/ssh-settings/ssh-user-settings.service';
import { CreateSshKeyDialogComponent } from './dialog/create-ssh-key-dialog.component';
import { ServerFingerprintsDialogComponent } from './dialog/server-fingerprints-dialog.component';
import { ViewSshKeyDialogComponent } from './dialog/view-ssh-key-dialog.component';

@Component({
    selector: 'jhi-ssh-user-settings',
    templateUrl: './ssh-user-settings.component.html',
    styleUrls: ['../../user-settings.scss', './ssh-user-settings.component.scss'],
    imports: [
        TranslateDirective,
        DocumentationLinkComponent,
        FaIconComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        CreateSshKeyDialogComponent,
        ServerFingerprintsDialogComponent,
        ViewSshKeyDialogComponent,
        TumAetUiListComponent,
        TumAetUiListItemDirective,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuTriggerDirective,
        TumAetUiTableDirective,
    ],
})
export class SshUserSettingsComponent implements OnInit, OnDestroy {
    private sshUserSettingsService = inject(SshUserSettingsService);
    private alertService = inject(AlertService);
    private deleteDialogService = inject(DeleteDialogService);

    readonly documentationType: DocumentationType = 'SshSetup';

    readonly faEllipsis = faEllipsis;
    readonly faPlus = faPlus;
    private dialogErrorSource = new Subject<string>();

    protected readonly createKeyDialogVisible = signal(false);
    protected readonly serverFingerprintsDialogVisible = signal(false);
    protected readonly selectedKey = signal<GetUserSshPublicKeyDTO | undefined>(undefined);

    readonly sshPublicKeys = signal<GetUserSshPublicKeyDTO[]>([]);
    protected readonly expiredByKeyId = computed(() => this.computeExpiryByKeyId());
    readonly keyCount = signal(0);
    readonly isLoading = signal(true);

    currentDate = dayjs();
    dialogError$ = this.dialogErrorSource.asObservable();

    ngOnInit() {
        this.currentDate = dayjs();
        this.refreshSshKeys();
    }

    ngOnDestroy() {
        this.dialogErrorSource.complete();
    }

    /**
     * Asks for confirmation before removing a key. The dialog is opened from here rather than from a
     * `jhiDeleteButton` in the row menu, because activating a menu item destroys the menu content: the
     * directive - and with it the handler the dialog calls on confirm - would be gone before the user answers.
     */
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
        this.sshUserSettingsService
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

    private computeExpiryByKeyId(): Record<number, boolean> {
        const now = dayjs();
        return Object.fromEntries(this.sshPublicKeys().map(({ id, expiryDate }) => [id, !!expiryDate && now.isAfter(dayjs(expiryDate))]));
    }
}
