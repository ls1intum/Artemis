import { Component, DestroyRef, computed, inject, model, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormField, form, maxLength, maxLengthError, required, requiredError, validate } from '@angular/forms/signals';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons';
import {
    TumAetUiButtonComponent,
    TumAetUiDatePickerComponent,
    TumAetUiDialogComponent,
    TumAetUiFormFieldComponent,
    TumAetUiInputDirective,
    TumAetUiTooltipDirective,
} from '@tumaet/ui-angular';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { finalize } from 'rxjs';
import { SshUserSettingsService } from '../ssh-user-settings.service';

@Component({
    selector: 'jhi-create-ssh-key-dialog',
    templateUrl: './create-ssh-key-dialog.component.html',
    imports: [
        FormField,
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
    private readonly sshUserSettingsService = inject(SshUserSettingsService);
    private readonly alertService = inject(AlertService);
    private readonly destroyRef = inject(DestroyRef);

    readonly visible = model(false);
    readonly saved = output<void>();

    protected readonly faCircleInfo = faCircleInfo;
    protected readonly earliestExpiryDay = dayjs().add(1, 'day').startOf('day');
    protected readonly isSaving = signal(false);
    protected readonly expiryDateInputValid = signal(true);

    protected readonly expiryDate = signal<dayjs.Dayjs | undefined>(undefined);
    protected readonly expiryDateTooEarly = computed(() => this.expiryDateInputValid() && (this.expiryDate()?.isBefore(this.earliestExpiryDay, 'day') ?? false));

    private readonly keyDraft = signal({ label: '', publicKey: '' });
    protected readonly keyForm = form(this.keyDraft, (schema) => {
        maxLength(schema.label, 50);
        required(schema.publicKey);
        // Keep the entire pasted key visible instead of letting the native maxlength truncate it.
        validate(schema.publicKey, ({ value }) => {
            const key = value();
            if (key.length > 1000) {
                return maxLengthError(1000);
            }
            return key && !key.trim() ? requiredError() : undefined;
        });
        validate(schema, () => {
            if (!this.expiryDateInputValid()) {
                return { kind: 'invalidDate' };
            }
            return this.expiryDateTooEarly() ? { kind: 'expiryDateTooEarly' } : undefined;
        });
    });

    protected readonly publicKeyTooLong = computed(() => !!this.keyForm.publicKey().getError('maxLength'));
    protected readonly canSave = computed(() => !this.isSaving() && this.keyForm().valid());

    protected resetForm(): void {
        this.keyForm().reset({ label: '', publicKey: '' });
        this.expiryDate.set(undefined);
        this.expiryDateInputValid.set(true);
    }

    protected saveSshKey(): void {
        if (!this.canSave()) {
            return;
        }

        const { label, publicKey } = this.keyDraft();
        this.isSaving.set(true);
        this.sshUserSettingsService
            .addNewSshPublicKey({
                label,
                publicKey,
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
}
