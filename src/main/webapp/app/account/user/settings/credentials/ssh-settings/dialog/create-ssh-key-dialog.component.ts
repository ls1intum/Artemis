import { Component, DestroyRef, computed, inject, model, output, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { getOS } from 'app/foundation/util/os-detector.util';
import { finalize } from 'rxjs';
import { findSshPublicKeyProblem } from '../ssh-public-key.util';
import { SshService } from '../ssh.service';

@Component({
    selector: 'jhi-create-ssh-key-dialog',
    templateUrl: './create-ssh-key-dialog.component.html',
    imports: [
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiButtonComponent,
        TumAetUiDatePickerComponent,
        TumAetUiDialogComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiTooltipDirective,
    ],
})
export class CreateSshKeyDialogComponent {
    private readonly sshService = inject(SshService);
    private readonly alertService = inject(AlertService);
    private readonly destroyRef = inject(DestroyRef);
    private readonly expiryDatePicker = viewChild(TumAetUiDatePickerComponent);

    readonly visible = model(false);
    readonly saved = output<void>();

    protected readonly faCircleInfo = faCircleInfo;
    protected readonly earliestExpiryDay = dayjs().add(1, 'day').startOf('day');
    protected readonly maxLabelLength = 50;
    protected readonly copyPublicKeyCommand = this.getCopyPublicKeyCommand();

    protected readonly isSaving = signal(false);
    protected readonly canSave = computed(() => this.computeCanSave());

    protected readonly publicKey = signal('');
    protected readonly label = signal('');
    protected readonly expiryDate = signal<dayjs.Dayjs | undefined>(undefined);

    protected readonly publicKeyError = computed(() => this.computePublicKeyError());
    protected readonly expiryDateTooEarly = computed(() => this.expiryDateInputValid() && (this.expiryDate()?.isBefore(this.earliestExpiryDay, 'day') ?? false));
    protected readonly expiryDateInputValid = signal(true);

    protected resetDraft(): void {
        this.label.set('');
        this.publicKey.set('');
        this.expiryDate.set(undefined);
        this.expiryDatePicker()?.replaceValue(undefined);
        this.expiryDateInputValid.set(true);
    }

    protected saveSshKey(): void {
        if (!this.canSave()) {
            return;
        }

        this.isSaving.set(true);
        this.sshService
            .addUserSshPublicKey({
                label: this.label(),
                publicKey: this.publicKey().trim(),
                expiryDate: this.expiryDate()?.endOf('day').toISOString(),
            })
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.isSaving.set(false)),
            )
            .subscribe({
                next: () => {
                    this.alertService.success('artemisApp.userSettings.sshSettingsPage.saveSuccess');
                    this.visible.set(false);
                    this.saved.emit();
                },
                error: (error) => {
                    if (!this.alertService.showsHttpErrorAlert(error)) {
                        this.alertService.error('artemisApp.userSettings.sshSettingsPage.saveFailure');
                    }
                },
            });
    }

    private getCopyPublicKeyCommand(): string | undefined {
        switch (getOS()) {
            case 'Windows':
                return 'Get-Content ~/.ssh/id_ecdsa_artemis.pub | Set-Clipboard';
            case 'MacOS':
                return 'pbcopy < ~/.ssh/id_ecdsa_artemis.pub';
            case 'Linux':
                return 'xclip -selection clipboard < ~/.ssh/id_ecdsa_artemis.pub';
            case 'Android':
                return 'termux-clipboard-set < ~/.ssh/id_ecdsa_artemis.pub';
            default:
                return undefined;
        }
    }

    private computePublicKeyError(): string | undefined {
        const problem = findSshPublicKeyProblem(this.publicKey());
        if (!problem) {
            return undefined;
        }
        const hints = {
            keyTooLong: 'keyTooLongHint',
            invalidKeyFormat: 'invalidKeyHint',
            certificateNotAccepted: 'certificateHint',
            keyTypeNotAccepted: 'keyTypeHint',
            rsaKeyTooShort: 'rsaKeyHint',
        };
        return `artemisApp.userSettings.sshSettingsPage.${hints[problem]}`;
    }

    private computeCanSave(): boolean {
        return (
            !this.isSaving() &&
            !!this.publicKey().trim() &&
            !this.publicKeyError() &&
            this.label().length <= this.maxLabelLength &&
            this.expiryDateInputValid() &&
            !this.expiryDateTooEarly()
        );
    }
}
